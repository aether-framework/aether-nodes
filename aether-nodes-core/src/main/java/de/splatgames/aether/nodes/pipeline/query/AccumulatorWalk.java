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

import de.splatgames.aether.nodes.control.Cancellation;
import org.jetbrains.annotations.NotNull;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Objects;
import java.util.Set;

/**
 * Replays one accumulator family over the transitive memo graph in execution order.
 *
 * <p>An explicit cursor stack avoids recursion. Identity visitation makes a shared memo contribute once without
 * exposing hash iteration order. Packed dependency positions interleave each memo's own values around child walks.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class AccumulatorWalk {

    /**
     * Cancellation polling interval in cursor-loop steps.
     */
    private static final int CANCELLATION_INTERVAL_MASK = 1_023;

    /**
     * Prevents construction of the stateless walker.
     */
    private AccumulatorWalk() {
    }

    /**
     * Walks every reachable published memo exactly once.
     *
     * @param <T> the selected side-channel value type
     * @param root the root query memo
     * @param accumulator the accumulator family to select
     * @param cancellation the engine token polled at a bounded interval
     * @return an unmodifiable execution-ordered value list
     * @throws NullPointerException if an argument is {@code null}
     * @throws de.splatgames.aether.nodes.control.CancelledException if the token is cancelled during the walk
     */
    @NotNull
    @SuppressWarnings("unchecked") // Tags encode the Accumulator<T> identity that accepted each value.
    static <T> List<T> walk(@NotNull final Memo root, @NotNull final Accumulator<T> accumulator,
                            @NotNull final Cancellation cancellation) {
        Objects.requireNonNull(root, "root");
        Objects.requireNonNull(accumulator, "accumulator");
        Objects.requireNonNull(cancellation, "cancellation");
        final ArrayList<T> output = new ArrayList<>();
        final Set<Memo> visited = Collections.newSetFromMap(new IdentityHashMap<>());
        final ArrayDeque<Cursor> stack = new ArrayDeque<>();
        visited.add(root);
        stack.push(new Cursor(root));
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
                final Slot dependency = cursor.memo.deps[cursor.nextDependency];
                cursor.nextDependency++;
                final Object state = dependency.state();
                if (state instanceof Memo memo && visited.add(memo)) {
                    stack.push(new Cursor(memo));
                }
            } else {
                stack.pop();
            }
            steps++;
            if ((steps & CANCELLATION_INTERVAL_MASK) == 0) {
                cancellation.checkCancelled();
            }
        }
        return List.copyOf(output);
    }

    /**
     * Extracts the high non-negative accumulator-index half of a packed tag.
     *
     * @param tag the packed accumulator index and dependency position
     * @return the accumulator index
     */
    private static int accumulatorIndex(final long tag) {
        return (int) (tag >>> 32);
    }

    /**
     * Extracts the low non-negative dependency-position half of a packed tag.
     *
     * @param tag the packed accumulator index and dependency position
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
         * Memo whose entries and dependencies are being replayed.
         */
        @NotNull
        private final Memo memo;

        /**
         * Next dependency index to descend into.
         */
        private int nextDependency;

        /**
         * Next side-channel value index to inspect.
         */
        private int nextAccumulator;

        /**
         * Starts before the first dependency and side-channel entry.
         *
         * @param memo the entered published memo
         * @throws NullPointerException if {@code memo} is {@code null}
         */
        private Cursor(@NotNull final Memo memo) {
            this.memo = Objects.requireNonNull(memo, "memo");
        }
    }
}
