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

package de.splatgames.aether.nodes.ir.structure;

import de.splatgames.aether.nodes.ir.cfg.ValueId;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Verifies deterministic parallel-move sequentialization.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class ParallelMovesTest {

    @Test
    @DisplayName("empty and self-only inputs produce the immutable empty list")
    void handlesEmptyAndSelfMoves() {
        final int[] allocations = {0};
        final LocalAllocator allocator = () -> {
            allocations[0]++;
            return new ValueId(99);
        };
        assertThat(ParallelMoves.sequentialize(List.of(), allocator)).isEmpty();
        assertThat(ParallelMoves.sequentialize(
                List.of(new Move(new ValueId(1), new ValueId(1))),
                allocator)).isEmpty();
        assertThat(allocations[0]).isZero();
    }

    @Test
    @DisplayName("single and chain moves stay in safe input order without allocating")
    void emitsAcyclicMovesWithoutTemporary() {
        final ValueId a = new ValueId(0);
        final ValueId b = new ValueId(1);
        final ValueId c = new ValueId(2);
        final ValueId d = new ValueId(3);
        final int[] allocations = {0};
        final List<Move> result = ParallelMoves.sequentialize(
                List.of(new Move(a, b), new Move(b, c), new Move(c, d)),
                () -> {
                    allocations[0]++;
                    return new ValueId(10);
                });
        assertThat(result).containsExactly(new Move(a, b), new Move(b, c), new Move(c, d));
        assertThat(allocations[0]).isZero();
    }

    @Test
    @DisplayName("a swap uses one temporary and emits the literal three-move order")
    void breaksSwapWithOneTemporary() {
        final ValueId a = new ValueId(0);
        final ValueId b = new ValueId(1);
        final ValueId temporary = new ValueId(2);
        final int[] allocations = {0};
        final List<Move> result = ParallelMoves.sequentialize(
                List.of(new Move(a, b), new Move(b, a)),
                () -> {
                    allocations[0]++;
                    return temporary;
                });
        assertThat(result).containsExactly(
                new Move(temporary, a),
                new Move(a, b),
                new Move(b, temporary));
        assertThat(allocations[0]).isOne();
    }

    @Test
    @DisplayName("two disjoint cycles receive two distinct typed temporaries")
    void breaksEachDisjointCycle() {
        final ValueId a = new ValueId(0);
        final ValueId b = new ValueId(1);
        final ValueId c = new ValueId(2);
        final ValueId d = new ValueId(3);
        final ValueId firstTemporary = new ValueId(4);
        final ValueId secondTemporary = new ValueId(5);
        final ArrayList<ValueId> hints = new ArrayList<>();
        final LocalAllocator allocator = new HintAllocator(hints, 4);
        final List<Move> result = ParallelMoves.sequentialize(
                List.of(new Move(a, b), new Move(b, a), new Move(c, d), new Move(d, c)),
                allocator);
        assertThat(result).containsExactly(
                new Move(firstTemporary, a),
                new Move(a, b),
                new Move(b, firstTemporary),
                new Move(secondTemporary, c),
                new Move(c, d),
                new Move(d, secondTemporary));
        assertThat(hints).containsExactly(a, c);
    }

    @Test
    @DisplayName("a three-value cycle uses one temporary")
    void breaksThreeValueCycle() {
        final ValueId a = new ValueId(0);
        final ValueId b = new ValueId(1);
        final ValueId c = new ValueId(2);
        final ValueId temporary = new ValueId(3);
        assertThat(ParallelMoves.sequentialize(
                List.of(new Move(a, b), new Move(b, c), new Move(c, a)),
                () -> temporary)).containsExactly(
                        new Move(temporary, a),
                        new Move(a, b),
                        new Move(b, c),
                        new Move(c, temporary));
    }

    @Test
    @DisplayName("duplicate targets and null inputs are rejected")
    void rejectsInvalidInput() {
        final ValueId a = new ValueId(0);
        final ValueId b = new ValueId(1);
        final ValueId c = new ValueId(2);
        assertThatIllegalArgumentException()
                .isThrownBy(() -> ParallelMoves.sequentialize(
                        List.of(new Move(a, b), new Move(a, c)),
                        () -> new ValueId(3)))
                .withMessage("duplicate move target: %0");
        assertThatNullPointerException().isThrownBy(() -> ParallelMoves.sequentialize(null, () -> c));
        assertThatNullPointerException().isThrownBy(() -> ParallelMoves.sequentialize(List.of(), null));
        final ArrayList<Move> withNull = new ArrayList<>();
        withNull.add(null);
        assertThatNullPointerException().isThrownBy(() -> ParallelMoves.sequentialize(withNull, () -> c));
        assertThatNullPointerException()
                .isThrownBy(() -> ParallelMoves.sequentialize(
                        List.of(new Move(a, b), new Move(b, a)),
                        () -> null))
                .withMessage("newLocalLike result");
    }

    @Test
    @DisplayName("result lists are unmodifiable")
    void returnsUnmodifiableList() {
        final List<Move> result = ParallelMoves.sequentialize(
                List.of(new Move(new ValueId(0), new ValueId(1))),
                () -> new ValueId(2));
        assertThatThrownBy(() -> result.add(new Move(new ValueId(2), new ValueId(3))))
                .isInstanceOf(UnsupportedOperationException.class);
    }

    @Test
    @DisplayName("ten thousand chained moves preserve simultaneous values without a temporary")
    void handlesLongChainLinearly() {
        final int count = 10_000;
        final ArrayList<Move> input = new ArrayList<>(count);
        final Map<ValueId, Long> values = new HashMap<>();
        for (int index = 0; index <= count; index++) {
            values.put(new ValueId(index), (long) index);
            if (index < count) {
                input.add(new Move(new ValueId(index), new ValueId(index + 1)));
            }
        }
        final int[] allocations = {0};
        final List<Move> result = ParallelMoves.sequentialize(input, () -> {
            allocations[0]++;
            return new ValueId(count + 1);
        });
        for (final Move move : result) {
            values.put(move.target(), values.get(move.source()));
        }
        assertThat(result).hasSize(count);
        assertThat(allocations[0]).isZero();
        for (int index = 0; index < count; index++) {
            assertThat(values.get(new ValueId(index))).isEqualTo(index + 1L);
        }
    }

    /**
     * Records type hints while allocating consecutive temporary ids.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class HintAllocator implements LocalAllocator {

        /**
         * Observed type-hint values in allocation order.
         */
        @org.jetbrains.annotations.NotNull
        private final List<ValueId> hints;

        /**
         * Next temporary index.
         */
        private int next;

        /**
         * Creates a recording allocator.
         *
         * @param hints destination for observed hints
         * @param next first temporary index
         */
        private HintAllocator(
                @org.jetbrains.annotations.NotNull final List<ValueId> hints,
                final int next) {
            this.hints = hints;
            this.next = next;
        }

        /**
         * Rejects an untyped allocation because the test requires a hint.
         *
         * @return never returns normally
         * @throws AssertionError on every call
         */
        @org.jetbrains.annotations.NotNull
        @Override
        public ValueId newLocal() {
            throw new AssertionError("newLocalLike must supply a hint");
        }

        /**
         * Records the hint and allocates the next temporary.
         *
         * @param value the hinted source value
         * @return a fresh consecutive temporary
         */
        @org.jetbrains.annotations.NotNull
        @Override
        public ValueId newLocalLike(@org.jetbrains.annotations.NotNull final ValueId value) {
            this.hints.add(value);
            return new ValueId(this.next++);
        }
    }
}
