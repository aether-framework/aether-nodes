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

package de.splatgames.aether.nodes.lex;

import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.CheckReturnValue;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Range;

import java.util.Arrays;
import java.util.Objects;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Interns immutable lexer-mode stacks to dense session-local integer states.
 *
 * <p>The base stack is state {@code 0}. New ids are assigned in first-intern order and remain stable for the lifetime
 * of the table. They are meaningful only with the table that assigned them and must not be persisted. Sharing a table
 * across files makes ids depend on deterministic file processing order. {@link #UNINTERNED} reports capacity exhaustion
 * without eviction or an exception.
 *
 * <p>Every accepted stack consists solely of record frames because {@link ModeStack} rejects any other frame when it
 * enters a stack. The table retains every interned stack, up to {@link #maxStates()} values.
 *
 * <h2>Thread safety</h2>
 * Tables are append-only and thread-safe. Existing lookups are concurrent; assigning a new dense id and publishing the
 * reverse array are serialized by a private lock. Equality and hashing retain table identity because an interner is a
 * mutable session object.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see ModeStack
 */
public final class ModeTable {

    /**
     * Indicates that no stable state was recorded or capacity was exhausted.
     */
    public static final int UNINTERNED = -1;

    /**
     * Default upper bound on retained states.
     */
    public static final int DEFAULT_MAX_STATES = 1_048_576;

    /**
     * Largest capacity accepted by the experimental factory.
     */
    public static final int MAX_STATES_LIMIT = 16_777_216;

    /**
     * Serializes dense id assignment and reverse-array growth.
     */
    @NotNull
    private final Object lock = new Object();

    /**
     * Maps structurally equal stacks to their stable ids.
     */
    @NotNull
    private final ConcurrentHashMap<ModeStack, Integer> ids = new ConcurrentHashMap<>();

    /**
     * Maximum number of states retained by this table.
     */
    private final int maxStates;

    /**
     * Base stack retained as state zero.
     */
    @NotNull
    private final ModeStack base;

    /**
     * Reverse lookup storage, grown under {@link #lock}.
     */
    @NotNull
    private volatile ModeStack[] stacks;

    /**
     * Number of published dense states.
     */
    private volatile int size;

    /**
     * Creates a table and publishes its base as state zero.
     *
     * @param base the validated base stack
     * @param maxStates the validated capacity
     */
    private ModeTable(@NotNull final ModeStack base, final int maxStates) {
        this.base = base;
        this.maxStates = maxStates;
        this.stacks = new ModeStack[Math.min(16, maxStates)];
        this.stacks[0] = base;
        this.size = 1;
        this.ids.put(base, 0);
    }

    /**
     * Creates a table with {@value #DEFAULT_MAX_STATES} as its capacity.
     *
     * @param base the base stack assigned state zero
     * @return a new table containing only {@code base}
     * @throws NullPointerException if {@code base} is {@code null}
     */
    @NotNull
    @CheckReturnValue
    @Contract(value = "_ -> new", pure = true)
    public static ModeTable create(@NotNull final ModeStack base) {
        return create(base, DEFAULT_MAX_STATES);
    }

    /**
     * Creates a table with an explicit retained-state capacity.
     *
     * @param base the base stack assigned state zero
     * @param maxStates the capacity from one through {@value #MAX_STATES_LIMIT}
     * @return a new table containing only {@code base}
     * @throws NullPointerException if {@code base} is {@code null}
     * @throws IllegalArgumentException if {@code maxStates} is outside the supported range
     */
    @ApiStatus.Experimental
    @NotNull
    @CheckReturnValue
    @Contract(value = "_, _ -> new", pure = true)
    public static ModeTable create(@NotNull final ModeStack base,
                                   @Range(from = 1, to = MAX_STATES_LIMIT) final int maxStates) {
        Objects.requireNonNull(base, "base");
        if (maxStates < 1 || maxStates > MAX_STATES_LIMIT) {
            throw new IllegalArgumentException(
                    "maxStates must be in [1, " + MAX_STATES_LIMIT + "]: " + maxStates);
        }
        return new ModeTable(base, maxStates);
    }

    /**
     * Returns the stable id for a stack, assigning the next dense id when needed.
     *
     * <p>A full table still returns ids for known stacks and returns {@link #UNINTERNED} only for a distinct stack. No
     * value is evicted.
     *
     * @param stack the immutable stack to intern
     * @return its non-negative stable id, or {@link #UNINTERNED} when the table is full
     * @throws NullPointerException if {@code stack} is {@code null}
     */
    public int intern(@NotNull final ModeStack stack) {
        Objects.requireNonNull(stack, "stack");
        final Integer existing = this.ids.get(stack);
        if (existing != null) {
            return existing;
        }
        synchronized (this.lock) {
            final Integer lockedExisting = this.ids.get(stack);
            if (lockedExisting != null) {
                return lockedExisting;
            }
            final int id = this.size;
            if (id >= this.maxStates) {
                return UNINTERNED;
            }
            ModeStack[] target = this.stacks;
            if (id == target.length) {
                final int nextLength = Math.min(this.maxStates, Math.max(id + 1, target.length * 2));
                target = Arrays.copyOf(target, nextLength);
                this.stacks = target;
            }
            target[id] = stack;
            this.size = id + 1;
            this.ids.put(stack, id);
            return id;
        }
    }

    /**
     * Returns the stack assigned to a published state.
     *
     * <p>{@link #UNINTERNED} is not a state and is rejected.
     *
     * @param state the state in {@code [0, size())}
     * @return the retained stack assigned to {@code state}
     * @throws IndexOutOfBoundsException if {@code state} is outside the published range
     */
    @NotNull
    @Contract(pure = true)
    public ModeStack stack(final int state) {
        final int currentSize = this.size;
        Objects.checkIndex(state, currentSize);
        return this.stacks[state];
    }

    /**
     * Returns the number of published states including the base.
     *
     * @return a value from one through {@link #maxStates()}
     */
    @Contract(pure = true)
    public @Range(from = 1, to = MAX_STATES_LIMIT) int size() {
        return this.size;
    }

    /**
     * Returns the retained-state capacity.
     *
     * @return a value from one through {@value #MAX_STATES_LIMIT}
     */
    @Contract(pure = true)
    public @Range(from = 1, to = MAX_STATES_LIMIT) int maxStates() {
        return this.maxStates;
    }

    /**
     * Returns the stack assigned state zero.
     *
     * @return the exact base object supplied at creation
     */
    @NotNull
    @Contract(pure = true)
    public ModeStack base() {
        return this.base;
    }

    /**
     * Returns a bounded capacity and occupancy summary.
     *
     * @return a string in the form {@code ModeTable[states=n, max=m]}
     */
    @NotNull
    @Override
    public String toString() {
        return "ModeTable[states=" + this.size + ", max=" + this.maxStates + "]";
    }
}
