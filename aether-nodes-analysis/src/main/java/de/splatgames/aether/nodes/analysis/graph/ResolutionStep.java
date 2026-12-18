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

package de.splatgames.aether.nodes.analysis.graph;

import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.Objects;

/**
 * Records one labelled edge followed by scope-graph resolution.
 *
 * <p>Paths list steps from the lookup's start scope to the declaring scope. Equality compares scope identifiers by
 * value and labels by enum identity. Hashing uses the label ordinal rather than the identity-based
 * {@link Enum#hashCode()} and is therefore deterministic across JVM runs.
 *
 * <h2>Thread safety</h2>
 * Resolution steps are immutable and thread-safe.
 *
 * @param <L> the edge-label enum
 * @param from the source scope
 * @param label the followed edge label
 * @param to the target scope
 * @author Erik Pförtner
 * @since 0.1.0
 * @see Candidate#path()
 */
public record ResolutionStep<L extends Enum<L>>(@NotNull ScopeId from, @NotNull L label, @NotNull ScopeId to) {

    /**
     * Rejects null components.
     *
     * @throws NullPointerException if a component is {@code null}
     */
    @SuppressWarnings("RequireJavadocComplete")
    public ResolutionStep {
        Objects.requireNonNull(from, "from");
        Objects.requireNonNull(label, "label");
        Objects.requireNonNull(to, "to");
    }

    /**
     * Compares scope identifiers structurally and the label by enum identity.
     *
     * @param other the candidate value, which may be {@code null}
     * @return {@code true} when every step component matches
     */
    @Override
    @Contract(value = "null -> false", pure = true)
    public boolean equals(@Nullable final Object other) {
        if (this == other) {
            return true;
        }
        return other instanceof ResolutionStep<?> step
                && this.from.equals(step.from)
                && this.label == step.label
                && this.to.equals(step.to);
    }

    /**
     * Returns a deterministic mixed hash of the scope indices and label ordinal.
     *
     * @return the deterministic component hash
     */
    @Override
    @Contract(pure = true)
    public int hashCode() {
        int value = (this.from.index() * 0x9E3779B1 + this.label.ordinal()) * 0x85EBCA6B + this.to.index();
        value ^= value >>> 16;
        value *= 0x7FEB352D;
        value ^= value >>> 15;
        return value;
    }
}
