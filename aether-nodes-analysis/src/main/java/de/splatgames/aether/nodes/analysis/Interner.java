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

import java.util.Objects;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Predicate;

/**
 * Canonicalises equal immutable values with strong references.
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
 * Values used as keys have consistent {@link Object#equals(Object)} and {@link Object#hashCode()} implementations and
 * remain immutable while interned. Mutating a key can make it unreachable. The table retains canonical values strongly
 * until {@link #retainIf(Predicate)} removes them, {@link #clear()} is called or the interner becomes unreachable.
 * Removing a value ends its canonicalisation epoch; a later equal value may become a different canonical instance.
 *
 * <h2>Thread safety and performance</h2>
 * All methods are thread-safe. Reads are lock-free and concurrent equal inserts converge on one canonical instance.
 * {@link #retainIf(Predicate)} is linear in the caller-held table and weakly consistent with concurrent inserts: a
 * value inserted during the sweep may or may not be visited. No operation exposes hash iteration order.
 *
 * @param <T> the immutable value type
 * @author Erik Pförtner
 * @since 0.1.0
 * @see IndexedInterner
 */
public final class Interner<T> {

    /**
     * Canonical value by structural key.
     */
    @NotNull
    private final ConcurrentHashMap<T, T> values;

    /**
     * Creates an empty canonical table.
     */
    private Interner() {
        this.values = new ConcurrentHashMap<>();
    }

    /**
     * Creates an empty strong-reference interner.
     *
     * @param <T> the immutable value type
     * @return a new empty interner
     */
    @NotNull
    @Contract(value = "-> new", pure = true)
    public static <T> Interner<T> create() {
        return new Interner<>();
    }

    /**
     * Returns the canonical representative equal to the supplied value.
     *
     * <p>The first value inserted for an equality class becomes canonical until it is removed. Concurrent callers that
     * intern equal values receive the same instance.
     *
     * @param value the immutable value to canonicalise
     * @return the existing canonical instance, or {@code value} when it becomes canonical
     * @throws NullPointerException if {@code value} is {@code null}
     */
    @NotNull
    public T intern(@NotNull final T value) {
        Objects.requireNonNull(value, "value");
        final T existing = this.values.get(value);
        if (existing != null) {
            return existing;
        }
        final T raced = this.values.putIfAbsent(value, value);
        return raced == null ? value : raced;
    }

    /**
     * Returns a momentary snapshot of the number of equality classes.
     *
     * @return the current entry count, saturating at {@link Integer#MAX_VALUE}
     */
    @Range(from = 0, to = Integer.MAX_VALUE)
    public int size() {
        return this.values.size();
    }

    /**
     * Retains only canonical values accepted by a predicate.
     *
     * <p>The predicate may be evaluated while concurrent inserts proceed. If it throws, the exception reaches the
     * caller and entries removed before the failure remain removed.
     *
     * @param keep the predicate returning {@code true} for values to retain
     * @throws NullPointerException if {@code keep} is {@code null}
     */
    public void retainIf(@NotNull final Predicate<? super T> keep) {
        Objects.requireNonNull(keep, "keep");
        this.values.keySet().removeIf((final T value) -> !keep.test(value));
    }

    /**
     * Removes every canonical value present in the table.
     */
    public void clear() {
        this.values.clear();
    }

    /**
     * Returns a bounded table summary without exposing hash iteration order.
     *
     * @return {@code Interner[size=n]} using a momentary size snapshot
     */
    @NotNull
    @Override
    public String toString() {
        return "Interner[size=" + size() + "]";
    }
}
