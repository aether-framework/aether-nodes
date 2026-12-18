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

package de.splatgames.aether.nodes.ir.cfg;

import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Range;

import java.util.Objects;

/**
 * Identifies one instruction in a {@link Cfg} by a stable dense index.
 *
 * <p>Identifiers are immutable, thread-safe values. A CFG never reuses an index, including after an instruction is
 * removed. Natural ordering follows the numeric index. The hash code is exactly the index, so identifiers drawn from
 * one dense range never collide. The textual form is {@code inst} followed by the index.
 *
 * @param index the non-negative dense instruction index
 * @author Erik Pförtner
 * @since 0.1.0
 * @see BlockId
 * @see ValueId
 */
public record InstId(@Range(from = 0, to = Integer.MAX_VALUE) int index) implements Comparable<InstId> {

    /**
     * Validates the non-negative index.
     *
     * @throws IllegalArgumentException if {@code index} is negative
     */
    @SuppressWarnings("RequireJavadocComplete")
    public InstId {
        if (index < 0) {
            throw new IllegalArgumentException("instruction index must not be negative: " + index);
        }
    }

    /**
     * Compares instruction identifiers by their numeric index.
     *
     * @param other the identifier to compare with
     * @return a negative value, zero or a positive value according to the index order
     * @throws NullPointerException if {@code other} is {@code null}
     */
    @Override
    @Contract(pure = true)
    public int compareTo(@NotNull final InstId other) {
        Objects.requireNonNull(other, "other");
        return Integer.compare(this.index, other.index);
    }

    /**
     * Reports whether another object is the same instruction identifier.
     *
     * @param other the object to compare with
     * @return {@code true} when {@code other} has the same record type and index
     */
    @Override
    @Contract(pure = true)
    public boolean equals(@Nullable final Object other) {
        return this == other || (other instanceof InstId that && this.index == that.index);
    }

    /**
     * Returns the dense index as the hash code.
     *
     * @return {@link #index()}
     */
    @Override
    @Contract(pure = true)
    public int hashCode() {
        return this.index;
    }

    /**
     * Returns the instruction name used by CFG diagnostics.
     *
     * @return {@code inst} followed by the index
     */
    @NotNull
    @Override
    @Contract(pure = true)
    public String toString() {
        return "inst" + this.index;
    }
}
