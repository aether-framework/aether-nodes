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

import de.splatgames.aether.nodes.analysis.Symbol;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Unmodifiable;

import java.util.List;
import java.util.Objects;

/**
 * Pairs a selected declaration with the first resolution path that reached it.
 *
 * <p>An empty path means the declaration belongs to the lookup's start scope. The path is copied at construction and
 * is unmodifiable. Structural equality and hashing include the symbol and path; their determinism also depends on the
 * symbol's implementations.
 *
 * <p>The string representation renders at most sixteen path steps. Rendering invokes {@link String#valueOf(Object)} on
 * the user symbol, and an exception from the symbol's {@code toString()} method propagates unchanged.
 *
 * <h2>Thread safety</h2>
 * Candidates are immutable and thread-safe when their symbols are thread-safe.
 *
 * @param <S> the declaration symbol type
 * @param <L> the edge-label enum
 * @param symbol the selected declaration
 * @param path the start-to-declaration path, empty for a local declaration
 * @author Erik Pförtner
 * @since 0.1.0
 * @see ScopeGraph#candidates(ScopeId, de.splatgames.aether.nodes.analysis.Name,
 *         de.splatgames.aether.nodes.analysis.Namespace, int, ResolutionPolicy)
 */
public record Candidate<S extends Symbol, L extends Enum<L>>(@NotNull S symbol,
        @NotNull @Unmodifiable List<ResolutionStep<L>> path) {

    /**
     * Maximum path steps included in the bounded string representation.
     */
    private static final int MAX_RENDERED_STEPS = 16;

    /**
     * Rejects null components and snapshots the path.
     *
     * @throws NullPointerException if {@code symbol}, {@code path}, or a path element is {@code null}
     */
    @SuppressWarnings("RequireJavadocComplete")
    public Candidate {
        Objects.requireNonNull(symbol, "symbol");
        path = List.copyOf(Objects.requireNonNull(path, "path"));
    }

    /**
     * Returns a bounded declaration and path description.
     *
     * @return the symbol text and at most sixteen compact path steps
     */
    @NotNull
    @Override
    public String toString() {
        final StringBuilder result = new StringBuilder("Candidate[symbol=");
        result.append(String.valueOf(this.symbol)).append(", path=[");
        final int shown = Math.min(this.path.size(), MAX_RENDERED_STEPS);
        for (int index = 0; index < shown; index++) {
            if (index != 0) {
                result.append(", ");
            }
            final ResolutionStep<L> step = this.path.get(index);
            result.append(step.from().index())
                    .append(" -")
                    .append(step.label().name())
                    .append("-> ")
                    .append(step.to().index());
        }
        if (this.path.size() > shown) {
            if (shown != 0) {
                result.append(", ");
            }
            result.append("... ").append(this.path.size() - shown).append(" more");
        }
        return result.append("]]").toString();
    }
}
