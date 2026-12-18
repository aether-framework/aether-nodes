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

import java.util.Objects;

/**
 * Implements constant-time operations for every erased flat-lattice element type.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class FlatLattice implements Lattice<Flat<Object>> {

    /**
     * Shared stateless implementation cast safely by {@link Flat#lattice()}.
     */
    @NotNull
    static final FlatLattice INSTANCE = new FlatLattice();

    /**
     * Prevents additional stateless instances.
     */
    private FlatLattice() {
    }

    /**
     * Creates a bottom element.
     *
     * @return a flat bottom value
     */
    @NotNull
    @Override
    public Flat<Object> bottom() {
        return Flat.bottom();
    }

    /**
     * Joins two flat elements without allocating when an operand can be retained.
     *
     * @param a the first element
     * @param b the second element
     * @return the retained operand or a top value for unequal known values
     * @throws NullPointerException if either argument is {@code null}
     */
    @NotNull
    @Override
    public Flat<Object> join(@NotNull final Flat<Object> a, @NotNull final Flat<Object> b) {
        Objects.requireNonNull(a, "a");
        Objects.requireNonNull(b, "b");
        if (a instanceof Flat.Bottom<?>) {
            return b;
        }
        if (b instanceof Flat.Bottom<?>) {
            return a;
        }
        if (a instanceof Flat.Top<?>) {
            return a;
        }
        if (b instanceof Flat.Top<?>) {
            return b;
        }
        final Flat.Known<?> left = (Flat.Known<?>) a;
        final Flat.Known<?> right = (Flat.Known<?>) b;
        return left.value().equals(right.value()) ? a : Flat.top();
    }

    /**
     * Tests the flat ordering directly.
     *
     * @param a the possible lower element
     * @param b the possible upper element
     * @return whether {@code a} carries no more information than {@code b}
     * @throws NullPointerException if either argument is {@code null}
     */
    @Override
    public boolean leq(@NotNull final Flat<Object> a, @NotNull final Flat<Object> b) {
        Objects.requireNonNull(a, "a");
        Objects.requireNonNull(b, "b");
        if (a instanceof Flat.Bottom<?> || b instanceof Flat.Top<?>) {
            return true;
        }
        if (a instanceof Flat.Known<?> left && b instanceof Flat.Known<?> right) {
            return left.value().equals(right.value());
        }
        return false;
    }

    /**
     * Creates a top element.
     *
     * @return a flat top value
     */
    @NotNull
    @Override
    public Flat<Object> top() {
        return Flat.top();
    }

    /**
     * Meets two flat elements without allocating when an operand can be retained.
     *
     * @param a the first element
     * @param b the second element
     * @return the retained operand or a bottom value for unequal known values
     * @throws NullPointerException if either argument is {@code null}
     */
    @NotNull
    @Override
    public Flat<Object> meet(@NotNull final Flat<Object> a, @NotNull final Flat<Object> b) {
        Objects.requireNonNull(a, "a");
        Objects.requireNonNull(b, "b");
        if (a instanceof Flat.Top<?>) {
            return b;
        }
        if (b instanceof Flat.Top<?>) {
            return a;
        }
        if (a instanceof Flat.Bottom<?>) {
            return a;
        }
        if (b instanceof Flat.Bottom<?>) {
            return b;
        }
        final Flat.Known<?> left = (Flat.Known<?>) a;
        final Flat.Known<?> right = (Flat.Known<?>) b;
        return left.value().equals(right.value()) ? a : Flat.bottom();
    }

    /**
     * Returns a bounded factory-style description.
     *
     * @return {@code Flat.lattice()}
     */
    @NotNull
    @Override
    public String toString() {
        return "Flat.lattice()";
    }
}
