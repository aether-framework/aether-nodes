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

import de.splatgames.aether.nodes.pipeline.query.Accumulator;
import org.jetbrains.annotations.NotNull;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Objects;
import java.util.Set;

/**
 * Replays one accumulator family over current incremental memos in provider execution order.
 *
 * <p>The explicit cursor stack and identity visited set mirror
 * {@code de.splatgames.aether.nodes.pipeline.query.AccumulatorWalk}. Stale dependency memos are made current before
 * descent. An empty dependency still retained by its table contributes nothing, while a swept dependency is looked
 * up by its definition-key pair and recomputed through its replacement slot.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class IncrementalAccumulatorWalk {

    /**
     * Cancellation polling interval in cursor-loop steps.
     */
    private static final int CANCELLATION_INTERVAL_MASK = 1_023;

    /**
     * Prevents construction of the stateless walker.
     */
    private IncrementalAccumulatorWalk() {
    }

    /**
     * Walks each reachable current memo at most once.
     *
     * @param <T> the selected side-channel value type
     * @param runtime the owning query runtime
     * @param task the root task with snapshot state
     * @param root the current root query slot
     * @param accumulator the selected side-channel family
     * @return immutable execution-ordered values
     * @throws NullPointerException if an argument is {@code null}
     * @throws IllegalStateException if the completed root lacks a memo
     * @throws QueryCancelledException if the snapshot is cancelled during the walk
     */
    @NotNull
    @SuppressWarnings("unchecked") // Packed tags encode the Accumulator<T> that accepted each value.
    static <T> List<T> walk(@NotNull final QueryRuntime runtime, @NotNull final QueryTask task,
                            @NotNull final QuerySlot root, @NotNull final Accumulator<T> accumulator) {
        Objects.requireNonNull(runtime, "runtime");
        Objects.requireNonNull(task, "task");
        Objects.requireNonNull(root, "root");
        Objects.requireNonNull(accumulator, "accumulator");
        final Object rootState = root.state();
        if (!(rootState instanceof Memo rootMemo)) {
            throw new IllegalStateException("a completed query root has no published memo");
        }
        final ArrayList<T> output = new ArrayList<>();
        final Set<Memo> visited = Collections.newSetFromMap(new IdentityHashMap<>());
        final ArrayDeque<Cursor> stack = new ArrayDeque<>();
        visited.add(rootMemo);
        stack.push(new Cursor(rootMemo));
        int steps = 0;
        while (!stack.isEmpty()) {
            final Cursor cursor = stack.peek();
            final long[] tags = cursor.memo.tags;
            final Object[] values = cursor.memo.values;
            while (tags != null && cursor.nextAccumulator < tags.length
                    && dependencyPosition(tags[cursor.nextAccumulator]) <= cursor.nextDependency) {
                if (accumulatorIndex(tags[cursor.nextAccumulator]) == accumulator.index()) {
                    output.add((T) Objects.requireNonNull(values, "values")[cursor.nextAccumulator]);
                }
                cursor.nextAccumulator++;
            }
            if (cursor.nextDependency < cursor.memo.deps.length) {
                final EngineSlot dependency = cursor.memo.deps[cursor.nextDependency];
                cursor.nextDependency++;
                if (dependency instanceof QuerySlot querySlot) {
                    Memo memo = currentMemo(runtime, task, querySlot);
                    if (memo != null && visited.add(memo)) {
                        stack.push(new Cursor(memo));
                    }
                }
            } else {
                stack.pop();
            }
            steps++;
            if ((steps & CANCELLATION_INTERVAL_MASK) == 0) {
                task.token.checkCancelled();
            }
        }
        return List.copyOf(output);
    }

    /**
     * Returns a current or shallow-verifiable memo, fetching it as a safety net when stale.
     *
     * @param runtime the owning runtime
     * @param task the accumulator root task
     * @param slot the dependency query slot
     * @return the current memo, or {@code null} for an empty dependency retained by its table
     * @throws IllegalStateException if a replacement slot fails to publish a memo
     */
    @org.jetbrains.annotations.Nullable
    private static Memo currentMemo(@NotNull final QueryRuntime runtime, @NotNull final QueryTask task,
                                    @NotNull final QuerySlot slot) {
        final Object state = slot.state();
        if (state == null) {
            final QuerySlot replacement = runtime.querySlot(slot.query(), slot.key);
            if (replacement == slot) {
                return null;
            }
            fetchErased(runtime, task, replacement);
            final Object current = replacement.state();
            if (!(current instanceof Memo result)) {
                throw new IllegalStateException("a swept query dependency failed to publish a memo");
            }
            return result;
        }
        if (state instanceof Running running) {
            if (running.previous == null) {
                return null;
            }
            fetchErased(runtime, task, slot);
            final Object current = slot.state();
            if (!(current instanceof Memo result)) {
                throw new IllegalStateException("a completed query dependency has no published memo");
            }
            return result;
        }
        final Memo memo = (Memo) state;
        if (memo.verifiedAt() == task.revision) {
            return memo;
        }
        if (task.versions[memo.durability] <= memo.verifiedAt()) {
            runtime.markShallowVerified(slot, memo, task.revision);
            return memo;
        }
        fetchErased(runtime, task, slot);
        final Object current = slot.state();
        if (!(current instanceof Memo result)) {
            throw new IllegalStateException("a completed query dependency has no published memo");
        }
        return result;
    }

    /**
     * Fetches a type-erased slot through the definition-key pairing retained by its table.
     *
     * @param runtime the owning runtime
     * @param task the accumulator task
     * @param slot the stale dependency slot
     */
    @SuppressWarnings("unchecked")
    private static void fetchErased(@NotNull final QueryRuntime runtime, @NotNull final QueryTask task,
                                    @NotNull final QuerySlot slot) {
        runtime.fetch(task,
                (de.splatgames.aether.nodes.pipeline.query.QueryDef<Object, Object>) slot.query(), slot.key);
    }

    /**
     * Extracts the high accumulator-index half of a packed tag.
     *
     * @param tag the packed tag
     * @return the accumulator index
     */
    private static int accumulatorIndex(final long tag) {
        return (int) (tag >>> 32);
    }

    /**
     * Extracts the low dependency-position half of a packed tag.
     *
     * @param tag the packed tag
     * @return the dependency position
     */
    private static int dependencyPosition(final long tag) {
        return (int) tag;
    }

    /**
     * Tracks replay positions inside one entered memo.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class Cursor {

        /**
         * Memo whose dependencies and entries are being replayed.
         */
        @NotNull
        private final Memo memo;

        /**
         * Next dependency index to descend into.
         */
        private int nextDependency;

        /**
         * Next side-channel index to inspect.
         */
        private int nextAccumulator;

        /**
         * Starts before the first dependency and side-channel entry.
         *
         * @param memo the entered current memo
         * @throws NullPointerException if {@code memo} is {@code null}
         */
        private Cursor(@NotNull final Memo memo) {
            this.memo = Objects.requireNonNull(memo, "memo");
        }
    }
}
