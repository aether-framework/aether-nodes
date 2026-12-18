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

package de.splatgames.aether.nodes.syntax.green.internal;

import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Range;

import java.util.Objects;

/**
 * Stores caller-defined interning keys in a deletion-free linear-probing table.
 *
 * <p>The caller probes from {@link #slotFor(int)} until {@link #entryAt(int)} is null, comparing the stored hash and
 * its own key predicate at occupied slots. {@link #insert(int, int, Object)} consumes the free slot and may resize, so
 * that slot must not be reused afterwards. Capacity is always a power of two and the load factor never exceeds one
 * half, which guarantees that every probe terminates. Instances are confined to one thread.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@ApiStatus.Internal
public final class InternTable {

    /**
     * Sets the initial power-of-two slot count used again after clearing.
     */
    private static final int INITIAL_CAPACITY = 64;

    /**
     * Leaves headroom beneath the largest practical array size while preserving a power of two.
     */
    private static final int MAX_CAPACITY = 1 << 30;

    /**
     * Stores non-null interned values at occupied probe slots.
     */
    @NotNull
    private Object[] entries;

    /**
     * Stores the caller's full probe hash parallel to {@link #entries}.
     */
    @NotNull
    private int[] hashes;

    /**
     * Counts occupied slots.
     */
    private int size;

    /**
     * Masks probe positions into the current power-of-two capacity.
     */
    private int mask;

    /**
     * Creates one empty initial table.
     */
    private InternTable() {
        this.entries = new Object[INITIAL_CAPACITY];
        this.hashes = new int[INITIAL_CAPACITY];
        this.mask = INITIAL_CAPACITY - 1;
    }

    /**
     * Creates an empty table with the fixed initial capacity.
     *
     * @return a new thread-confined table
     */
    @NotNull
    @Contract(value = "-> new", pure = true)
    public static InternTable create() {
        return new InternTable();
    }

    /**
     * Computes the first probe slot for a full caller hash.
     *
     * @param hash the caller-defined key hash
     * @return a valid slot in the current table
     */
    @Contract(pure = true)
    public @Range(from = 0, to = Integer.MAX_VALUE) int slotFor(final int hash) {
        return (hash ^ hash >>> 16) & this.mask;
    }

    /**
     * Advances a linear probe with wraparound.
     *
     * @param slot the current valid slot
     * @return the following valid slot
     * @throws IndexOutOfBoundsException if {@code slot} is outside the current table
     */
    @Contract(pure = true)
    public @Range(from = 0, to = Integer.MAX_VALUE) int next(final int slot) {
        Objects.checkIndex(slot, this.entries.length);
        return slot + 1 & this.mask;
    }

    /**
     * Returns the value occupying a probe slot.
     *
     * @param slot the valid probe slot
     * @return the stored value, or {@code null} when the slot is free
     * @throws IndexOutOfBoundsException if {@code slot} is outside the current table
     */
    @Nullable
    @Contract(pure = true)
    public Object entryAt(final int slot) {
        return this.entries[Objects.checkIndex(slot, this.entries.length)];
    }

    /**
     * Returns the caller hash stored at an occupied slot.
     *
     * @param slot the valid occupied probe slot
     * @return the full stored hash
     * @throws IndexOutOfBoundsException if {@code slot} is outside the current table
     */
    @Contract(pure = true)
    public int hashAt(final int slot) {
        return this.hashes[Objects.checkIndex(slot, this.hashes.length)];
    }

    /**
     * Inserts a non-null value at the free slot found by the caller, then resizes at one-half load.
     *
     * @param slot the currently free probe slot
     * @param hash the caller-defined full key hash
     * @param value the non-null value to retain
     * @throws NullPointerException if {@code value} is {@code null}
     * @throws IndexOutOfBoundsException if {@code slot} is outside the current table
     * @throws IllegalStateException if the slot is occupied or the table cannot grow further
     */
    public void insert(final int slot, final int hash, @NotNull final Object value) {
        Objects.requireNonNull(value, "value");
        Objects.checkIndex(slot, this.entries.length);
        if (this.entries[slot] != null) {
            throw new IllegalStateException("intern table slot is occupied");
        }
        this.entries[slot] = value;
        this.hashes[slot] = hash;
        this.size++;
        if (this.size >= this.entries.length / 2) {
            this.resize();
        }
    }

    /**
     * Returns the occupied slot count.
     *
     * @return the number of retained values
     */
    @Contract(pure = true)
    public @Range(from = 0, to = Integer.MAX_VALUE) int size() {
        return this.size;
    }

    /**
     * Discards all retained values and restores the fixed initial capacity.
     */
    public void clear() {
        this.entries = new Object[INITIAL_CAPACITY];
        this.hashes = new int[INITIAL_CAPACITY];
        this.size = 0;
        this.mask = INITIAL_CAPACITY - 1;
    }

    /**
     * Doubles capacity and reinserts every occupied slot from its stored full hash.
     *
     * @throws IllegalStateException if the table has reached its maximum capacity
     */
    private void resize() {
        if (this.entries.length >= MAX_CAPACITY) {
            throw new IllegalStateException("intern table capacity exhausted");
        }
        final Object[] oldEntries = this.entries;
        final int[] oldHashes = this.hashes;
        final int newCapacity = oldEntries.length << 1;
        this.entries = new Object[newCapacity];
        this.hashes = new int[newCapacity];
        this.mask = newCapacity - 1;
        for (int oldSlot = 0; oldSlot < oldEntries.length; oldSlot++) {
            final Object entry = oldEntries[oldSlot];
            if (entry != null) {
                final int hash = oldHashes[oldSlot];
                int newSlot = this.slotFor(hash);
                while (this.entries[newSlot] != null) {
                    newSlot = this.next(newSlot);
                }
                this.entries[newSlot] = entry;
                this.hashes[newSlot] = hash;
            }
        }
    }
}
