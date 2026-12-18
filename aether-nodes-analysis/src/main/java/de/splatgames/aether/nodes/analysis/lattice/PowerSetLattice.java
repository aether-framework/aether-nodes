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

package de.splatgames.aether.nodes.analysis.lattice;

import org.jetbrains.annotations.NotNull;

import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.Objects;
import java.util.Set;

/**
 * Implements subset order, union and intersection for one copied finite universe.
 *
 * @param <E> the universe element type
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class PowerSetLattice<E> implements Lattice<Set<E>> {

    /**
     * Stable insertion-ordered universe and greatest element.
     */
    @NotNull
    private final Set<E> universe;

    /**
     * Copies and validates the complete universe.
     *
     * @param universe the caller-owned universe set
     * @throws NullPointerException if the set or an element is {@code null}
     */
    PowerSetLattice(@NotNull final Set<E> universe) {
        Objects.requireNonNull(universe, "universe");
        final LinkedHashSet<E> copy = new LinkedHashSet<>();
        for (final E element : universe) {
            copy.add(Objects.requireNonNull(element, "element"));
        }
        this.universe = Collections.unmodifiableSequencedSet(copy);
    }

    /**
     * Returns the empty subset.
     *
     * @return the immutable union identity
     */
    @NotNull
    @Override
    public Set<E> bottom() {
        return Set.of();
    }

    /**
     * Returns an insertion-ordered union after validating universe membership.
     *
     * @param a the first subset
     * @param b the second subset
     * @return a fresh unmodifiable union
     * @throws NullPointerException if an operand or element is {@code null}
     * @throws IllegalArgumentException if an element is outside the universe
     */
    @NotNull
    @Override
    public Set<E> join(@NotNull final Set<E> a, @NotNull final Set<E> b) {
        this.validate(a, "a");
        this.validate(b, "b");
        final LinkedHashSet<E> result = new LinkedHashSet<>();
        result.addAll(a);
        result.addAll(b);
        return Collections.unmodifiableSequencedSet(result);
    }

    /**
     * Tests subset order after validating universe membership.
     *
     * @param a the possible subset
     * @param b the possible superset
     * @return whether every element of {@code a} belongs to {@code b}
     * @throws NullPointerException if an operand or element is {@code null}
     * @throws IllegalArgumentException if an element is outside the universe
     */
    @Override
    public boolean leq(@NotNull final Set<E> a, @NotNull final Set<E> b) {
        this.validate(a, "a");
        this.validate(b, "b");
        return b.containsAll(a);
    }

    /**
     * Returns the copied universe.
     *
     * @return the same unmodifiable top instance on every call
     */
    @NotNull
    @Override
    public Set<E> top() {
        return this.universe;
    }

    /**
     * Returns the first operand's elements that also occur in the second operand.
     *
     * @param a the first subset, whose iteration order is retained
     * @param b the second subset
     * @return a fresh unmodifiable intersection
     * @throws NullPointerException if an operand or element is {@code null}
     * @throws IllegalArgumentException if an element is outside the universe
     */
    @NotNull
    @Override
    public Set<E> meet(@NotNull final Set<E> a, @NotNull final Set<E> b) {
        this.validate(a, "a");
        this.validate(b, "b");
        final LinkedHashSet<E> result = new LinkedHashSet<>();
        for (final E element : a) {
            if (b.contains(element)) {
                result.add(element);
            }
        }
        return Collections.unmodifiableSequencedSet(result);
    }

    /**
     * Returns a bounded description containing only universe cardinality.
     *
     * @return a factory-style string with the number of elements
     */
    @NotNull
    @Override
    public String toString() {
        return "Lattices.powerSet(" + this.universe.size() + " elements)";
    }

    /**
     * Validates a subset and every element against the copied universe.
     *
     * @param set the operand to validate
     * @param name its public parameter name
     * @throws NullPointerException if the set or an element is {@code null}
     * @throws IllegalArgumentException if an element is outside the universe
     */
    private void validate(@NotNull final Set<E> set, @NotNull final String name) {
        Objects.requireNonNull(set, name);
        for (final E element : set) {
            Objects.requireNonNull(element, "element");
            if (!this.universe.contains(element)) {
                throw new IllegalArgumentException("element " + element + " is not in the universe");
            }
        }
    }
}
