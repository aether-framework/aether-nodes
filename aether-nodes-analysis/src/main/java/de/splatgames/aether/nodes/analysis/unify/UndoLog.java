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

package de.splatgames.aether.nodes.analysis.unify;

import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.Arrays;

/**
 * Stores primitive table mutations without allocating one object per write.
 *
 * <p>Parallel arrays keep the hot speculative path compact. Entries are restored in reverse order because later writes
 * may depend on earlier parent, rank, level or value changes.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class UndoLog {

    /**
     * Initial number of entries retained by a small log.
     */
    private static final int INITIAL_CAPACITY = 16;

    /**
     * Capacity above which clearing releases a large speculative allocation.
     */
    private static final int RETAINED_CAPACITY_LIMIT = 1_048_576;

    /**
     * Mutation kind for a parent-array write.
     */
    private static final byte PARENT = 0;

    /**
     * Mutation kind for a rank-array write.
     */
    private static final byte RANK = 1;

    /**
     * Mutation kind for a level-array write.
     */
    private static final byte LEVEL = 2;

    /**
     * Mutation kind for a value-array write.
     */
    private static final byte VALUE = 3;

    /**
     * Mutation kinds in append order.
     */
    @NotNull
    private byte[] kinds = new byte[INITIAL_CAPACITY];

    /**
     * Table indices in append order.
     */
    @NotNull
    private int[] indices = new int[INITIAL_CAPACITY];

    /**
     * Previous primitive values for parent, rank and level entries.
     */
    @NotNull
    private int[] oldInts = new int[INITIAL_CAPACITY];

    /**
     * Previous references for value entries.
     */
    @NotNull
    private Object[] oldValues = new Object[INITIAL_CAPACITY];

    /**
     * Number of active entries.
     */
    private int length;

    /**
     * Creates an empty mutation log.
     */
    UndoLog() {
    }

    /**
     * Returns the active entry count.
     *
     * @return the number of writes available for rollback
     */
    int length() {
        return this.length;
    }

    /**
     * Records a parent-array write.
     *
     * @param index the changed slot
     * @param oldValue the value before the write
     */
    void pushParent(final int index, final int oldValue) {
        this.pushInt(PARENT, index, oldValue);
    }

    /**
     * Records a rank-array write.
     *
     * @param index the changed slot
     * @param oldValue the value before the write
     */
    void pushRank(final int index, final int oldValue) {
        this.pushInt(RANK, index, oldValue);
    }

    /**
     * Records a level-array write.
     *
     * @param index the changed slot
     * @param oldValue the value before the write
     */
    void pushLevel(final int index, final int oldValue) {
        this.pushInt(LEVEL, index, oldValue);
    }

    /**
     * Records a value-array write.
     *
     * @param index the changed slot
     * @param oldValue the reference before the write, or {@code null}
     */
    void pushValue(final int index, @Nullable final Object oldValue) {
        this.ensureCapacity();
        this.kinds[this.length] = VALUE;
        this.indices[this.length] = index;
        this.oldValues[this.length] = oldValue;
        this.length++;
    }

    /**
     * Restores entries down to a prior boundary and removes the restored suffix.
     *
     * @param targetLength the boundary captured by a snapshot
     * @param table the table whose arrays receive the old values
     * @throws IllegalStateException if an entry has an unknown internal discriminator
     */
    void truncate(final int targetLength, @NotNull final UnificationTable<?> table) {
        while (this.length > targetLength) {
            final int entry = --this.length;
            final int index = this.indices[entry];
            switch (this.kinds[entry]) {
                case PARENT -> table.restoreParent(index, this.oldInts[entry]);
                case RANK -> table.restoreRank(index, this.oldInts[entry]);
                case LEVEL -> table.restoreLevel(index, this.oldInts[entry]);
                case VALUE -> {
                    table.restoreValue(index, this.oldValues[entry]);
                    this.oldValues[entry] = null;
                }
                default -> throw new IllegalStateException("unknown undo-log entry kind " + this.kinds[entry]);
            }
        }
    }

    /**
     * Removes every entry and releases exceptionally large backing arrays.
     */
    void clear() {
        Arrays.fill(this.oldValues, 0, this.length, null);
        this.length = 0;
        if (this.kinds.length > RETAINED_CAPACITY_LIMIT) {
            this.kinds = new byte[INITIAL_CAPACITY];
            this.indices = new int[INITIAL_CAPACITY];
            this.oldInts = new int[INITIAL_CAPACITY];
            this.oldValues = new Object[INITIAL_CAPACITY];
        }
    }

    /**
     * Appends a primitive mutation entry.
     *
     * @param kind the parent, rank or level discriminator
     * @param index the changed slot
     * @param oldValue the primitive value before the write
     */
    private void pushInt(final byte kind, final int index, final int oldValue) {
        this.ensureCapacity();
        this.kinds[this.length] = kind;
        this.indices[this.length] = index;
        this.oldInts[this.length] = oldValue;
        this.length++;
    }

    /**
     * Ensures that one more entry fits in every parallel array.
     */
    private void ensureCapacity() {
        if (this.length < this.kinds.length) {
            return;
        }
        final int capacity = Math.multiplyExact(this.kinds.length, 2);
        this.kinds = Arrays.copyOf(this.kinds, capacity);
        this.indices = Arrays.copyOf(this.indices, capacity);
        this.oldInts = Arrays.copyOf(this.oldInts, capacity);
        this.oldValues = Arrays.copyOf(this.oldValues, capacity);
    }
}
