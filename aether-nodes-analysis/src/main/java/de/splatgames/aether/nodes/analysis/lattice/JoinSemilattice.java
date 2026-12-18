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
 * Defines an upward join, a least element and their induced partial order.
 *
 * <h2>Laws</h2>
 * <p>Implementations obey the following laws up to {@link Object#equals(Object)} for every non-null value accepted by
 * their operations:
 * <ul>
 *     <li>{@code join(a, b) == join(b, a)} by equality (commutativity),</li>
 *     <li>{@code join(join(a, b), c) == join(a, join(b, c))} (associativity),</li>
 *     <li>{@code join(a, a) == a} (idempotence),</li>
 *     <li>{@code join(bottom(), a) == a} (bottom identity), and</li>
 *     <li>{@code leq(a, b) == join(a, b).equals(b)}.</li>
 * </ul>
 * Join moves upward: {@link #bottom()} represents no information or an unreached state.
 *
 * <h2>Thread safety</h2>
 * <p>Implementations state their own policy. Stateless implementations are suitable for concurrent use when their
 * element values are suitable for concurrent comparison.
 *
 * @param <T> the ordered element type
 * @author Erik Pförtner
 * @since 0.1.0
 * @see Lattice
 */
public interface JoinSemilattice<T> {

    /**
     * Returns the least element.
     *
     * @return the non-null identity of {@link #join(Object, Object)}
     */
    @NotNull
    T bottom();

    /**
     * Returns the least upper bound of two elements.
     *
     * @param a the first non-null element
     * @param b the second non-null element
     * @return their non-null upward join
     * @throws NullPointerException if either argument is {@code null}
     * @throws IllegalArgumentException if either argument is outside the implementation's domain
     */
    @NotNull
    T join(@NotNull final T a, @NotNull final T b);

    /**
     * Tests whether one element is below or equal to another.
     *
     * @param a the possible lower element
     * @param b the possible upper element
     * @return {@code true} exactly when {@code join(a, b).equals(b)}
     * @throws NullPointerException if either argument is {@code null}
     * @throws IllegalArgumentException if either argument is outside the implementation's domain
     */
    boolean leq(@NotNull final T a, @NotNull final T b);
}
