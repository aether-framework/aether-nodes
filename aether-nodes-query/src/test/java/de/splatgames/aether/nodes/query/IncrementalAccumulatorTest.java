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

import de.splatgames.aether.nodes.control.CancellationSource;
import de.splatgames.aether.nodes.pipeline.query.Accumulator;
import de.splatgames.aether.nodes.pipeline.query.InputDef;
import de.splatgames.aether.nodes.pipeline.query.QueryCycleException;
import de.splatgames.aether.nodes.pipeline.query.QueryDef;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies iterative accumulator replay, interleaving, deduplication and cancellation boundaries.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class IncrementalAccumulatorTest {

    @Test
    @DisplayName("diamond replay preserves execution order and visits a shared leaf once")
    void replaysDiamondOnce() {
        final Accumulator<String> messages = Accumulator.of("messages");
        final QueryDef<Integer, Integer> leaf = QueryDef.of("leaf", (context, key) -> {
            context.accumulate(messages, "leaf");
            return key;
        });
        final QueryDef<Integer, Integer> left = QueryDef.of("left", (context, key) -> {
            context.accumulate(messages, "left-before");
            final int result = context.get(leaf, key);
            context.accumulate(messages, "left-after");
            return result;
        });
        final QueryDef<Integer, Integer> right = QueryDef.of("right", (context, key) -> {
            context.accumulate(messages, "right");
            return context.get(leaf, key);
        });
        final QueryDef<Integer, Integer> root = QueryDef.of("root", (context, key) ->
                context.get(left, key) + context.get(right, key));

        try (IncrementalQueryEngine engine = IncrementalQueryEngine.builder().build();
             Snapshot snapshot = engine.snapshot()) {
            final List<String> first = snapshot.accumulated(root, 1, messages);
            final long executions = engine.statistics().executions();
            final List<String> second = snapshot.accumulated(root, 1, messages);

            assertAll(
                    () -> assertThat(first).containsExactly("left-before", "leaf", "left-after", "right"),
                    () -> assertThat(second).isEqualTo(first),
                    () -> assertThat(engine.statistics().executions()).isEqualTo(executions),
                    () -> assertThat(first).isUnmodifiable());
        }
    }

    @Test
    @DisplayName("accumulator families are selected independently")
    void selectsAccumulatorFamily() {
        final Accumulator<String> first = Accumulator.of("first");
        final Accumulator<String> second = Accumulator.of("second");
        final QueryDef<String, Integer> query = QueryDef.of("query", (context, key) -> {
            context.accumulate(first, "a");
            context.accumulate(second, "b");
            context.accumulate(first, "c");
            return 1;
        });
        try (IncrementalQueryEngine engine = IncrementalQueryEngine.builder().build();
             Snapshot snapshot = engine.snapshot()) {
            assertAll(
                    () -> assertThat(snapshot.accumulated(query, "k", first)).containsExactly("a", "c"),
                    () -> assertThat(snapshot.accumulated(query, "k", second)).containsExactly("b"));
        }
    }

    @Test
    @DisplayName("backdated memo publishes its newly accumulated values")
    void observesAccumulationAfterBackdating() {
        final Accumulator<String> messages = Accumulator.of("messages");
        final InputDef<String, String> input = InputDef.of("text");
        final QueryDef<String, Integer> child = QueryDef.of("child", (context, key) -> {
            final String text = context.input(input, key);
            context.accumulate(messages, "text=" + text);
            return text.trim().length();
        });
        final QueryDef<String, Integer> root = QueryDef.of("root", (context, key) -> context.get(child, key));
        try (IncrementalQueryEngine engine = IncrementalQueryEngine.builder().build()) {
            engine.update(writer -> writer.set(input, "k", "abc"));
            try (Snapshot snapshot = engine.snapshot()) {
                assertThat(snapshot.accumulated(root, "k", messages)).containsExactly("text=abc");
            }
            engine.update(writer -> writer.set(input, "k", "abc "));
            try (Snapshot snapshot = engine.snapshot()) {
                assertThat(snapshot.accumulated(root, "k", messages)).containsExactly("text=abc ");
            }
            assertThat(engine.statistics().backdates()).isEqualTo(1L);
        }
    }

    @Test
    @DisplayName("walk skips an empty dependency left by a caught cycle")
    void skipsEmptyCycleDependency() {
        final Accumulator<String> messages = Accumulator.of("messages");
        final AtomicReference<QueryDef<String, Integer>> reference = new AtomicReference<>();
        final QueryDef<String, Integer> recursive = QueryDef.of("recursive", (context, key) ->
                context.get(reference.get(), key));
        reference.set(recursive);
        final QueryDef<String, Integer> root = QueryDef.of("root", (context, key) -> {
            context.accumulate(messages, "before");
            try {
                context.get(recursive, key);
            } catch (final QueryCycleException ignored) {
                context.accumulate(messages, "after");
            }
            return 1;
        });

        try (IncrementalQueryEngine engine = IncrementalQueryEngine.builder().build();
             Snapshot snapshot = engine.snapshot()) {
            assertThat(snapshot.accumulated(root, "k", messages)).containsExactly("before", "after");
        }
    }

    @Test
    @DisplayName("already-cancelled request aborts before accumulator traversal")
    void cancelsBeforeWalk() {
        final CancellationSource source = CancellationSource.create();
        source.cancel();
        final Accumulator<String> messages = Accumulator.of("messages");
        final QueryDef<String, Integer> query = QueryDef.of("query", (context, key) -> {
            context.accumulate(messages, "value");
            return 1;
        });
        try (IncrementalQueryEngine engine = IncrementalQueryEngine.builder().build();
             Snapshot snapshot = engine.snapshot(source.token())) {
            assertThatThrownBy(() -> snapshot.accumulated(query, "k", messages))
                    .isSameAs(QueryCancelledException.of(CancelReason.REQUESTED));
        }
    }

    @Test
    @DisplayName("cancellation at root completion discards the memo before any long walk")
    void discardsCancelledRootBeforeWalk() {
        final CancellationSource source = CancellationSource.create();
        final Accumulator<Integer> values = Accumulator.of("values");
        final InputDef<Integer, Integer> input = InputDef.of("input");
        final QueryDef<String, Integer> root = QueryDef.of("root", (context, key) -> {
            for (int index = 0; index < 2_000; index++) {
                context.inputOrNull(input, index);
                context.accumulate(values, index);
            }
            source.cancel();
            return 1;
        });
        try (IncrementalQueryEngine engine = IncrementalQueryEngine.builder().build();
             Snapshot snapshot = engine.snapshot(source.token())) {
            assertThatThrownBy(() -> snapshot.accumulated(root, "k", values))
                    .isSameAs(QueryCancelledException.of(CancelReason.REQUESTED));
            assertThat(engine.inspect(root, "k").state()).isEqualTo("EMPTY");
        }
    }
}
