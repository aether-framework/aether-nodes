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

package de.splatgames.aether.nodes.analysis.graph;

import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.Map;
import java.util.Objects;

/**
 * Compiles path-pattern construction trees into unminimised deterministic position automata.
 *
 * <p>The compiler first derives nullable, first, last and follow-position sets with an iterative post-order walk. It
 * then performs breadth-first subset construction in label ordinal order. Expanded pattern size bounds the first phase,
 * policy state and label limits bound the second phase.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class PathAutomatonCompiler {

    /**
     * Prevents construction of the stateless compiler.
     */
    private PathAutomatonCompiler() {
    }

    /**
     * Compiles a validated path pattern for an enum with {@code labelCount} constants.
     *
     * @param <L> the edge-label enum
     * @param pattern the path pattern
     * @param labelCount the number of enum constants
     * @return the deterministic transition table and accepting-state bitset
     * @throws NullPointerException if {@code pattern} is {@code null}
     * @throws IllegalArgumentException if subset discovery exceeds {@link ResolutionPolicy#MAX_STATES}
     */
    @NotNull
    static <L extends Enum<L>> Compiled compile(@NotNull final PathPattern<L> pattern,
            final int labelCount) {
        Objects.requireNonNull(pattern, "pattern");
        final int words = (pattern.size() + Long.SIZE) / Long.SIZE;
        final long[][] follow = new long[pattern.size() + 1][words];
        final long[] positionLabels = new long[pattern.size() + 1];
        final NodeInfo root = derivePositions(pattern, words, follow, positionLabels);
        follow[0] = root.first.clone();
        final long[] finals = root.last.clone();
        if (root.nullable) {
            set(finals, 0);
        }
        final long[][] positionsByLabel = positionsByLabel(positionLabels, labelCount, words);
        return determinise(pattern, labelCount, words, follow, finals, positionsByLabel);
    }

    /**
     * Derives Glushkov position data with an expanded, iterative post-order walk.
     *
     * @param <L> the edge-label enum
     * @param pattern the root pattern
     * @param words the words in each position bitset
     * @param follow the follow-position table to populate
     * @param positionLabels the label mask for each assigned position
     * @return nullable, first and last data for the root
     */
    @NotNull
    private static <L extends Enum<L>> NodeInfo derivePositions(@NotNull final PathPattern<L> pattern,
            final int words,
            @NotNull final long[][] follow,
            @NotNull final long[] positionLabels) {
        final ArrayDeque<PathPattern<L>> nodes = new ArrayDeque<>();
        final ArrayDeque<Boolean> visited = new ArrayDeque<>();
        final ArrayDeque<NodeInfo> results = new ArrayDeque<>();
        nodes.push(pattern);
        visited.push(Boolean.FALSE);
        int nextPosition = 1;
        while (!nodes.isEmpty()) {
            final PathPattern<L> node = nodes.pop();
            final boolean childrenVisited = visited.pop();
            if (!childrenVisited) {
                nodes.push(node);
                visited.push(Boolean.TRUE);
                if (node.kind() == PathPattern.THEN || node.kind() == PathPattern.OR) {
                    nodes.push(Objects.requireNonNull(node.right()));
                    visited.push(Boolean.FALSE);
                    nodes.push(Objects.requireNonNull(node.left()));
                    visited.push(Boolean.FALSE);
                } else if (node.kind() == PathPattern.STAR
                        || node.kind() == PathPattern.PLUS
                        || node.kind() == PathPattern.OPTIONAL) {
                    nodes.push(Objects.requireNonNull(node.left()));
                    visited.push(Boolean.FALSE);
                }
                continue;
            }
            switch (node.kind()) {
                case PathPattern.EMPTY -> results.push(NodeInfo.empty(words));
                case PathPattern.SET -> {
                    final long[] position = new long[words];
                    set(position, nextPosition);
                    long labelMask = 0L;
                    for (final L label : node.labels()) {
                        labelMask |= 1L << label.ordinal();
                    }
                    positionLabels[nextPosition] = labelMask;
                    results.push(new NodeInfo(false, position, position.clone()));
                    nextPosition++;
                }
                case PathPattern.THEN -> {
                    final NodeInfo right = results.pop();
                    final NodeInfo left = results.pop();
                    addFollow(follow, left.last, right.first);
                    final long[] first = left.nullable ? union(left.first, right.first) : left.first.clone();
                    final long[] last = right.nullable ? union(right.last, left.last) : right.last.clone();
                    results.push(new NodeInfo(left.nullable && right.nullable, first, last));
                }
                case PathPattern.OR -> {
                    final NodeInfo right = results.pop();
                    final NodeInfo left = results.pop();
                    results.push(new NodeInfo(
                            left.nullable || right.nullable,
                            union(left.first, right.first),
                            union(left.last, right.last)));
                }
                case PathPattern.STAR -> {
                    final NodeInfo operand = results.pop();
                    addFollow(follow, operand.last, operand.first);
                    results.push(new NodeInfo(true, operand.first.clone(), operand.last.clone()));
                }
                case PathPattern.PLUS -> {
                    final NodeInfo operand = results.pop();
                    addFollow(follow, operand.last, operand.first);
                    results.push(new NodeInfo(
                            operand.nullable,
                            operand.first.clone(),
                            operand.last.clone()));
                }
                case PathPattern.OPTIONAL -> {
                    final NodeInfo operand = results.pop();
                    results.push(new NodeInfo(true, operand.first.clone(), operand.last.clone()));
                }
                default -> throw new AssertionError("unknown path-pattern kind " + node.kind());
            }
        }
        if (results.size() != 1) {
            throw new AssertionError("path-pattern post-order produced " + results.size() + " roots");
        }
        return results.pop();
    }

    /**
     * Builds one position bitset for each label ordinal.
     *
     * @param positionLabels the label mask for each position
     * @param labelCount the number of label ordinals
     * @param words the words in each position bitset
     * @return label-indexed position bitsets
     */
    @NotNull
    private static long[][] positionsByLabel(@NotNull final long[] positionLabels,
            final int labelCount,
            final int words) {
        final long[][] result = new long[labelCount][words];
        for (int position = 1; position < positionLabels.length; position++) {
            final long mask = positionLabels[position];
            for (int label = 0; label < labelCount; label++) {
                if ((mask & 1L << label) != 0L) {
                    set(result[label], position);
                }
            }
        }
        return result;
    }

    /**
     * Performs breadth-first subset construction in ascending label order.
     *
     * @param pattern the source pattern, used in the state-limit exception
     * @param labelCount the number of labels
     * @param words the words in each position bitset
     * @param follow the follow-position table
     * @param finals the accepting positions
     * @param positionsByLabel positions carrying each label
     * @return the compiled deterministic automaton
     * @throws IllegalArgumentException if discovery exceeds the state limit
     */
    @NotNull
    private static Compiled determinise(@NotNull final PathPattern<?> pattern,
            final int labelCount,
            final int words,
            @NotNull final long[][] follow,
            @NotNull final long[] finals,
            @NotNull final long[][] positionsByLabel) {
        final ArrayList<long[]> states = new ArrayList<>();
        final Map<BitsKey, Integer> numbers = new HashMap<>();
        final long[] start = new long[words];
        set(start, ResolutionPolicy.START_STATE);
        states.add(start);
        numbers.put(new BitsKey(start), ResolutionPolicy.START_STATE);
        final int[] transitions = new int[ResolutionPolicy.MAX_STATES * labelCount];
        Arrays.fill(transitions, ResolutionPolicy.DEAD_STATE);
        final long[] accepting = new long[(ResolutionPolicy.MAX_STATES + Long.SIZE - 1) / Long.SIZE];
        for (int state = 0; state < states.size(); state++) {
            final long[] positions = states.get(state);
            if (intersects(positions, finals)) {
                set(accepting, state);
            }
            final long[] nextPositions = followedBy(positions, follow, words);
            for (int label = 0; label < labelCount; label++) {
                final long[] target = intersection(nextPositions, positionsByLabel[label]);
                if (isEmpty(target)) {
                    continue;
                }
                final BitsKey key = new BitsKey(target);
                Integer targetState = numbers.get(key);
                if (targetState == null) {
                    if (states.size() == ResolutionPolicy.MAX_STATES) {
                        throw new IllegalArgumentException(
                                "path pattern needs more than " + ResolutionPolicy.MAX_STATES
                                        + " DFA states: " + pattern);
                    }
                    targetState = states.size();
                    states.add(target);
                    numbers.put(key, targetState);
                }
                transitions[state * labelCount + label] = targetState;
            }
        }
        final int stateCount = states.size();
        return new Compiled(
                stateCount,
                Arrays.copyOf(transitions, stateCount * labelCount),
                Arrays.copyOf(accepting, (stateCount + Long.SIZE - 1) / Long.SIZE));
    }

    /**
     * Unions the follow sets of all positions in a DFA subset.
     *
     * @param positions the current subset
     * @param follow the follow-position table
     * @param words the words in the result
     * @return the union of all selected follow sets
     */
    @NotNull
    private static long[] followedBy(@NotNull final long[] positions,
            @NotNull final long[][] follow,
            final int words) {
        final long[] result = new long[words];
        for (int word = 0; word < positions.length; word++) {
            long remaining = positions[word];
            while (remaining != 0L) {
                final int bit = Long.numberOfTrailingZeros(remaining);
                final int position = word * Long.SIZE + bit;
                orInto(result, follow[position]);
                remaining &= remaining - 1L;
            }
        }
        return result;
    }

    /**
     * Adds {@code targets} to every follow set selected by {@code positions}.
     *
     * @param follow the follow-position table
     * @param positions the positions whose follow sets change
     * @param targets the positions to add
     */
    private static void addFollow(@NotNull final long[][] follow,
            @NotNull final long[] positions,
            @NotNull final long[] targets) {
        for (int word = 0; word < positions.length; word++) {
            long remaining = positions[word];
            while (remaining != 0L) {
                final int bit = Long.numberOfTrailingZeros(remaining);
                final int position = word * Long.SIZE + bit;
                orInto(follow[position], targets);
                remaining &= remaining - 1L;
            }
        }
    }

    /**
     * Returns the bitwise union of two equally sized position sets.
     *
     * @param first the first set
     * @param second the second set
     * @return a new union set
     */
    @NotNull
    private static long[] union(@NotNull final long[] first, @NotNull final long[] second) {
        final long[] result = first.clone();
        orInto(result, second);
        return result;
    }

    /**
     * Returns the bitwise intersection of two equally sized position sets.
     *
     * @param first the first set
     * @param second the second set
     * @return a new intersection set
     */
    @NotNull
    private static long[] intersection(@NotNull final long[] first, @NotNull final long[] second) {
        final long[] result = new long[first.length];
        for (int word = 0; word < first.length; word++) {
            result[word] = first[word] & second[word];
        }
        return result;
    }

    /**
     * Unions {@code source} into {@code target} in place.
     *
     * @param target the mutable target set
     * @param source the source set
     */
    private static void orInto(@NotNull final long[] target, @NotNull final long[] source) {
        for (int word = 0; word < target.length; word++) {
            target[word] |= source[word];
        }
    }

    /**
     * Tests whether two position sets intersect.
     *
     * @param first the first set
     * @param second the second set
     * @return {@code true} when at least one position occurs in both sets
     */
    private static boolean intersects(@NotNull final long[] first, @NotNull final long[] second) {
        for (int word = 0; word < first.length; word++) {
            if ((first[word] & second[word]) != 0L) {
                return true;
            }
        }
        return false;
    }

    /**
     * Tests whether a position set is empty.
     *
     * @param bits the position set
     * @return {@code true} when no position is set
     */
    private static boolean isEmpty(@NotNull final long[] bits) {
        for (final long word : bits) {
            if (word != 0L) {
                return false;
            }
        }
        return true;
    }

    /**
     * Sets one bit by absolute index.
     *
     * @param bits the target bitset
     * @param index the bit index
     */
    private static void set(@NotNull final long[] bits, final int index) {
        bits[index / Long.SIZE] |= 1L << index;
    }

    /**
     * Holds nullable, first-position and last-position results for one expanded occurrence.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class NodeInfo {

        /**
         * Whether the occurrence admits the empty path.
         */
        private final boolean nullable;

        /**
         * First positions of the occurrence.
         */
        @NotNull
        private final long[] first;

        /**
         * Last positions of the occurrence.
         */
        @NotNull
        private final long[] last;

        /**
         * Creates one post-order result.
         *
         * @param nullable whether the occurrence admits the empty path
         * @param first its first positions
         * @param last its last positions
         */
        private NodeInfo(final boolean nullable,
                @NotNull final long[] first,
                @NotNull final long[] last) {
            this.nullable = nullable;
            this.first = first;
            this.last = last;
        }

        /**
         * Creates the nullable result of an empty expression.
         *
         * @param words the words in each position set
         * @return a result with empty first and last sets
         */
        @NotNull
        private static NodeInfo empty(final int words) {
            return new NodeInfo(true, new long[words], new long[words]);
        }
    }

    /**
     * Carries the arrays produced by one successful compilation.
     *
     * @param stateCount the reachable deterministic state count
     * @param transitions the row-major transition table
     * @param accepting the accepting-state bitset
     * @author Erik Pförtner
     * @since 0.1.0
     */
    record Compiled(int stateCount, @NotNull int[] transitions, @NotNull long[] accepting) {
    }

    /**
     * Provides content equality and hashing for an immutable position bitset used as a map key.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class BitsKey {

        /**
         * Immutable bitset owned by a discovered or prospective DFA state.
         */
        @NotNull
        private final long[] bits;

        /**
         * Cached content hash used by subset lookup.
         */
        private final int hash;

        /**
         * Wraps an array that is never mutated after this call.
         *
         * @param bits the immutable position bitset
         */
        private BitsKey(@NotNull final long[] bits) {
            this.bits = bits;
            this.hash = Arrays.hashCode(bits);
        }

        /**
         * Compares position-bitset content.
         *
         * @param other the candidate key, which may be {@code null}
         * @return {@code true} when both keys carry equal words
         */
        @Override
        public boolean equals(@Nullable final Object other) {
            return this == other
                    || other instanceof BitsKey key
                    && this.hash == key.hash
                    && Arrays.equals(this.bits, key.bits);
        }

        /**
         * Returns the cached array-content hash.
         *
         * @return the deterministic content hash
         */
        @Override
        public int hashCode() {
            return this.hash;
        }
    }
}
