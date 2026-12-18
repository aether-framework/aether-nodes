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

package de.splatgames.aether.nodes.tree.internal;

import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Range;

import java.util.Arrays;
import java.util.Objects;

/**
 * Maps object identities to nullable values while retaining insertion slots in order.
 *
 * <p>The probe array stores insertion index plus one, with zero for an unused bucket and minus one for a tombstone.
 * Identity hashes choose probe positions but never establish equality because distinct objects can have colliding
 * hashes. Removed insertion slots remain addressable until compaction. Instances are mutable and not thread-safe; an
 * instance that is no longer mutated is safely shareable through a final field.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@ApiStatus.Internal
public final class IdentityTable {

    /**
     * Marks a key that has no live insertion slot.
     */
    public static final int ABSENT = -1;

    /**
     * Bounds accepted sizing hints without forcing an eager allocation of that size.
     */
    private static final int MAX_EXPECTED_SIZE = 1 << 30;

    /**
     * Avoids an excessive eager allocation for a hint that may never be filled.
     */
    private static final int MAX_INITIAL_TABLE_CAPACITY = 1 << 20;

    /**
     * Stores bucket states as zero, tombstone, or insertion index plus one.
     */
    @NotNull
    private int[] buckets;

    /**
     * Stores keys by stable insertion slot, with null in a removed slot.
     */
    @NotNull
    private Object[] keys;

    /**
     * Stores values parallel to {@link #keys}.
     */
    @NotNull
    private Object[] values;

    /**
     * Counts live key slots.
     */
    private int size;

    /**
     * Counts all allocated insertion slots, including removed slots.
     */
    private int entryCount;

    /**
     * Counts tombstones in the probe array.
     */
    private int tombstones;

    /**
     * Creates an empty table sized for an expected number of entries.
     *
     * <p>Large hints are accepted without immediately reserving their full potential heap footprint. Capacity grows as
     * entries are added.
     *
     * @param expectedSize the anticipated live entry count
     * @throws IllegalArgumentException if {@code expectedSize} is negative or greater than {@code 1 << 30}
     */
    public IdentityTable(@Range(from = 0, to = 1 << 30) final int expectedSize) {
        if (expectedSize < 0 || expectedSize > MAX_EXPECTED_SIZE) {
            throw new IllegalArgumentException("expectedSize " + expectedSize + " is outside 0.." + MAX_EXPECTED_SIZE);
        }
        final int bucketCapacity = initialBucketCapacity(expectedSize);
        final int entryCapacity = Math.max(4, Math.min(expectedSize, MAX_INITIAL_TABLE_CAPACITY >>> 1));
        this.buckets = new int[bucketCapacity];
        this.keys = new Object[entryCapacity];
        this.values = new Object[entryCapacity];
    }

    /**
     * Returns the number of live entries.
     *
     * @return the live key count
     */
    @Range(from = 0, to = Integer.MAX_VALUE)
    public int size() {
        return this.size;
    }

    /**
     * Returns the number of insertion slots ever assigned since the last compaction.
     *
     * @return the insertion-slot count, including removed slots
     */
    @Range(from = 0, to = Integer.MAX_VALUE)
    public int entryCount() {
        return this.entryCount;
    }

    /**
     * Locates a live key by identity.
     *
     * @param key the non-null key to find
     * @return its stable insertion slot, or {@link #ABSENT}
     * @throws NullPointerException if {@code key} is {@code null}
     */
    public int orderOf(@NotNull final Object key) {
        Objects.requireNonNull(key, "key");
        final int mask = this.buckets.length - 1;
        int bucket = mixedIdentityHash(key) & mask;
        while (true) {
            final int state = this.buckets[bucket];
            if (state == 0) {
                return ABSENT;
            }
            if (state > 0 && sameIdentity(this.keys[state - 1], key)) {
                return state - 1;
            }
            bucket = bucket + 1 & mask;
        }
    }

    /**
     * Adds a new insertion slot or replaces the value of an existing identity key.
     *
     * @param key the non-null identity key
     * @param value the nullable associated value
     * @return the existing or newly allocated insertion slot
     * @throws NullPointerException if {@code key} is {@code null}
     * @throws IllegalStateException if the table cannot grow further
     */
    public int add(@NotNull final Object key, @Nullable final Object value) {
        Objects.requireNonNull(key, "key");
        final int existing = this.orderOf(key);
        if (existing != ABSENT) {
            this.values[existing] = value;
            return existing;
        }
        this.ensureProbeCapacity();
        this.ensureEntryCapacity(this.entryCount + 1);

        final int order = this.entryCount;
        this.entryCount++;
        this.size++;
        this.keys[order] = key;
        this.values[order] = value;
        this.insertBucket(key, order);
        return order;
    }

    /**
     * Returns the key held in an insertion slot.
     *
     * @param order the insertion slot
     * @return the live key, or {@code null} when that slot was removed
     * @throws IllegalArgumentException if {@code order} is outside {@code 0..entryCount()-1}
     */
    @Nullable
    public Object keyAt(final int order) {
        this.requireOrder(order);
        return this.keys[order];
    }

    /**
     * Returns the nullable value held in an insertion slot.
     *
     * @param order the insertion slot
     * @return the associated value, or {@code null} for a null value or removed slot
     * @throws IllegalArgumentException if {@code order} is outside {@code 0..entryCount()-1}
     */
    @Nullable
    public Object valueAt(final int order) {
        this.requireOrder(order);
        return this.values[order];
    }

    /**
     * Replaces the nullable value at an allocated insertion slot.
     *
     * @param order the insertion slot
     * @param value the replacement value
     * @throws IllegalArgumentException if {@code order} is outside {@code 0..entryCount()-1}
     */
    public void setValueAt(final int order, @Nullable final Object value) {
        this.requireOrder(order);
        this.values[order] = value;
    }

    /**
     * Removes a live identity key without renumbering other insertion slots.
     *
     * @param key the non-null key to remove
     * @return {@code true} when a live entry was removed
     * @throws NullPointerException if {@code key} is {@code null}
     */
    public boolean remove(@NotNull final Object key) {
        Objects.requireNonNull(key, "key");
        final int mask = this.buckets.length - 1;
        int bucket = mixedIdentityHash(key) & mask;
        while (true) {
            final int state = this.buckets[bucket];
            if (state == 0) {
                return false;
            }
            if (state > 0 && sameIdentity(this.keys[state - 1], key)) {
                this.buckets[bucket] = -1;
                this.keys[state - 1] = null;
                this.values[state - 1] = null;
                this.size--;
                this.tombstones++;
                return true;
            }
            bucket = bucket + 1 & mask;
        }
    }

    /**
     * Copies live entries into a removal-free table in original insertion order.
     *
     * @return a fresh compact table
     */
    @NotNull
    public IdentityTable compacted() {
        final IdentityTable result = new IdentityTable(this.size);
        for (int order = 0; order < this.entryCount; order++) {
            final Object key = this.keys[order];
            if (key != null) {
                result.add(key, this.values[order]);
            }
        }
        return result;
    }

    /**
     * Replaces internal storage with a compacted representation while retaining table identity.
     *
     * <p>This operation is used only by an owning mutable collection after removals; insertion slots are internal to
     * that collection and may be renumbered.
     */
    public void compact() {
        final IdentityTable compacted = this.compacted();
        this.buckets = compacted.buckets;
        this.keys = compacted.keys;
        this.values = compacted.values;
        this.size = compacted.size;
        this.entryCount = compacted.entryCount;
        this.tombstones = 0;
    }

    /**
     * Calculates a bounded power-of-two starting capacity from a sizing hint.
     *
     * @param expectedSize the validated hint
     * @return a power of two between four and the eager allocation cap
     */
    private static int initialBucketCapacity(final int expectedSize) {
        final long desired = Math.max(4L, Math.min((long) expectedSize * 2L + 1L,
                MAX_INITIAL_TABLE_CAPACITY));
        int capacity = 4;
        while (capacity < desired) {
            capacity <<= 1;
        }
        return capacity;
    }

    /**
     * Mixes the upper identity-hash bits into the lower probe-position bits.
     *
     * @param key the identity key
     * @return the mixed identity hash
     */
    private static int mixedIdentityHash(@NotNull final Object key) {
        final int hash = System.identityHashCode(key);
        return hash ^ hash >>> 16;
    }

    /**
     * Compares two probe keys by identity, including a nullable removed-slot value.
     *
     * @param first the stored key
     * @param second the requested key
     * @return {@code true} only for the same object
     */
    // Identity is the table's key equivalence relation by design.
    @SuppressWarnings("ReferenceEquality")
    private static boolean sameIdentity(@Nullable final Object first, @NotNull final Object second) {
        return first == second;
    }

    /**
     * Rehashes before adding would exceed the one-half occupied-bucket threshold.
     *
     * @throws IllegalStateException if the probe array cannot double
     */
    private void ensureProbeCapacity() {
        if (this.size + this.tombstones + 1 <= this.buckets.length >>> 1) {
            return;
        }
        if (this.size + 1 <= this.buckets.length >>> 1) {
            this.rehash(this.buckets.length);
            return;
        }
        if (this.buckets.length >= MAX_EXPECTED_SIZE) {
            throw new IllegalStateException("identity table capacity limit exceeded");
        }
        this.rehash(this.buckets.length << 1);
    }

    /**
     * Grows insertion arrays without changing existing slot numbers.
     *
     * @param required the required slot count
     * @throws IllegalStateException if the insertion arrays cannot grow further
     */
    private void ensureEntryCapacity(final int required) {
        if (required <= this.keys.length) {
            return;
        }
        if (this.keys.length >= MAX_EXPECTED_SIZE) {
            throw new IllegalStateException("identity table entry limit exceeded");
        }
        final int capacity = Math.max(required, Math.min(MAX_EXPECTED_SIZE, this.keys.length << 1));
        this.keys = Arrays.copyOf(this.keys, capacity);
        this.values = Arrays.copyOf(this.values, capacity);
    }

    /**
     * Rebuilds probe buckets from live insertion slots.
     *
     * @param capacity the new power-of-two bucket count
     */
    private void rehash(final int capacity) {
        this.buckets = new int[capacity];
        this.tombstones = 0;
        for (int order = 0; order < this.entryCount; order++) {
            final Object key = this.keys[order];
            if (key != null) {
                this.insertBucket(key, order);
            }
        }
    }

    /**
     * Places a known-absent key in the first empty or tombstone probe bucket.
     *
     * @param key the key to place
     * @param order the insertion slot represented by the bucket
     */
    private void insertBucket(@NotNull final Object key, final int order) {
        final int mask = this.buckets.length - 1;
        int bucket = mixedIdentityHash(key) & mask;
        int firstTombstone = ABSENT;
        while (true) {
            final int state = this.buckets[bucket];
            if (state == 0) {
                final int target = firstTombstone == ABSENT ? bucket : firstTombstone;
                this.buckets[target] = order + 1;
                if (firstTombstone != ABSENT) {
                    this.tombstones--;
                }
                return;
            }
            if (state == -1 && firstTombstone == ABSENT) {
                firstTombstone = bucket;
            }
            bucket = bucket + 1 & mask;
        }
    }

    /**
     * Rejects an insertion slot outside the allocated prefix.
     *
     * @param order the candidate slot
     * @throws IllegalArgumentException if the slot is outside the allocated prefix
     */
    private void requireOrder(final int order) {
        if (order < 0 || order >= this.entryCount) {
            throw new IllegalArgumentException("order " + order + " is outside 0.." + (this.entryCount - 1));
        }
    }
}
