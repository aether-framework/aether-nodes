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

import de.splatgames.aether.nodes.pipeline.query.CycleStrategy;
import de.splatgames.aether.nodes.pipeline.query.InputDef;
import de.splatgames.aether.nodes.pipeline.query.QueryCycle;
import de.splatgames.aether.nodes.pipeline.query.QueryCycleException;
import de.splatgames.aether.nodes.pipeline.query.QueryDef;
import de.splatgames.aether.nodes.pipeline.query.QueryFailedException;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies explicit-stack dependency verification, early cutoff and failure rollback.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class DeepVerificationTest {

    @Test
    @DisplayName("branch changes replace the exact ordered dependency list")
    void replacesDependenciesAfterBranchFlip() {
        final InputDef<String, Integer> input = InputDef.of("input");
        final QueryDef<String, Integer> left = QueryDef.of("left", (context, key) -> context.input(input, "left"));
        final QueryDef<String, Integer> right = QueryDef.of("right", (context, key) -> context.input(input, "right"));
        final AtomicInteger rootExecutions = new AtomicInteger();
        final QueryDef<String, Integer> root = QueryDef.of("root", (context, key) -> {
            rootExecutions.incrementAndGet();
            return context.input(input, "branch") == 0
                    ? context.get(left, key) : context.get(right, key);
        });
        try (IncrementalQueryEngine engine = IncrementalQueryEngine.builder().build()) {
            engine.update(writer -> {
                writer.set(input, "branch", 0);
                writer.set(input, "left", 1);
                writer.set(input, "right", 2);
            });
            try (Snapshot snapshot = engine.snapshot()) {
                assertThat(snapshot.get(root, "k")).isEqualTo(1);
            }
            engine.update(writer -> writer.set(input, "branch", 1));
            try (Snapshot snapshot = engine.snapshot()) {
                assertThat(snapshot.get(root, "k")).isEqualTo(2);
            }
            engine.update(writer -> writer.set(input, "left", 9));
            try (Snapshot snapshot = engine.snapshot()) {
                assertThat(snapshot.get(root, "k")).isEqualTo(2);
            }

            assertAll(
                    () -> assertThat(rootExecutions).hasValue(2),
                    () -> assertThat(engine.inspect(root, "k").dependencies()).isEqualTo(2));
        }
    }

    @Test
    @DisplayName("cycle reached through verification reports the execution and verification entries")
    void detectsCycleThroughVerification() {
        final InputDef<String, Integer> mode = InputDef.of("mode");
        final AtomicReference<QueryDef<String, Integer>> aRef = new AtomicReference<>();
        final AtomicReference<QueryDef<String, Integer>> bRef = new AtomicReference<>();
        final AtomicInteger cycleEvents = new AtomicInteger();
        final IncrementalQueryListener listener = new IncrementalQueryListener() {
            /* Counts cycles detected while verification re-executes a dependency. */
            @Override
            @SuppressWarnings("RequireJavadocPresent")
            public void cycle(@NotNull final QueryCycle cycle, @NotNull final CycleStrategy<?, ?> headStrategy) {
                cycleEvents.incrementAndGet();
            }
        };
        final QueryDef<String, Integer> a = QueryDef.of("a", (context, key) ->
                context.input(mode, key) == 0 ? 1 : context.get(bRef.get(), key));
        final QueryDef<String, Integer> b = QueryDef.of("b", (context, key) -> context.get(aRef.get(), key));
        aRef.set(a);
        bRef.set(b);

        try (IncrementalQueryEngine engine = IncrementalQueryEngine.builder().listener(listener).build()) {
            engine.update(writer -> writer.set(mode, "k", 0));
            try (Snapshot snapshot = engine.snapshot()) {
                assertThat(snapshot.get(a, "k")).isEqualTo(1);
                assertThat(snapshot.get(b, "k")).isEqualTo(1);
            }
            engine.update(writer -> writer.set(mode, "k", 1));
            try (Snapshot snapshot = engine.snapshot()) {
                assertThatThrownBy(() -> snapshot.get(a, "k"))
                        .isInstanceOf(QueryCycleException.class)
                        .satisfies(failure -> {
                            final QueryCycleException cycle = (QueryCycleException) failure;
                            assertThat(cycle.cycle().frames())
                                    .extracting(frame -> frame.description())
                                    .containsExactly("a(k)", "b(k)");
                        });
            }
            assertAll(
                    () -> assertThat(engine.inspect(a, "k").state()).isEqualTo("MEMO"),
                    () -> assertThat(engine.inspect(b, "k").state()).isEqualTo("MEMO"),
                    () -> assertThat(engine.statistics().cycles()).isEqualTo(1L),
                    () -> assertThat(cycleEvents).hasValue(1));
        }
    }

    @Test
    @DisplayName("a verification-entry cycle head restores memos and recovers after the edit is undone")
    void detectsCycleWithVerificationEntryHead() {
        final InputDef<String, String> mode = InputDef.of("mode");
        final AtomicReference<QueryDef<String, Integer>> aRef = new AtomicReference<>();
        final AtomicReference<QueryDef<String, Integer>> bRef = new AtomicReference<>();
        final AtomicInteger cycleEvents = new AtomicInteger();
        final IncrementalQueryListener listener = new IncrementalQueryListener() {
            /* Counts cycles detected while an older memo is verified. */
            @Override
            @SuppressWarnings("RequireJavadocPresent")
            public void cycle(@NotNull final QueryCycle cycle, @NotNull final CycleStrategy<?, ?> headStrategy) {
                cycleEvents.incrementAndGet();
            }
        };
        final QueryDef<String, Integer> c = QueryDef.of("c", (context, key) ->
                context.input(mode, key).equals("loop") ? context.get(aRef.get(), key) : 1);
        final QueryDef<String, Integer> b = QueryDef.of("b", (context, key) -> context.get(c, key));
        final QueryDef<String, Integer> a = QueryDef.of("a", (context, key) -> context.get(bRef.get(), key));
        aRef.set(a);
        bRef.set(b);

        try (IncrementalQueryEngine engine = IncrementalQueryEngine.builder().listener(listener).build()) {
            engine.update(writer -> writer.set(mode, "k", "plain"));
            try (Snapshot snapshot = engine.snapshot()) {
                assertThat(snapshot.get(a, "k")).isEqualTo(1);
            }
            final MemoInfo aBefore = engine.inspect(a, "k");
            final MemoInfo bBefore = engine.inspect(b, "k");
            final MemoInfo cBefore = engine.inspect(c, "k");
            engine.update(writer -> writer.set(mode, "k", "loop"));
            try (Snapshot snapshot = engine.snapshot()) {
                assertThatThrownBy(() -> snapshot.get(a, "k"))
                        .isInstanceOf(QueryCycleException.class)
                        .satisfies(failure -> assertThat(((QueryCycleException) failure).cycle().frames())
                                .extracting(frame -> frame.description())
                                .containsExactly("a(k)", "b(k)", "c(k)"));
            }
            assertAll(
                    () -> assertThat(engine.inspect(a, "k")).isEqualTo(aBefore),
                    () -> assertThat(engine.inspect(b, "k")).isEqualTo(bBefore),
                    () -> assertThat(engine.inspect(c, "k")).isEqualTo(cBefore),
                    () -> assertThat(engine.statistics().cycles()).isEqualTo(1L),
                    () -> assertThat(cycleEvents).hasValue(1));
            engine.update(writer -> writer.set(mode, "k", "plain"));
            try (Snapshot snapshot = engine.snapshot()) {
                assertThat(snapshot.get(a, "k")).isEqualTo(1);
            }
        }
    }

    @Test
    @DisplayName("a verification cycle reports once and re-executes every stale ancestor once")
    void reportsOneCycleAndReexecutesStaleAncestorsLinearly() {
        final int depth = 20;
        final InputDef<Integer, String> mode = InputDef.of("mode");
        final AtomicInteger listenerCycles = new AtomicInteger();
        final IncrementalQueryListener listener = new IncrementalQueryListener() {
            /* Counts cycle notifications for the one root read. */
            @Override
            @SuppressWarnings("RequireJavadocPresent")
            public void cycle(@NotNull final QueryCycle cycle, @NotNull final CycleStrategy<?, ?> headStrategy) {
                listenerCycles.incrementAndGet();
            }
        };
        final AtomicReference<QueryDef<Integer, Integer>> cRef = new AtomicReference<>();
        final AtomicReference<QueryDef<Integer, Integer>> dRef = new AtomicReference<>();
        final QueryDef<Integer, Integer> c = QueryDef.of("c", (context, key) ->
                context.input(mode, key).equals("loop") ? context.get(dRef.get(), key) : 1);
        final QueryDef<Integer, Integer> d = QueryDef.of("d", (context, key) -> context.get(cRef.get(), key));
        cRef.set(c);
        dRef.set(d);
        final AtomicReference<QueryDef<Integer, Integer>> chainRef = new AtomicReference<>();
        final QueryDef<Integer, Integer> chain = QueryDef.of("p", (context, key) ->
                key == depth ? context.get(c, key) : context.get(chainRef.get(), key + 1));
        chainRef.set(chain);

        try (IncrementalQueryEngine engine = IncrementalQueryEngine.builder().listener(listener).build()) {
            engine.update(writer -> writer.set(mode, depth, "plain"));
            try (Snapshot snapshot = engine.snapshot()) {
                assertThat(snapshot.get(chain, 0)).isEqualTo(1);
            }
            engine.update(writer -> writer.set(mode, depth, "loop"));
            final long executionsBefore = engine.statistics().executions();
            final long cyclesBefore = engine.statistics().cycles();
            try (Snapshot snapshot = engine.snapshot()) {
                assertThatThrownBy(() -> snapshot.get(chain, 0)).isInstanceOf(QueryCycleException.class);
            }

            assertAll(
                    () -> assertThat(engine.statistics().cycles() - cyclesBefore).isEqualTo(1L),
                    () -> assertThat(listenerCycles).hasValue(1),
                    () -> assertThat(engine.statistics().executions() - executionsBefore)
                            .isEqualTo(depth + 3L));
        }
    }

    @Test
    @DisplayName("verification failure restores every claimed previous memo")
    void revertsClaimsAfterVerificationFailure() {
        final InputDef<String, Integer> input = InputDef.of("input");
        final QueryDef<String, Integer> child = QueryDef.of("child", (context, key) -> {
            final int value = context.input(input, key);
            if (value < 0) {
                throw new IllegalArgumentException("negative");
            }
            return value;
        });
        final QueryDef<String, Integer> root = QueryDef.of("root", (context, key) -> context.get(child, key));
        try (IncrementalQueryEngine engine = IncrementalQueryEngine.builder().build()) {
            engine.update(writer -> writer.set(input, "k", 1));
            try (Snapshot snapshot = engine.snapshot()) {
                assertThat(snapshot.get(root, "k")).isEqualTo(1);
            }
            final MemoInfo childBefore = engine.inspect(child, "k");
            final MemoInfo rootBefore = engine.inspect(root, "k");
            engine.update(writer -> writer.set(input, "k", -1));
            try (Snapshot snapshot = engine.snapshot()) {
                assertThatThrownBy(() -> snapshot.get(root, "k"))
                        .isInstanceOf(QueryFailedException.class)
                        .hasRootCauseMessage("negative");
            }

            assertAll(
                    () -> assertThat(engine.inspect(child, "k")).isEqualTo(childBefore),
                    () -> assertThat(engine.inspect(root, "k")).isEqualTo(rootBefore));
        }
    }

    @Test
    @DisplayName("one hundred thousand stale query nodes verify without Java recursion")
    void verifiesVeryDeepChainIteratively() {
        final int depth = 100_000;
        final InputDef<String, String> text = InputDef.of("text");
        final AtomicReference<QueryDef<Integer, Integer>> reference = new AtomicReference<>();
        final QueryDef<Integer, Integer> chain = QueryDef.of("f", (context, key) ->
                key == 0
                        ? context.input(text, "t").trim().length()
                        : context.get(reference.get(), key - 1));
        reference.set(chain);

        try (IncrementalQueryEngine engine = IncrementalQueryEngine.builder().build()) {
            engine.update(writer -> writer.set(text, "t", "abc"));
            try (Snapshot snapshot = engine.snapshot()) {
                for (int index = 0; index <= depth; index++) {
                    assertThat(snapshot.get(chain, index)).isEqualTo(3);
                }
            }
            engine.update(writer -> writer.set(text, "t", "abc "));
            final long firstExecutions = engine.statistics().executions();
            final long firstBackdates = engine.statistics().backdates();
            try (Snapshot snapshot = engine.snapshot()) {
                assertThat(snapshot.get(chain, depth)).isEqualTo(3);
            }
            assertAll(
                    () -> assertThat(engine.statistics().executions() - firstExecutions).isEqualTo(1L),
                    () -> assertThat(engine.statistics().backdates() - firstBackdates).isEqualTo(1L));

            engine.update(writer -> writer.set(text, "t", "abcd"));
            final long secondExecutions = engine.statistics().executions();
            try (Snapshot snapshot = engine.snapshot()) {
                assertThat(snapshot.get(chain, depth)).isEqualTo(4);
            }
            assertThat(engine.statistics().executions() - secondExecutions).isEqualTo(depth + 1L);
        }
    }

    @Test
    @DisplayName("dependency recording preserves repeated reads and source order")
    void preservesDependencyOrderAndDuplicates() {
        final InputDef<String, Integer> input = InputDef.of("input");
        final QueryDef<String, Integer> query = QueryDef.of("ordered", (context, key) ->
                context.input(input, "b") + context.input(input, "a") + context.input(input, "b"));
        try (IncrementalQueryEngine engine = IncrementalQueryEngine.builder().build()) {
            engine.update(writer -> {
                writer.set(input, "a", 1);
                writer.set(input, "b", 2);
            });
            try (Snapshot snapshot = engine.snapshot()) {
                assertThat(snapshot.get(query, "k")).isEqualTo(5);
            }
            assertThat(engine.inspect(query, "k").dependencies()).isEqualTo(3);
        }
    }
}
