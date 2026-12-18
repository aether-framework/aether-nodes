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

package de.splatgames.aether.nodes.preprocess.token.internal;

import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.NotNull;

import java.util.Arrays;
import java.util.Objects;

/**
 * Interns immutable Prosser hide sets under compact integer identifiers.
 *
 * <p>Identifier zero is permanently assigned to the empty set. All non-empty sets use sorted, duplicate-free arrays,
 * so membership and content interning are deterministic. Pair-operation caches avoid repeatedly merging the same sets
 * during rescanning.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@ApiStatus.Internal
public final class HideSets {

    /**
     * Largest array size supported by the VM's ordinary array allocation path.
     */
    private static final int MAX_ARRAY_SIZE = Integer.MAX_VALUE - 8;

    /**
     * Load numerator for open-addressed tables.
     */
    private static final int LOAD_NUMERATOR = 2;

    /**
     * Load denominator for open-addressed tables.
     */
    private static final int LOAD_DENOMINATOR = 3;

    /**
     * Interned set contents by identifier.
     */
    @NotNull
    private int[][] sets = new int[16][];

    /**
     * Open-addressed set identifiers plus one.
     */
    @NotNull
    private int[] table = new int[32];

    /**
     * Number of allocated set identifiers.
     */
    private int count = 1;

    /**
     * Memoized additions.
     */
    @NotNull
    private final PairCache additions = new PairCache();

    /**
     * Memoized unions.
     */
    @NotNull
    private final PairCache unions = new PairCache();

    /**
     * Memoized intersections.
     */
    @NotNull
    private final PairCache intersections = new PairCache();

    /**
     * Creates an interner containing the canonical empty set.
     */
    public HideSets() {
        this.sets[0] = new int[0];
        this.insertTable(0);
    }

    /**
     * Returns the canonical empty-set identifier.
     *
     * @return zero
     */
    public int empty() {
        return 0;
    }

    /**
     * Tests membership in one interned set.
     *
     * @param setId the set identifier
     * @param macroId the non-negative macro identifier
     * @return {@code true} when the set contains the macro identifier
     * @throws IndexOutOfBoundsException if {@code setId} is unknown
     * @throws IllegalArgumentException if {@code macroId} is negative
     */
    public boolean contains(final int setId, final int macroId) {
        this.checkSet(setId);
        checkMacro(macroId);
        return Arrays.binarySearch(this.sets[setId], macroId) >= 0;
    }

    /**
     * Adds one macro identifier to a set and interns the result.
     *
     * @param setId the set identifier
     * @param macroId the non-negative macro identifier
     * @return the identifier of the augmented set
     * @throws IndexOutOfBoundsException if {@code setId} is unknown
     * @throws IllegalArgumentException if {@code macroId} is negative
     */
    public int add(final int setId, final int macroId) {
        this.checkSet(setId);
        checkMacro(macroId);
        final int cached = this.additions.find(setId, macroId);
        if (cached >= 0) {
            return cached;
        }
        final int[] source = this.sets[setId];
        final int found = Arrays.binarySearch(source, macroId);
        final int result;
        if (found >= 0) {
            result = setId;
        } else {
            final int insertion = -found - 1;
            final int[] values = new int[source.length + 1];
            System.arraycopy(source, 0, values, 0, insertion);
            values[insertion] = macroId;
            System.arraycopy(source, insertion, values, insertion + 1, source.length - insertion);
            result = this.intern(values);
        }
        this.additions.put(setId, macroId, result);
        return result;
    }

    /**
     * Unions two interned sets.
     *
     * @param leftId the first set identifier
     * @param rightId the second set identifier
     * @return the identifier of the canonical union
     * @throws IndexOutOfBoundsException if either identifier is unknown
     */
    public int union(final int leftId, final int rightId) {
        this.checkSet(leftId);
        this.checkSet(rightId);
        final int first = Math.min(leftId, rightId);
        final int second = Math.max(leftId, rightId);
        final int cached = this.unions.find(first, second);
        if (cached >= 0) {
            return cached;
        }
        final int result;
        if (first == 0 || first == second) {
            result = second;
        } else {
            result = this.intern(mergeUnion(this.sets[first], this.sets[second]));
        }
        this.unions.put(first, second, result);
        return result;
    }

    /**
     * Intersects two interned sets.
     *
     * @param leftId the first set identifier
     * @param rightId the second set identifier
     * @return the identifier of the canonical intersection
     * @throws IndexOutOfBoundsException if either identifier is unknown
     */
    public int intersect(final int leftId, final int rightId) {
        this.checkSet(leftId);
        this.checkSet(rightId);
        final int first = Math.min(leftId, rightId);
        final int second = Math.max(leftId, rightId);
        final int cached = this.intersections.find(first, second);
        if (cached >= 0) {
            return cached;
        }
        final int result;
        if (first == 0 || first == second) {
            result = first;
        } else {
            result = this.intern(mergeIntersection(this.sets[first], this.sets[second]));
        }
        this.intersections.put(first, second, result);
        return result;
    }

    /**
     * Returns the number of members in one interned set.
     *
     * @param setId the set identifier
     * @return the member count
     * @throws IndexOutOfBoundsException if {@code setId} is unknown
     */
    public int size(final int setId) {
        this.checkSet(setId);
        return this.sets[setId].length;
    }

    /**
     * Returns a defensive snapshot of one interned set.
     *
     * @param setId the set identifier
     * @return the sorted macro identifiers
     * @throws IndexOutOfBoundsException if {@code setId} is unknown
     */
    @NotNull
    public int[] toArray(final int setId) {
        this.checkSet(setId);
        return this.sets[setId].clone();
    }

    /**
     * Finds or creates the identifier for one canonical value array.
     *
     * @param values sorted, unique values owned by this call
     * @return the interned identifier
     */
    private int intern(@NotNull final int[] values) {
        final int mask = this.table.length - 1;
        int slot = mix(Arrays.hashCode(values)) & mask;
        while (this.table[slot] != 0) {
            final int existing = this.table[slot] - 1;
            if (Arrays.equals(this.sets[existing], values)) {
                return existing;
            }
            slot = slot + 1 & mask;
        }
        this.ensureSetCapacity();
        if ((this.count + 1L) * LOAD_DENOMINATOR > (long) this.table.length * LOAD_NUMERATOR) {
            this.resizeTable(this.table.length << 1);
            return this.intern(values);
        }
        final int identifier = this.count++;
        this.sets[identifier] = values;
        this.insertTable(identifier);
        return identifier;
    }

    /**
     * Ensures space for one additional set identifier.
     */
    private void ensureSetCapacity() {
        if (this.count < this.sets.length) {
            return;
        }
        final long candidate = this.sets.length + (long) (this.sets.length >> 1) + 1L;
        final int capacity = (int) Math.min(candidate, MAX_ARRAY_SIZE);
        if (capacity <= this.sets.length) {
            throw new OutOfMemoryError("too many hide sets");
        }
        this.sets = Arrays.copyOf(this.sets, capacity);
    }

    /**
     * Rebuilds the content-interning table at a larger power-of-two capacity.
     *
     * @param capacity the new capacity
     */
    private void resizeTable(final int capacity) {
        if (capacity <= 0 || capacity > 1 << 30) {
            throw new OutOfMemoryError("too many hide sets");
        }
        this.table = new int[capacity];
        for (int identifier = 0; identifier < this.count; identifier++) {
            this.insertTable(identifier);
        }
    }

    /**
     * Inserts one existing identifier into the current content table.
     *
     * @param identifier the existing identifier
     */
    private void insertTable(final int identifier) {
        final int mask = this.table.length - 1;
        int slot = mix(Arrays.hashCode(this.sets[identifier])) & mask;
        while (this.table[slot] != 0) {
            slot = slot + 1 & mask;
        }
        this.table[slot] = identifier + 1;
    }

    /**
     * Validates a set identifier.
     *
     * @param setId the candidate identifier
     */
    private void checkSet(final int setId) {
        Objects.checkIndex(setId, this.count);
    }

    /**
     * Validates a macro identifier.
     *
     * @param macroId the candidate identifier
     * @throws IllegalArgumentException if {@code macroId} is negative
     */
    private static void checkMacro(final int macroId) {
        if (macroId < 0) {
            throw new IllegalArgumentException("macroId must not be negative: " + macroId);
        }
    }

    /**
     * Merges two sorted arrays as a mathematical union.
     *
     * @param left first array
     * @param right second array
     * @return a sorted, unique union
     */
    @NotNull
    private static int[] mergeUnion(@NotNull final int[] left, @NotNull final int[] right) {
        final int[] merged = new int[left.length + right.length];
        int leftIndex = 0;
        int rightIndex = 0;
        int output = 0;
        while (leftIndex < left.length || rightIndex < right.length) {
            final int value;
            if (rightIndex >= right.length || leftIndex < left.length && left[leftIndex] < right[rightIndex]) {
                value = left[leftIndex++];
            } else if (leftIndex >= left.length || right[rightIndex] < left[leftIndex]) {
                value = right[rightIndex++];
            } else {
                value = left[leftIndex++];
                rightIndex++;
            }
            merged[output++] = value;
        }
        return Arrays.copyOf(merged, output);
    }

    /**
     * Merges two sorted arrays as a mathematical intersection.
     *
     * @param left first array
     * @param right second array
     * @return a sorted, unique intersection
     */
    @NotNull
    private static int[] mergeIntersection(@NotNull final int[] left, @NotNull final int[] right) {
        final int[] merged = new int[Math.min(left.length, right.length)];
        int leftIndex = 0;
        int rightIndex = 0;
        int output = 0;
        while (leftIndex < left.length && rightIndex < right.length) {
            if (left[leftIndex] < right[rightIndex]) {
                leftIndex++;
            } else if (right[rightIndex] < left[leftIndex]) {
                rightIndex++;
            } else {
                merged[output++] = left[leftIndex++];
                rightIndex++;
            }
        }
        return Arrays.copyOf(merged, output);
    }

    /**
     * Mixes one deterministic content hash for power-of-two indexing.
     *
     * @param value input hash
     * @return mixed hash
     */
    private static int mix(final int value) {
        int mixed = value;
        mixed ^= mixed >>> 16;
        mixed *= 0x7feb352d;
        mixed ^= mixed >>> 15;
        mixed *= 0x846ca68b;
        return mixed ^ mixed >>> 16;
    }

    /**
     * Small open-addressed map from pairs of non-negative integers to result identifiers.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class PairCache {

        /**
         * Pair keys.
         */
        @NotNull private long[] keys = new long[16];
        /**
         * Cached result identifiers plus one.
         */
        @NotNull private int[] values = new int[16];
        /**
         * Occupied slots.
         */
        @NotNull private boolean[] occupied = new boolean[16];
        /**
         * Entry count.
         */
        private int size;

        /**
         * Finds a cached pair.
         *
         * @param first first integer
         * @param second second integer
         * @return cached result, or {@code -1}
         */
        private int find(final int first, final int second) {
            final long key = pair(first, second);
            final int mask = this.keys.length - 1;
            int slot = mixLong(key) & mask;
            while (this.occupied[slot]) {
                if (this.keys[slot] == key) {
                    return this.values[slot] - 1;
                }
                slot = slot + 1 & mask;
            }
            return -1;
        }

        /**
         * Records a cached pair result.
         *
         * @param first first integer
         * @param second second integer
         * @param result result identifier
         */
        private void put(final int first, final int second, final int result) {
            if ((this.size + 1L) * LOAD_DENOMINATOR > (long) this.keys.length * LOAD_NUMERATOR) {
                this.resize(this.keys.length << 1);
            }
            final long key = pair(first, second);
            final int mask = this.keys.length - 1;
            int slot = mixLong(key) & mask;
            while (this.occupied[slot]) {
                if (this.keys[slot] == key) {
                    this.values[slot] = result + 1;
                    return;
                }
                slot = slot + 1 & mask;
            }
            this.occupied[slot] = true;
            this.keys[slot] = key;
            this.values[slot] = result + 1;
            this.size++;
        }

        /**
         * Rebuilds the cache.
         *
         * @param capacity larger power-of-two capacity
         */
        private void resize(final int capacity) {
            if (capacity <= 0 || capacity > 1 << 30) {
                throw new OutOfMemoryError("hide-set operation cache is too large");
            }
            final long[] oldKeys = this.keys;
            final int[] oldValues = this.values;
            final boolean[] oldOccupied = this.occupied;
            this.keys = new long[capacity];
            this.values = new int[capacity];
            this.occupied = new boolean[capacity];
            this.size = 0;
            for (int index = 0; index < oldKeys.length; index++) {
                if (oldOccupied[index]) {
                    final long key = oldKeys[index];
                    this.put((int) (key >>> 32), (int) key, oldValues[index] - 1);
                }
            }
        }

        /**
         * Encodes two integers losslessly.
         *
         * @param first first integer
         * @param second second integer
         * @return packed pair
         */
        private static long pair(final int first, final int second) {
            return (long) first << 32 | second & 0xffff_ffffL;
        }

        /**
         * Mixes a packed pair for power-of-two indexing.
         *
         * @param value packed pair
         * @return mixed hash
         */
        private static int mixLong(final long value) {
            long mixed = value;
            mixed ^= mixed >>> 33;
            mixed *= 0xff51afd7ed558ccdL;
            mixed ^= mixed >>> 33;
            mixed *= 0xc4ceb9fe1a85ec53L;
            mixed ^= mixed >>> 33;
            return (int) mixed;
        }
    }
}
