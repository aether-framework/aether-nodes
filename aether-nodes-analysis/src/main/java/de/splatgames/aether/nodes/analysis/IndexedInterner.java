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

package de.splatgames.aether.nodes.analysis;

import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Range;
import org.jetbrains.annotations.VisibleForTesting;

import java.util.Arrays;
import java.util.Objects;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Assigns dense stable integer identifiers to canonical immutable values.
 *
 * <h2>Usage</h2>
 * <!-- @formatter:off -->
 * {@snippet lang=java id=analysisInterner :
 * final Interner<Name> names = Interner.create();
 * final Name canonical = names.intern(Name.of("x"));
 * final Name again = names.intern(Name.of("x"));
 * final IndexedInterner<Name> indexed = IndexedInterner.create();
 * final int x = indexed.idOf(Name.of("x"));
 * final int y = indexed.idOf(Name.of("y"));
 * return (canonical == again) + " " + x + " " + y + " " + indexed.valueOf(y);
 * }
 * <!-- @formatter:on -->
 *
 * <h2>Contract</h2>
 * Identifiers start at zero and are assigned in first-interning order. They never change and are never reused. Equal
 * values share an identifier, and {@link #valueOf(int)} returns the first instance interned for that equality class.
 * Values have consistent {@link Object#equals(Object)} and {@link Object#hashCode()} implementations and remain
 * immutable after interning. The table retains every value strongly and offers no removal or iteration operation.
 *
 * <h2>Thread safety</h2>
 * All methods are thread-safe. Reads avoid the insertion lock. Inserts are serialised so identifiers stay dense under
 * concurrency. {@link #find(Object)} may report absence while another thread is still inserting that value; publication
 * occurs when the identifier map receives the entry.
 *
 * @param <T> the immutable value type
 * @author Erik Pförtner
 * @since 0.1.0
 * @see Interner
 */
public final class IndexedInterner<T> {

    /**
     * Largest conservative array size used by the JDK's collection implementations.
     */
    static final int MAX_SIZE = Integer.MAX_VALUE - 8;

    /**
     * Initial backing-array capacity before geometric growth.
     */
    private static final int INITIAL_CAPACITY = 16;

    /**
     * Published identifier by structurally equal value.
     */
    @NotNull
    private final ConcurrentHashMap<T, Integer> ids;

    /**
     * Canonical values indexed by id; replaced atomically when capacity grows.
     */
    @NotNull
    private volatile Object[] values;

    /**
     * Number of assigned ids and publication fence for newly stored slots.
     */
    private volatile int size;

    /**
     * Serialises identifier assignment and array growth.
     */
    @NotNull
    private final Object lock;

    /**
     * Maximum number of assignable identifiers.
     */
    private final int maxSize;

    /**
     * Creates an empty table with a validated capacity limit.
     *
     * @param maxSize the maximum number of assignable identifiers
     */
    private IndexedInterner(final int maxSize) {
        this.ids = new ConcurrentHashMap<>();
        this.values = new Object[Math.min(INITIAL_CAPACITY, maxSize)];
        this.lock = new Object();
        this.maxSize = maxSize;
    }

    /**
     * Creates an empty indexed interner with the largest supported capacity.
     *
     * @param <T> the immutable value type
     * @return a new empty indexed interner
     */
    @NotNull
    @Contract(value = "-> new", pure = true)
    public static <T> IndexedInterner<T> create() {
        return new IndexedInterner<>(MAX_SIZE);
    }

    /**
     * Returns the stable id for a value, interning it when absent.
     *
     * <p>The first value of an equality class becomes canonical. When the configured capacity has been reached, the
     * operation fails without changing the table.
     *
     * @param value the immutable value to find or intern
     * @return the value's dense non-negative identifier
     * @throws NullPointerException if {@code value} is {@code null}
     * @throws IllegalStateException if the table already contains its maximum number of distinct values
     */
    @Range(from = 0, to = Integer.MAX_VALUE)
    public int idOf(@NotNull final T value) {
        Objects.requireNonNull(value, "value");
        final Integer existing = this.ids.get(value);
        if (existing != null) {
            return existing;
        }
        synchronized (this.lock) {
            final Integer rechecked = this.ids.get(value);
            if (rechecked != null) {
                return rechecked;
            }
            final int id = this.size;
            if (id == this.maxSize) {
                throw new IllegalStateException("IndexedInterner is full: " + this.maxSize + " values");
            }
            Object[] storage = this.values;
            if (id == storage.length) {
                final int doubled = storage.length > this.maxSize / 2 ? this.maxSize : storage.length * 2;
                storage = Arrays.copyOf(storage, doubled);
                this.values = storage;
            }
            storage[id] = value;
            this.size = id + 1;
            this.ids.put(value, id);
            return id;
        }
    }

    /**
     * Finds an already assigned identifier without interning the value.
     *
     * @param value the immutable value to search for
     * @return the assigned identifier, or {@code -1} when absent at the map lookup
     * @throws NullPointerException if {@code value} is {@code null}
     */
    @Range(from = -1, to = Integer.MAX_VALUE)
    public int find(@NotNull final T value) {
        Objects.requireNonNull(value, "value");
        final Integer id = this.ids.get(value);
        return id == null ? -1 : id;
    }

    /**
     * Returns the canonical value assigned to an identifier.
     *
     * @param id the non-negative identifier to resolve
     * @return the first value interned for {@code id}
     * @throws IndexOutOfBoundsException if {@code id} has not been assigned
     */
    @NotNull
    @SuppressWarnings("unchecked")
    public T valueOf(final int id) {
        final int observedSize = this.size;
        if (id < 0 || id >= observedSize) {
            if (observedSize == 0) {
                throw new IndexOutOfBoundsException("id " + id + " is not assigned; the interner is empty");
            }
            throw new IndexOutOfBoundsException("id " + id + " is not in 0.." + (observedSize - 1));
        }
        final Object[] storage = this.values;
        return (T) storage[id];
    }

    /**
     * Returns a momentary snapshot of the assigned identifier count.
     *
     * @return the number of dense identifiers assigned so far
     */
    @Range(from = 0, to = Integer.MAX_VALUE)
    public int size() {
        return this.size;
    }

    /**
     * Returns a bounded table summary without exposing hash iteration order.
     *
     * @return {@code IndexedInterner[size=n]} using a momentary size snapshot
     */
    @NotNull
    @Override
    public String toString() {
        return "IndexedInterner[size=" + size() + "]";
    }

    /**
     * Creates an empty table with a small capacity limit for boundary tests.
     *
     * @param <T> the immutable value type
     * @param maxSize the maximum entry count from one through {@link #MAX_SIZE}
     * @return a new empty bounded table
     * @throws IllegalArgumentException if {@code maxSize} is outside the supported range
     */
    @NotNull
    @VisibleForTesting
    @Contract(value = "_ -> new", pure = true)
    static <T> IndexedInterner<T> withMaxSize(
            @Range(from = 1, to = MAX_SIZE) final int maxSize) {
        if (maxSize < 1 || maxSize > MAX_SIZE) {
            throw new IllegalArgumentException("maxSize must be in 1.." + MAX_SIZE + ": " + maxSize);
        }
        return new IndexedInterner<>(maxSize);
    }
}
