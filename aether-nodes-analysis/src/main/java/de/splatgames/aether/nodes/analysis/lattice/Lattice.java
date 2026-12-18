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

/**
 * Extends an upward join semilattice with a greatest element and a downward meet.
 *
 * <h2>Laws</h2>
 * <p>In addition to the {@link JoinSemilattice} laws, meet is commutative, associative and idempotent up to equality;
 * {@link #top()} is its identity; and absorption holds in both directions. In particular,
 * {@code join(a, meet(a, b)).equals(a)} and {@code meet(a, join(a, b)).equals(a)}.
 *
 * <h2>Thread safety</h2>
 * <p>Implementations state their own policy. Framework lattices are immutable and thread-safe when their component
 * values and component lattices are thread-safe.
 *
 * @param <T> the ordered element type
 * @author Erik Pförtner
 * @since 0.1.0
 * @see JoinSemilattice
 */
public interface Lattice<T> extends JoinSemilattice<T> {

    /**
     * Returns the greatest element.
     *
     * @return the non-null identity of {@link #meet(Object, Object)}
     */
    @NotNull
    T top();

    /**
     * Returns the greatest lower bound of two elements.
     *
     * @param a the first non-null element
     * @param b the second non-null element
     * @return their non-null downward meet
     * @throws NullPointerException if either argument is {@code null}
     */
    @NotNull
    T meet(@NotNull final T a, @NotNull final T b);
}
