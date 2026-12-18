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
 * Implements finite-set union with insertion-ordered immutable results.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class UnionLattice implements JoinSemilattice<Set<Object>> {

    /**
     * Shared stateless implementation cast safely by {@link Lattices#union()}.
     */
    @NotNull
    static final UnionLattice INSTANCE = new UnionLattice();

    /**
     * Prevents additional stateless instances.
     */
    private UnionLattice() {
    }

    /**
     * Returns the immutable empty set.
     *
     * @return the set-union identity
     */
    @NotNull
    @Override
    public Set<Object> bottom() {
        return Set.of();
    }

    /**
     * Copies both operands into a fresh insertion-ordered union.
     *
     * @param a the first set
     * @param b the second set
     * @return a fresh unmodifiable union
     * @throws NullPointerException if an operand or element is {@code null}
     */
    @NotNull
    @Override
    public Set<Object> join(@NotNull final Set<Object> a, @NotNull final Set<Object> b) {
        Objects.requireNonNull(a, "a");
        Objects.requireNonNull(b, "b");
        final LinkedHashSet<Object> result = new LinkedHashSet<>();
        this.copyElements(a, result);
        this.copyElements(b, result);
        return Collections.unmodifiableSequencedSet(result);
    }

    /**
     * Tests set inclusion after validating both operands.
     *
     * @param a the possible subset
     * @param b the possible superset
     * @return whether {@code b} contains every element of {@code a}
     * @throws NullPointerException if an operand or element is {@code null}
     */
    @Override
    public boolean leq(@NotNull final Set<Object> a, @NotNull final Set<Object> b) {
        this.validate(a, "a");
        this.validate(b, "b");
        return b.containsAll(a);
    }

    /**
     * Returns a bounded factory-style description.
     *
     * @return {@code Lattices.union()}
     */
    @NotNull
    @Override
    public String toString() {
        return "Lattices.union()";
    }

    /**
     * Adds non-null source elements in iteration order.
     *
     * @param source the source set
     * @param target the ordered destination
     */
    private void copyElements(@NotNull final Set<Object> source, @NotNull final LinkedHashSet<Object> target) {
        for (final Object element : source) {
            target.add(Objects.requireNonNull(element, "element"));
        }
    }

    /**
     * Validates an operand and every element without relying on {@code contains(null)} behaviour.
     *
     * @param set the operand
     * @param name its public parameter name
     * @throws NullPointerException if {@code set}, {@code name} or an element is {@code null}
     */
    private void validate(@NotNull final Set<Object> set, @NotNull final String name) {
        Objects.requireNonNull(set, name);
        for (final Object element : set) {
            Objects.requireNonNull(element, "element");
        }
    }
}
