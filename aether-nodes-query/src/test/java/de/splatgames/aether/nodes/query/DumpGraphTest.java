/*
 * Copyright (c) 2026 Splatgames.de Software and Contributors
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *     http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */

package de.splatgames.aether.nodes.query;

import de.splatgames.aether.nodes.pipeline.query.InputDef;
import de.splatgames.aether.nodes.pipeline.query.QueryDef;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.util.List;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Verifies deterministic Graphviz rendering, escaping and point-in-time slot states.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class DumpGraphTest {

    @Test
    @DisplayName("graph dump renders memos, inputs and dependency edges in definition order")
    void rendersMemosInputsAndEdges() throws IOException {
        final InputDef<String, String> text = InputDef.of("text");
        final QueryDef<String, Integer> length = QueryDef.of(
                "length", (context, key) -> context.input(text, key).length());
        final QueryDef<List<String>, Integer> total = QueryDef.of(
                "total", (context, keys) -> context.get(length, keys.getFirst()));
        try (IncrementalQueryEngine engine = IncrementalQueryEngine.builder().build()) {
            engine.update(writer -> writer.set(text, "a.cfg", "abc"));
            try (Snapshot snapshot = engine.snapshot()) {
                assertThat(snapshot.get(total, List.of("a.cfg"))).isEqualTo(3);
            }
            final StringBuilder out = new StringBuilder();

            engine.dumpGraph(out);

            assertThat(out.toString()).isEqualTo("""
                    digraph queries {
                      label="revision 2";
                      n0 [label="length(a.cfg)\\nMEMO changed=2 verified=2 durability=LOW"];
                      n1 [label="total([a.cfg])\\nMEMO changed=2 verified=2 durability=LOW"];
                      n2 [label="text(a.cfg)\\nSET changed=2 durability=LOW"];
                      n0 -> n2;
                      n1 -> n0;
                    }
                    """);
        }
    }

    @Test
    @DisplayName("graph dump escapes quotes, backslashes, line endings and control characters")
    void escapesLabels() throws IOException {
        final QueryDef<String, Integer> query = QueryDef.<String, Integer>builder(
                        "query", (context, key) -> 1)
                .describe(key -> "q\"\\\r\r\n\n\u0001")
                .build();
        try (IncrementalQueryEngine engine = IncrementalQueryEngine.builder().build();
             Snapshot snapshot = engine.snapshot()) {
            snapshot.get(query, "k");
            final StringBuilder out = new StringBuilder();

            engine.dumpGraph(out);

            assertThat(out.toString()).isEqualTo("""
                    digraph queries {
                      label="revision 1";
                      n0 [label="q\\\"\\\\\\n\\n\\n?\\nMEMO changed=1 verified=1 durability=HIGH"];
                    }
                    """);
        }
    }

    @Test
    @DisplayName("an evicted memo renders its swept dependency as an empty node")
    void showsEvictedAndRemovedDependencies() throws IOException {
        final InputDef<String, Integer> value = InputDef.of("value");
        final InputDef<String, Integer> noise = InputDef.of("noise");
        final QueryDef<String, Integer> child = QueryDef.of("child", (context, key) -> context.input(value, key));
        final QueryDef<String, Integer> parent = QueryDef.of("parent", (context, key) -> context.get(child, key));
        try (IncrementalQueryEngine engine = IncrementalQueryEngine.builder()
                .lru(child, 1).sweepAfter(1).build()) {
            engine.update(writer -> {
                writer.set(value, "a", 1, Durability.HIGH);
                writer.set(value, "b", 2, Durability.HIGH);
                writer.set(noise, "n", 0, Durability.LOW);
            });
            try (Snapshot snapshot = engine.snapshot()) {
                snapshot.get(parent, "a");
                snapshot.get(child, "b");
            }
            engine.update(writer -> writer.set(noise, "n", 1, Durability.LOW));
            try (Snapshot snapshot = engine.snapshot()) {
                snapshot.get(parent, "a");
            }
            engine.update(writer -> writer.set(noise, "n", 2, Durability.LOW));
            final StringBuilder out = new StringBuilder();

            engine.dumpGraph(out);

            assertThat(out.toString()).isEqualTo("""
                    digraph queries {
                      label="revision 4";
                      n0 [label="parent(a)\\nMEMO changed=2 verified=3 durability=HIGH"];
                      n1 [label="child(a)\\nEMPTY"];
                      n0 -> n1;
                    }
                    """);
        }
    }

    @Test
    @DisplayName("graph dump after close contains only the final revision label")
    void emptyAfterClose() throws IOException {
        final QueryDef<String, Integer> query = QueryDef.of("query", (context, key) -> 1);
        final IncrementalQueryEngine engine = IncrementalQueryEngine.builder().build();
        try (Snapshot snapshot = engine.snapshot()) {
            snapshot.get(query, "k");
        }
        engine.close();
        final StringBuilder out = new StringBuilder();

        engine.dumpGraph(out);

        assertThat(out.toString()).isEqualTo("""
                digraph queries {
                  label="revision 1";
                }
                """);
    }

    @Test
    @DisplayName("a throwing query description falls back to the bounded query name")
    void throwingDescription() throws IOException {
        final QueryDef<String, Integer> query = QueryDef.<String, Integer>builder(
                        "query", (context, key) -> 1)
                .describe(key -> {
                    throw new IllegalStateException("description");
                }).build();
        try (IncrementalQueryEngine engine = IncrementalQueryEngine.builder().build();
             Snapshot snapshot = engine.snapshot()) {
            snapshot.get(query, "k");
            final StringBuilder out = new StringBuilder();

            engine.dumpGraph(out);

            assertThat(out).contains("n0 [label=\"query(?)\\nMEMO changed=1 verified=1 durability=HIGH\"];");
        }
    }

    @Test
    @DisplayName("a throwing input-key string conversion renders a placeholder")
    void throwingInputKey() throws IOException {
        final InputDef<ThrowingKey, Integer> input = InputDef.of("input");
        final QueryDef<ThrowingKey, Integer> query = QueryDef.of(
                "query", (context, key) -> context.input(input, key));
        final ThrowingKey key = new ThrowingKey();
        try (IncrementalQueryEngine engine = IncrementalQueryEngine.builder().build()) {
            engine.update(writer -> writer.set(input, key, 1));
            try (Snapshot snapshot = engine.snapshot()) {
                assertThat(snapshot.get(query, key)).isEqualTo(1);
            }
            final StringBuilder out = new StringBuilder();

            engine.dumpGraph(out);

            assertThat(out).contains("input(?)\\nSET changed=2 durability=LOW");
        }
    }

    @Test
    @DisplayName("graph dump marks untracked memos and all loader input states without rendering values")
    void rendersUntrackedAndLoaderStatuses() throws IOException {
        final AtomicReference<String> loadedValue = new AtomicReference<>("secret");
        final InputDef<String, String> unloaded = InputDef.<String, String>builder("unloaded")
                .loader(key -> "private").build();
        final InputDef<String, String> loaded = InputDef.<String, String>builder("loaded")
                .loader(key -> loadedValue.get()).build();
        final InputDef<String, String> absent = InputDef.<String, String>builder("absent")
                .loader(key -> null).build();
        final QueryDef<String, Integer> untracked = QueryDef.of("untracked", (context, key) -> {
            context.reportUntrackedRead();
            return 1;
        });
        final QueryDef<String, Integer> inputs = QueryDef.of("inputs", (context, key) -> {
            final String first = context.inputOrNull(unloaded, "u");
            final String second = context.inputOrNull(loaded, "l");
            final String third = context.inputOrNull(absent, "a");
            return (first == null ? 0 : 1) + (second == null ? 0 : 1) + (third == null ? 0 : 1);
        });
        try (IncrementalQueryEngine engine = IncrementalQueryEngine.builder().build()) {
            try (Snapshot snapshot = engine.snapshot()) {
                snapshot.get(untracked, "k");
                snapshot.get(inputs, "k");
            }
            engine.update(writer -> writer.reload(unloaded, "u"));
            final StringBuilder out = new StringBuilder();

            engine.dumpGraph(out);

            assertThat(out.toString())
                    .contains("MEMO changed=1 verified=1 durability=LOW untracked")
                    .contains("unloaded(u)\\nUNLOADED changed=2")
                    .contains("loaded(l)\\nLOADED changed=1 durability=LOW")
                    .contains("absent(a)\\nLOADED_ABSENT changed=1 durability=LOW")
                    .doesNotContain("secret")
                    .doesNotContain("private");
        }
    }

    @Test
    @DisplayName("graph dump validates its destination and propagates the exact I/O failure")
    @SuppressWarnings("NullArgumentForNonNullParameter") // Deliberately verifies public null rejection.
    void validatesAndPropagatesDestinationFailures() {
        final IOException failure = new IOException("sink");
        try (IncrementalQueryEngine engine = IncrementalQueryEngine.builder().build()) {
            assertThatNullPointerException().isThrownBy(() -> engine.dumpGraph(null)).withMessage("out");
            assertThatThrownBy(() -> engine.dumpGraph(new ThrowingAppendable(failure))).isSameAs(failure);
        }
    }

    @Test
    @DisplayName("identically driven engines produce identical graph text")
    void deterministicAcrossEngines() throws IOException {
        final InputDef<String, Integer> input = InputDef.of("input");
        final QueryDef<String, Integer> query = QueryDef.of("query", (context, key) -> context.input(input, key));
        try (IncrementalQueryEngine first = IncrementalQueryEngine.builder().build();
             IncrementalQueryEngine second = IncrementalQueryEngine.builder().build()) {
            first.update(writer -> writer.set(input, "k", 1));
            second.update(writer -> writer.set(input, "k", 1));
            try (Snapshot firstSnapshot = first.snapshot(); Snapshot secondSnapshot = second.snapshot()) {
                firstSnapshot.get(query, "k");
                secondSnapshot.get(query, "k");
            }
            final StringBuilder firstText = new StringBuilder();
            final StringBuilder secondText = new StringBuilder();

            first.dumpGraph(firstText);
            second.dumpGraph(secondText);

            assertThat(firstText.toString()).isEqualTo(secondText.toString());
        }
    }

    /**
     * Rejects string conversion to exercise diagnostic rendering containment.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class ThrowingKey {

        /**
         * Fails instead of producing a key description.
         *
         * @return never returns
         * @throws IllegalStateException always
         */
        @NotNull
        @Override
        public String toString() {
            throw new IllegalStateException("key");
        }
    }

    /**
     * Fails every append operation with one exact checked exception.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class ThrowingAppendable implements Appendable {

        /**
         * Exact failure propagated by every append overload.
         */
        @NotNull
        private final IOException failure;

        /**
         * Creates a failing appendable.
         *
         * @param failure the exact checked failure
         */
        private ThrowingAppendable(@NotNull final IOException failure) {
            this.failure = failure;
        }

        /**
         * Fails without consuming the sequence.
         *
         * @param sequence ignored input
         * @return never returns
         * @throws IOException always, with the configured instance
         */
        @NotNull
        @Override
        public Appendable append(@Nullable final CharSequence sequence) throws IOException {
            throw this.failure;
        }

        /**
         * Fails without consuming the sequence range.
         *
         * @param sequence ignored input
         * @param start ignored start
         * @param end ignored end
         * @return never returns
         * @throws IOException always, with the configured instance
         */
        @NotNull
        @Override
        public Appendable append(@Nullable final CharSequence sequence, final int start, final int end)
                throws IOException {
            throw this.failure;
        }

        /**
         * Fails without consuming the character.
         *
         * @param value ignored character
         * @return never returns
         * @throws IOException always, with the configured instance
         */
        @NotNull
        @Override
        public Appendable append(final char value) throws IOException {
            throw this.failure;
        }
    }
}
