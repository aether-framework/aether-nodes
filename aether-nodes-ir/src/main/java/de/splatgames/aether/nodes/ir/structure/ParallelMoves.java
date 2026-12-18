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
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Unmodifiable;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * Converts simultaneous local assignments into a deterministic sequential move list.
 *
 * <h2>Usage</h2>
 * Acyclic assignments are reordered so each source is read before it can be overwritten. Every dependency cycle uses
 * one fresh temporary allocated with a type hint from the cycle. Self moves are discarded; duplicate non-self targets
 * are rejected because simultaneous assignment would otherwise be ambiguous.
 *
 * <!-- @formatter:off -->
 * {@snippet lang=java id=parallelMovesSwap :
 * final ValueId left = new ValueId(0);
 * final ValueId right = new ValueId(1);
 * final ValueId temporary = new ValueId(2);
 * final List<Move> ordered = ParallelMoves.sequentialize(
 *         List.of(new Move(left, right), new Move(right, left)),
 *         () -> temporary);
 * return ordered.toString();
 * }
 * <!-- @formatter:on -->
 *
 * <h2>Ordering and cost</h2>
 * Ready moves are chosen in input order. When a cycle remains, its first pending move in input order determines the
 * temporary and break point. The immutable result has {@code n + cycles} entries and never more than {@code 2n}, where
 * {@code n} excludes discarded self moves. Reader counts, linked pending order and a fixed-height bit index make the
 * operation linear in input and output size; no allocator call occurs for acyclic input.
 *
 * <h2>Thread safety</h2>
 * The utility keeps no state. A call is safe when its input and allocator are confined to that call.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see Move
 * @see LocalAllocator#newLocalLike(ValueId)
 */
public final class ParallelMoves {

    /**
     * Prevents construction of the static utility.
     */
    private ParallelMoves() {
    }

    /**
     * Sequentializes simultaneous assignments while preserving their final target values.
     *
     * @param moves the simultaneous assignments in deterministic input order
     * @param temps the allocator used once for each dependency cycle
     * @return an immutable sequential move list with equivalent final target values
     * @throws NullPointerException if either argument, an input element or an allocator result is {@code null}
     * @throws IllegalArgumentException if two non-self moves have the same target
     * @throws IllegalStateException if the dependency bookkeeping becomes inconsistent
     */
    @NotNull
    @Unmodifiable
    public static List<Move> sequentialize(@NotNull final List<Move> moves,
            @NotNull final LocalAllocator temps) {
        final List<Move> input = List.copyOf(Objects.requireNonNull(moves, "moves"));
        Objects.requireNonNull(temps, "temps");
        final ArrayList<ValueId> targets = new ArrayList<>(input.size());
        final ArrayList<ValueId> sources = new ArrayList<>(input.size());
        final Map<ValueId, Integer> targetIndices = new HashMap<>();
        for (final Move move : input) {
            if (move.target().equals(move.source())) {
                continue;
            }
            if (targetIndices.putIfAbsent(move.target(), targets.size()) != null) {
                throw new IllegalArgumentException("duplicate move target: " + move.target());
            }
            targets.add(move.target());
            sources.add(move.source());
        }
        final int count = targets.size();
        if (count == 0) {
            return List.of();
        }

        final Map<ValueId, Integer> readerCounts = new HashMap<>();
        final Map<ValueId, ArrayDeque<Integer>> readerIndices = new HashMap<>();
        for (int index = 0; index < count; index++) {
            final ValueId source = sources.get(index);
            readerCounts.merge(source, 1, Integer::sum);
            readerIndices.computeIfAbsent(source, ignored -> new ArrayDeque<>()).addLast(index);
        }

        final boolean[] active = new boolean[count];
        final int[] previous = new int[count];
        final int[] next = new int[count];
        for (int index = 0; index < count; index++) {
            active[index] = true;
            previous[index] = index - 1;
            next[index] = index + 1 == count ? -1 : index + 1;
        }
        int head = 0;
        int remaining = count;
        final ReadyIndices ready = new ReadyIndices(count);
        for (int index = 0; index < count; index++) {
            if (readerCounts.getOrDefault(targets.get(index), 0) == 0) {
                ready.add(index);
            }
        }

        final ArrayList<Move> result = new ArrayList<>(count);
        while (remaining != 0) {
            if (!ready.isEmpty()) {
                final int index = ready.removeFirst();
                if (!active[index]) {
                    continue;
                }
                final ValueId target = targets.get(index);
                if (readerCounts.getOrDefault(target, 0) != 0) {
                    continue;
                }
                final ValueId source = sources.get(index);
                result.add(new Move(target, source));
                active[index] = false;
                remaining--;
                final int before = previous[index];
                final int after = next[index];
                if (before < 0) {
                    head = after;
                } else {
                    next[before] = after;
                }
                if (after >= 0) {
                    previous[after] = before;
                }
                final int readers = readerCounts.get(source) - 1;
                if (readers == 0) {
                    readerCounts.remove(source);
                    final Integer newlyReady = targetIndices.get(source);
                    if (newlyReady != null && active[newlyReady]) {
                        ready.add(newlyReady);
                    }
                } else {
                    readerCounts.put(source, readers);
                }
                continue;
            }

            final int cycleStart = head;
            final ValueId cycleValue = targets.get(cycleStart);
            final ValueId temporary = Objects.requireNonNull(
                    temps.newLocalLike(cycleValue),
                    "newLocalLike result");
            result.add(new Move(temporary, cycleValue));
            final ArrayDeque<Integer> candidates = readerIndices.get(cycleValue);
            int reader = -1;
            while (candidates != null && !candidates.isEmpty()) {
                final int candidate = candidates.removeFirst();
                if (active[candidate] && sources.get(candidate).equals(cycleValue)) {
                    reader = candidate;
                    break;
                }
            }
            if (reader < 0) {
                throw new IllegalStateException("parallel move cycle has no reader for " + cycleValue);
            }
            sources.set(reader, temporary);
            readerCounts.remove(cycleValue);
            readerCounts.put(temporary, 1);
            readerIndices.computeIfAbsent(temporary, ignored -> new ArrayDeque<>()).addLast(reader);
            ready.add(cycleStart);
        }
        return List.copyOf(result);
    }

