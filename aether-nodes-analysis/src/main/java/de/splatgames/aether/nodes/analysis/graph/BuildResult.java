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
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Range;
import org.jetbrains.annotations.Unmodifiable;

import java.util.List;
import java.util.Objects;

/**
 * Reports a frozen scope graph and the outcome of deferred-edge construction.
 *
 * <p>Every registered deferred edge has either a recorded target or appears in {@link #unresolved()}. An unstable
 * edge remains in the graph at the target chosen during the fixpoint and also appears in {@link #unstable()}.
 * Iteration-limit exhaustion is data rather than an exception so a language can attach its own source spans through
 * {@link ScopeGraphDiagnostics}.
 *
 * <h2>Thread safety</h2>
 * Build results are immutable and thread-safe when the graph and its user symbols are thread-safe. Equality is identity
 * equality.
 *
 * @param <S> the declaration symbol type
 * @param <L> the edge-label enum
 * @author Erik Pförtner
 * @since 0.1.0
 * @see ScopeGraph.Builder#build()
 */
public final class BuildResult<S extends Symbol, L extends Enum<L>> {

    /**
     * Frozen graph, including every resolved deferred edge.
     */
    @NotNull
    private final ScopeGraph<S, L> graph;

    /**
     * Recorded target by deferred-edge id, with {@code null} for unresolved edges.
     */
    @NotNull
    private final ScopeId[] targets;

    /**
     * Unresolved deferred ids in registration order.
     */
    @NotNull
    private final List<DeferredEdgeId> unresolved;

    /**
     * Resolved but order-dependent ids in registration order.
     */
    @NotNull
    private final List<DeferredEdgeId> unstable;

    /**
     * Number of fixpoint passes that evaluated pending targets.
     */
    private final int iterations;

    /**
     * Whether the configured pass limit stopped remaining pending edges.
     */
    private final boolean limitReached;

    /**
     * Captures a completed build without exposing a public construction path.
     *
     * @param graph the frozen graph
     * @param targets recorded targets by id
     * @param unresolved unresolved ids
     * @param unstable unstable ids
     * @param iterations completed fixpoint passes
     * @param limitReached whether the pass limit stopped the fixpoint
     */
    BuildResult(@NotNull final ScopeGraph<S, L> graph,
            @NotNull final ScopeId[] targets,
            @NotNull final List<DeferredEdgeId> unresolved,
            @NotNull final List<DeferredEdgeId> unstable,
            final int iterations,
            final boolean limitReached) {
        this.graph = graph;
        this.targets = targets.clone();
        this.unresolved = List.copyOf(unresolved);
        this.unstable = List.copyOf(unstable);
        this.iterations = iterations;
        this.limitReached = limitReached;
    }

    /**
     * Returns the frozen graph.
     *
     * @return the immutable graph including recorded deferred edges
     */
    @NotNull
    @Contract(pure = true)
    public ScopeGraph<S, L> graph() {
        return this.graph;
    }

    /**
     * Returns the number of deferred edges registered by the builder.
     *
     * @return the deferred-edge count
     */
    @Contract(pure = true)
    public @Range(from = 0, to = Integer.MAX_VALUE) int deferredEdgeCount() {
        return this.targets.length;
    }

    /**
     * Returns a deferred edge's recorded target.
     *
     * @param edge the deferred-edge identifier
     * @return the recorded target, or {@code null} when the edge is unresolved
     * @throws NullPointerException if {@code edge} is {@code null}
     * @throws IllegalArgumentException if the identifier is outside this result's range
     */
    @Nullable
    @Contract(pure = true)
    public ScopeId target(@NotNull final DeferredEdgeId edge) {
        Objects.requireNonNull(edge, "edge");
        final int index = edge.index();
        if (index >= this.targets.length) {
            throw new IllegalArgumentException(
                    "unknown deferred edge " + index + "; the builder created " + this.targets.length);
        }
        return this.targets[index];
    }

    /**
     * Returns deferred edges that never resolved during the bounded fixpoint.
     *
     * @return an unmodifiable registration-order id list
     */
    @NotNull
    @Unmodifiable
    @Contract(pure = true)
    public List<DeferredEdgeId> unresolved() {
        return this.unresolved;
    }

    /**
     * Returns resolved edges whose target changed against the final graph.
     *
     * @return an unmodifiable registration-order id list
     */
    @NotNull
    @Unmodifiable
    @Contract(pure = true)
    public List<DeferredEdgeId> unstable() {
        return this.unstable;
    }

    /**
     * Returns the number of passes that evaluated pending deferred targets.
     *
     * @return zero when no deferred edge existed, otherwise the completed pass count
     */
    @Contract(pure = true)
    public @Range(from = 0, to = ScopeGraph.MAX_FIXPOINT_ITERATIONS) int iterations() {
        return this.iterations;
    }

    /**
     * Reports whether pending edges remained when the configured pass count was exhausted.
     *
     * @return {@code true} only when the fixpoint stopped at its iteration limit
     */
    @Contract(pure = true)
    public boolean iterationLimitReached() {
        return this.limitReached;
    }

    /**
     * Returns a bounded build summary without rendering symbols or edges.
     *
     * @return counts, fixpoint passes and the limit flag
     */
    @NotNull
    @Override
    public String toString() {
        return "BuildResult[scopes=" + this.graph.scopeCount()
                + ", deferred=" + this.targets.length
                + ", unresolved=" + this.unresolved.size()
                + ", unstable=" + this.unstable.size()
                + ", iterations=" + this.iterations
                + ", limitReached=" + this.limitReached + ']';
    }
}
