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

import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;

import java.util.Map;
import java.util.Objects;
import java.util.Set;

/**
 * Creates insertion-ordered collection and pointwise semilattices.
 *
 * <p>Every returned collection is unmodifiable. Join order is deterministic relative to operand iteration: existing
 * elements or keys from the first operand come first, followed by new elements or keys from the second. Callers use
 * ordered input collections when order must be reproducible across JVM runs.
 *
 * <h2>Usage</h2>
 * <!-- @formatter:off -->
 * {@snippet lang=java id=analysisLattices :
 * final JoinSemilattice<Set<String>> union = Lattices.union();
 * final Set<String> left = new LinkedHashSet<>(List.of("b", "a"));
 * final Set<String> right = new LinkedHashSet<>(List.of("a", "c"));
 * final Set<String> combined = union.join(left, right);
 * final JoinSemilattice<Map<String, Flat<Integer>>> pointwise = Lattices.pointwise(Flat.lattice());
 * final Map<String, Flat<Integer>> first = new LinkedHashMap<>();
 * first.put("x", Flat.known(1));
 * final Map<String, Flat<Integer>> second = new LinkedHashMap<>();
 * second.put("x", Flat.known(2));
 * second.put("y", Flat.known(3));
 * final Map<String, Flat<Integer>> merged = pointwise.join(first, second);
 * final String answer = String.join("", combined) + "/" + String.join("", merged.keySet());
 * }
 * <!-- @formatter:on -->
 *
 * <h2>Thread safety</h2>
 * <p>Union and power-set implementations are immutable and thread-safe. A pointwise implementation is immutable and
 * thread-safe when its component semilattice and component values are thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class Lattices {

    /**
     * Prevents utility-class instantiation.
     */
    private Lattices() {
    }

    /**
     * Returns the shared semilattice of finite sets ordered by inclusion.
     *
     * <p>The bottom is the empty set. Join always returns a fresh unmodifiable insertion-ordered set, even when one
     * operand is empty, and costs linear time in both operand sizes. Null operands and null elements are rejected.
     *
     * @param <E> the element type
     * @return the shared stateless union semilattice
     */
    @NotNull
    @Contract(pure = true)
    @SuppressWarnings("unchecked")
    public static <E> JoinSemilattice<Set<E>> union() {
        return (JoinSemilattice<Set<E>>) (JoinSemilattice<?>) UnionLattice.INSTANCE;
    }

    /**
     * Creates the lattice of subsets of one finite universe.
     *
     * <p>The universe is copied immediately in its iteration order. Bottom is empty, top is that stable copy, join is
     * union and meet is intersection. Every operand is validated as a subset; an outside element causes
     * {@link IllegalArgumentException}. Results are unmodifiable and preserve first-operand order.
     *
     * @param <E> the universe element type
     * @param universe the finite non-null universe without null elements
     * @return a new immutable power-set lattice
     * @throws NullPointerException if {@code universe} or an element is {@code null}
     */
    @NotNull
    @Contract(value = "_ -> new", pure = true)
    public static <E> Lattice<Set<E>> powerSet(@NotNull final Set<E> universe) {
        return new PowerSetLattice<>(Objects.requireNonNull(universe, "universe"));
    }

    /**
     * Creates a finite-map semilattice with pointwise joins.
     *
     * <p>A missing key denotes {@code values.bottom()}. Operands may also explicitly store a value equal to component
     * bottom; operations treat that entry as missing, and join returns the canonical form that omits it. Join orders
     * keys from the first map before new keys from the second and omits entries whose joined value equals bottom.
     * Operands and results reject null keys and values. A component {@code bottom} or {@code join} result of
     * {@code null} causes a {@link NullPointerException} that names it.
     *
     * @param <K> the map key type
     * @param <V> the component lattice element type
     * @param values the semilattice used independently at every key
     * @return a new immutable pointwise semilattice
     * @throws NullPointerException if {@code values} is {@code null}
     */
    @NotNull
    @Contract(value = "_ -> new", pure = true)
    public static <K, V> JoinSemilattice<Map<K, V>> pointwise(@NotNull final JoinSemilattice<V> values) {
        return new PointwiseLattice<>(Objects.requireNonNull(values, "values"));
    }
}