    /**
     * Stores ready input indices in a hierarchy of machine-word bit sets.
     *
     * <p>The hierarchy has at most six levels for Java's signed integer index space. Insertion and removal therefore
     * take a fixed number of operations while removal always selects the smallest present index.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class ReadyIndices {

        /**
         * Bit words from element level through successively smaller summary levels.
         */
        @NotNull
        private final long[][] levels;

        /**
         * Number of represented indices.
         */
        private int size;

        /**
         * Allocates enough summary levels for the requested universe.
         *
         * @param capacity the positive number of possible indices
         */
        private ReadyIndices(final int capacity) {
            int levelCount = 1;
            int words = wordCount(capacity);
            int cursor = words;
            while (cursor > 1) {
                cursor = wordCount(cursor);
                levelCount++;
            }
            this.levels = new long[levelCount][];
            this.levels[0] = new long[words];
            for (int level = 1; level < levelCount; level++) {
                words = wordCount(words);
                this.levels[level] = new long[words];
            }
            this.size = 0;
        }

        /**
         * Reports whether no ready index remains.
         *
         * @return {@code true} when the set is empty
         */
        private boolean isEmpty() {
            return this.size == 0;
        }

        /**
         * Adds an index unless it is already represented.
         *
         * @param index the index to make ready
         */
        private void add(final int index) {
            int child = index;
            for (int level = 0; level < this.levels.length; level++) {
                final int wordIndex = child >>> 6;
                final long bit = 1L << child;
                final long oldWord = this.levels[level][wordIndex];
                if ((oldWord & bit) != 0L) {
                    return;
                }
                this.levels[level][wordIndex] = oldWord | bit;
                if (oldWord != 0L) {
                    break;
                }
                child = wordIndex;
            }
            this.size++;
        }

        /**
         * Removes and returns the smallest represented index.
         *
         * @return the smallest ready index
         * @throws IllegalStateException if the set is empty
         */
        private int removeFirst() {
            if (this.size == 0) {
                throw new IllegalStateException("ready index set is empty");
            }
            int index = Long.numberOfTrailingZeros(this.levels[this.levels.length - 1][0]);
            for (int level = this.levels.length - 2; level >= 0; level--) {
                final long word = this.levels[level][index];
                index = (index << 6) + Long.numberOfTrailingZeros(word);
            }
            int child = index;
            for (int level = 0; level < this.levels.length; level++) {
                final int wordIndex = child >>> 6;
                final long bit = 1L << child;
                final long newWord = this.levels[level][wordIndex] & ~bit;
                this.levels[level][wordIndex] = newWord;
                if (newWord != 0L) {
                    break;
                }
                child = wordIndex;
            }
            this.size--;
            return index;
        }

        /**
         * Returns the number of 64-bit words needed for a bit count.
         *
         * @param bits the positive bit count
         * @return the ceiling of {@code bits / 64}
         */
        private static int wordCount(final int bits) {
            return (int) ((bits + 63L) >>> 6);
        }
    }
}
