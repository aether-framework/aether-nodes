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

package de.splatgames.aether.nodes.pipeline.query;

import de.splatgames.aether.nodes.control.CancelledException;
import de.splatgames.aether.nodes.control.Cancellation;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies iterative transitive accumulator ordering and diamond deduplication.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class AccumulatorWalkTest {

    @Test
    @DisplayName("values emitted around a dependency preserve execution order")
    void interleavesAroundDependency() {
        final Accumulator<String> messages = Accumulator.of("messages");
        final QueryDef<Integer, Integer> child = QueryDef.of("child", (context, key) -> {
            context.accumulate(messages, "child");
            return key;
        });
        final QueryDef<Integer, Integer> parent = QueryDef.of("parent", (context, key) -> {
            context.accumulate(messages, "before");
            final int result = context.get(child, key);
            context.accumulate(messages, "after");
            return result;
        });

        assertThat(QueryEvaluator.create().accumulated(parent, 1, messages))
                .containsExactly("before", "child", "after");
    }

    @Test
    @DisplayName("diamond dependency contributes its shared leaf exactly once")
    void diamondDeduplicatesSharedMemo() {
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
        final QueryDef<Integer, Integer> root = QueryDef.of("root", (context, key) -> {
            final int first = context.get(left, key);
            final int second = context.get(right, key);
            return first + second;
        });
        final QueryEvaluator evaluator = QueryEvaluator.create();

        final java.util.List<String> first = evaluator.accumulated(root, 1, messages);
        final long executions = evaluator.statistics().executions();
        final java.util.List<String> second = evaluator.accumulated(root, 1, messages);

        assertAll(
                () -> assertThat(first).containsExactly(
                        "left-before", "leaf", "left-after", "right"),
                () -> assertThat(second).isEqualTo(first),
                () -> assertThat(evaluator.statistics().executions()).isEqualTo(executions));
    }

    @Test
    @DisplayName("two accumulator families are selected independently")
    void selectsOneFamily() {
        final Accumulator<String> first = Accumulator.of("first");
        final Accumulator<String> second = Accumulator.of("second");
        final QueryDef<Integer, Integer> query = QueryDef.of("q", (context, key) -> {
            context.accumulate(first, "a");
            context.accumulate(second, "b");
            context.accumulate(first, "c");
            return key;
        });
        final QueryEvaluator evaluator = QueryEvaluator.create();

        assertAll(
                () -> assertThat(evaluator.accumulated(query, 1, first)).containsExactly("a", "c"),
                () -> assertThat(evaluator.accumulated(query, 1, second)).containsExactly("b"));
    }

    @Test
    @DisplayName("duplicate dependencies descend into their memo once")
    void duplicateDependenciesAreVisitedOnce() {
        final Accumulator<String> messages = Accumulator.of("messages");
        final QueryDef<Integer, Integer> child = QueryDef.of("child", (context, key) -> {
            context.accumulate(messages, "child");
            return key;
        });
        final QueryDef<Integer, Integer> parent = QueryDef.of("parent", (context, key) -> {
            final int first = context.get(child, key);
            final int second = context.get(child, key);
            return first + second;
        });

        assertThat(QueryEvaluator.create().accumulated(parent, 1, messages)).containsExactly("child");
    }

    @Test
    @DisplayName("a cyclic memo graph terminates and contributes each memo once")
    void cyclicMemoGraphTerminates() {
        final Accumulator<String> messages = Accumulator.of("messages");
        final Slot firstSlot = new Slot("definition", 1);
        final Slot secondSlot = new Slot("definition", 2);
        final long tag = (long) messages.index() << 32;
        final Memo first = new Memo("first", new Slot[]{secondSlot}, new long[]{tag}, new Object[]{"first"});
        final Memo second = new Memo("second", new Slot[]{firstSlot}, new long[]{tag}, new Object[]{"second"});
        firstSlot.state(first);
        secondSlot.state(second);

        assertThat(AccumulatorWalk.walk(first, messages, Cancellation.NONE))
                .containsExactly("first", "second");
    }

    @Test
    @DisplayName("a long accumulator walk polls cancellation at a bounded interval")
    void longWalkPollsCancellation() {
        Memo root = new Memo("leaf", Memo.EMPTY_DEPS, null, null);
        for (int index = 0; index < 5_000; index++) {
            final Slot dependency = new Slot("definition", index);
            dependency.state(root);
            root = new Memo("value", new Slot[]{dependency}, null, null);
        }
        final Memo chain = root;
        final AtomicInteger polls = new AtomicInteger();
        final Cancellation cancellation = () -> polls.incrementAndGet() >= 2;

        assertAll(
                () -> assertThatThrownBy(() -> AccumulatorWalk.walk(
                        chain, Accumulator.of("missing"), cancellation))
                        .isSameAs(CancelledException.shared()),
                () -> assertThat(polls).hasValue(2));
    }

    @Test
    @DisplayName("a long chain walks iteratively without re-executing memos")
    void longChainIsIterative() {
        final AtomicReference<QueryDef<Integer, Integer>> reference = new AtomicReference<>();
        final AtomicInteger calls = new AtomicInteger();
        final Accumulator<Integer> values = Accumulator.of("values");
        final QueryDef<Integer, Integer> query = QueryDef.of("chain", (context, key) -> {
            calls.incrementAndGet();
            context.accumulate(values, key);
            return key == 0 ? 0 : context.get(reference.get(), key - 1);
        });
        reference.set(query);
        final QueryEvaluator evaluator = QueryEvaluator.create();
        for (int key = 0; key <= 5_000; key++) {
            evaluator.get(query, key);
        }

        final java.util.List<Integer> accumulated = evaluator.accumulated(query, 5_000, values);

        assertAll(
                () -> assertThat(accumulated).hasSize(5_001),
                () -> assertThat(accumulated.getFirst()).isEqualTo(5_000),
                () -> assertThat(accumulated.getLast()).isZero(),
                () -> assertThat(calls).hasValue(5_001));
    }
}
