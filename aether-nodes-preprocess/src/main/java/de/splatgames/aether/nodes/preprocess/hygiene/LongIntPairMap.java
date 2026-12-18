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

package de.splatgames.aether.nodes.preprocess.hygiene;

import org.jetbrains.annotations.NotNull;

import java.util.Arrays;
import java.util.Objects;

/**
 * Stores primitive long keys with two non-negative integer values by open addressing.
 *
 * <p>The first-value array carries occupancy, so every {@code long} is a valid key. Murmur3 finalization disperses memo
 * keys whose variation is confined to either 32-bit half. The map is confined to the owning hygiene-table monitor.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class LongIntPairMap {

    /**
     * Maximum power-of-two slot count supported by array indexing.
     */
    private static final int MAX_CAPACITY = 1 << 30;

    /**
     * Stored keys; validity is determined by the corresponding first value.
     */
    private long[] keys;

    /**
     * First stored values, with {@code -1} denoting an empty slot.
     */
    private int[] first;

    /**
     * Second stored values.
     */
    private int[] second;

    /**
     * Bit mask used to wrap probe indices.
     */
    private int mask;

    /**
     * Number of occupied slots.
     */
    private int size;

    /**
     * Creates an empty map with sixteen slots.
     */
    LongIntPairMap() {
        this.keys = new long[16];
        this.first = emptyValues(16);
        this.second = new int[16];
        this.mask = 15;
    }

    /**
     * Finds a key's occupied slot.
     *
     * @param key the key, including any negative value
     * @return the occupied slot, or {@code -1} when absent
     */
    int find(final long key) {
        int slot = slot(key, this.mask);
        while (this.first[slot] >= 0) {
            if (this.keys[slot] == key) {
                return slot;
            }
            slot = (slot + 1) & this.mask;
        }
        return -1;
    }

    /**
     * Returns the first value at an occupied slot.
     *
     * @param slot the slot returned by {@link #find(long)}
     * @return the non-negative first value
     * @throws IndexOutOfBoundsException if {@code slot} is outside the table
     * @throws IllegalStateException if {@code slot} is empty
     */
    int first(final int slot) {
        Objects.checkIndex(slot, this.first.length);
        if (this.first[slot] < 0) {
            throw new IllegalStateException("empty hygiene table slot " + slot);
        }
        return this.first[slot];
    }

    /**
     * Returns the second value at an occupied slot.
     *
     * @param slot the slot returned by {@link #find(long)}
     * @return the non-negative second value
     * @throws IndexOutOfBoundsException if {@code slot} is outside the table
     * @throws IllegalStateException if {@code slot} is empty
     */
    int second(final int slot) {
        Objects.checkIndex(slot, this.first.length);
        if (this.first[slot] < 0) {
            throw new IllegalStateException("empty hygiene table slot " + slot);
        }
        return this.second[slot];
    }

    /**
     * Inserts a key and its two values.
     *
     * @param key the new key
     * @param firstValue the non-negative first value
     * @param secondValue the non-negative second value
     * @throws IllegalArgumentException if either value is negative
     * @throws IllegalStateException if the key is already present or the maximum capacity is exhausted
     */
    void put(final long key, final int firstValue, final int secondValue) {
        if (firstValue < 0 || secondValue < 0) {
            throw new IllegalArgumentException("hygiene table values must be non-negative");
        }
        if (this.find(key) >= 0) {
            throw new IllegalStateException("duplicate hygiene table key " + key);
        }
        if (this.size + 1 > this.keys.length / 2) {
            this.grow();
        }
        this.insertAbsent(key, firstValue, secondValue);
    }

    /**
     * Returns the number of mappings.
     *
     * @return the occupied-slot count
     */
    int size() {
        return this.size;
    }

    /**
     * Counts occupied slots examined while finding one present key.
     *
     * <p>This internal metric lets distribution tests assert lookup work without treating elapsed time as an oracle.
     *
     * @param key the present key to inspect
     * @return the positive number of occupied slots examined
     * @throws IllegalArgumentException if the key is absent
     */
    int lookupWork(final long key) {
        int work = 0;
        int slot = slot(key, this.mask);
        while (this.first[slot] >= 0) {
            work++;
            if (this.keys[slot] == key) {
                return work;
            }
            slot = (slot + 1) & this.mask;
        }
        throw new IllegalArgumentException("absent hygiene table key " + key);
    }

    /**
     * Doubles the table and rehashes every mapping.
     *
     * @throws IllegalStateException if the maximum capacity is already in use
     */
    private void grow() {
        if (this.keys.length == MAX_CAPACITY) {
            throw new IllegalStateException("hygiene table capacity exhausted");
        }
        final long[] oldKeys = this.keys;
        final int[] oldFirst = this.first;
        final int[] oldSecond = this.second;
        final int capacity = oldKeys.length << 1;
        this.keys = new long[capacity];
        this.first = emptyValues(capacity);
        this.second = new int[capacity];
        this.mask = capacity - 1;
        this.size = 0;
        for (int index = 0; index < oldKeys.length; index++) {
            if (oldFirst[index] >= 0) {
                this.insertAbsent(oldKeys[index], oldFirst[index], oldSecond[index]);
            }
        }
    }

    /**
     * Inserts into the current table without checking for growth or duplication.
     *
     * @param key the absent key
     * @param firstValue the first value
     * @param secondValue the second value
     */
    private void insertAbsent(final long key, final int firstValue, final int secondValue) {
        int slot = slot(key, this.mask);
        while (this.first[slot] >= 0) {
            slot = (slot + 1) & this.mask;
        }
        this.keys[slot] = key;
        this.first[slot] = firstValue;
        this.second[slot] = secondValue;
        this.size++;
    }

    /**
     * Allocates an occupancy array initialized to the empty sentinel.
     *
     * @param capacity the array length
     * @return the initialized array
     */
    @NotNull
    private static int[] emptyValues(final int capacity) {
        final int[] values = new int[capacity];
        Arrays.fill(values, -1);
        return values;
    }

    /**
     * Maps a key to its initial slot with the Murmur3 64-bit finalizer.
     *
     * @param key the key to disperse
     * @param mask the current table mask
     * @return the initial probe slot
     */
    private static int slot(final long key, final int mask) {
        long hash = key;
        hash ^= hash >>> 33;
        hash *= 0xff51afd7ed558ccdL;
        hash ^= hash >>> 33;
        hash *= 0xc4ceb9fe1a85ec53L;
        hash ^= hash >>> 33;
        return (int) hash & mask;
    }
}
