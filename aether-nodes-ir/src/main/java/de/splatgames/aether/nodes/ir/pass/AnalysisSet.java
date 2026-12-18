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

package de.splatgames.aether.nodes.ir.pass;

import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.Objects;

/**
 * Names a unit property on which analysis results can depend.
 *
 * <p>Values compare by name, allowing independently declared analyses and passes to agree without sharing an object.
 * Names are not interned, so caller-defined names cannot accumulate in a process-wide registry. Instances are
 * immutable and thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see PreservedAnalyses#ofSets(AnalysisSet...)
 */
public final class AnalysisSet {

    /**
     * Identifies results determined by blocks, block index space and control-flow edges.
     *
     * <p>Block orders, dominators, post-dominators and natural loops belong to this set. A pass that only rewrites
     * instructions inside blocks, without adding, removing or re-targeting a block, preserves it.
     */
    @NotNull
    public static final AnalysisSet CFG_SHAPE = new AnalysisSet("cfg-shape");

    /**
     * Stores the structurally compared name.
     */
    @NotNull
    private final String name;

    /**
     * Creates one validated value without interning it.
     *
     * @param name the non-blank name
     */
    private AnalysisSet(@NotNull final String name) {
        this.name = name;
    }

    /**
     * Creates a set name that compares structurally with equal names.
     *
     * @param name the non-blank name
     * @return a new set value
     * @throws NullPointerException if {@code name} is {@code null}
     * @throws IllegalArgumentException if {@code name} is blank
     */
    @NotNull
    @Contract("_ -> new")
    public static AnalysisSet named(@NotNull final String name) {
        Objects.requireNonNull(name, "name");
        if (name.isBlank()) {
            throw new IllegalArgumentException("analysis set name must not be blank");
        }
        return new AnalysisSet(name);
    }

    /**
     * Returns the exact name supplied at construction.
     *
     * @return the non-blank structural name
     */
    @NotNull
    @Contract(pure = true)
    public String name() {
        return this.name;
    }

    /**
     * Compares values by their exact names.
     *
     * @param object the candidate value
     * @return {@code true} when the candidate is an analysis set with the same name
     */
    @Override
    public boolean equals(@Nullable final Object object) {
        return this == object || (object instanceof AnalysisSet other && this.name.equals(other.name));
    }

    /**
     * Hashes the exact name used by equality.
     *
     * @return the name hash
     */
    @Override
    public int hashCode() {
        return this.name.hashCode();
    }

    /**
     * Returns the bare name for readable composite claims.
     *
     * @return the exact set name
     */
    @NotNull
    @Override
    public String toString() {
        return this.name;
    }
}
