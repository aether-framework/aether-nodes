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

package de.splatgames.aether.nodes.pipeline.query;

import de.splatgames.aether.nodes.diagnostic.Diagnostic;
import de.splatgames.aether.nodes.source.Span;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;

import java.io.Serial;
import java.util.List;
import java.util.Objects;

/**
 * Reports a query dependency cycle or a cycle-recovery iteration limit.
 *
 * <p>The batch evaluator creates ordinary cycle failures, for which {@link #iterationLimitExceeded()} is false and
 * conversion produces {@code AN0510}. The limit form is reserved for fixpoint recovery and converts to {@code AN0511}.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see QueryCycle
 */
public final class QueryCycleException extends QueryException {

    /**
     * Serialization identity for the frozen exception representation.
     */
    @Serial
    private static final long serialVersionUID = 1L;

    /**
     * Immutable cycle report.
     */
    @NotNull
    @SuppressWarnings("serial")
    private final QueryCycle cycle;

    /**
     * Whether conversion selects the fixpoint-limit diagnostic.
     */
    private final boolean iterationLimitExceeded;

    /**
     * Iteration count bound to the fixpoint-limit diagnostic.
     */
    private final int iterations;

    /**
     * Creates one stackless cycle exception.
     *
     * @param cycle the immutable cycle report
     * @param frames the active frame snapshot
     * @param iterationLimitExceeded whether fixpoint recovery exhausted its limit
     * @param iterations the exhausted iteration limit, or zero for an ordinary cycle
     */
    private QueryCycleException(@NotNull final QueryCycle cycle, @NotNull final List<QueryFrame> frames,
                                final boolean iterationLimitExceeded, final int iterations) {
        super(iterationLimitExceeded
                ? "fixpoint iteration did not converge after " + iterations + " iterations\n" + cycle.render()
                : cycle.render(), null, frames);
        this.cycle = cycle;
        this.iterationLimitExceeded = iterationLimitExceeded;
        this.iterations = iterations;
    }

    /**
     * Creates an ordinary detected-cycle failure.
     *
     * <p>Incremental query engines use this factory to report the shared failure types; providers and hosts never call
     * it.
     *
     * @param cycle the immutable detected cycle
     * @param frames the active frame snapshot
     * @return a stackless cycle exception
     * @throws NullPointerException if an argument is {@code null}
     */
    @NotNull
    @ApiStatus.Internal
    public static QueryCycleException ofCycle(@NotNull final QueryCycle cycle,
                                              @NotNull final List<QueryFrame> frames) {
        return new QueryCycleException(
                Objects.requireNonNull(cycle, "cycle"), Objects.requireNonNull(frames, "frames"), false, 0);
    }

    /**
     * Creates a fixpoint-limit failure for conversion tests and fixpoint execution.
     *
     * <p>Incremental query engines use this factory to report the shared failure types; providers and hosts never call
     * it.
     *
     * @param cycle the immutable non-converging cycle
     * @param frames the active frame snapshot
     * @param iterations the positive exhausted limit
     * @return a stackless limit exception
     * @throws NullPointerException if an argument is {@code null}
     * @throws IllegalArgumentException if {@code iterations} is not positive
     */
    @NotNull
    @ApiStatus.Internal
    public static QueryCycleException ofIterationLimit(@NotNull final QueryCycle cycle,
                                                @NotNull final List<QueryFrame> frames,
                                                final int iterations) {
        if (iterations < 1) {
            throw new IllegalArgumentException("iterations must be positive: " + iterations);
        }
        return new QueryCycleException(
                Objects.requireNonNull(cycle, "cycle"), Objects.requireNonNull(frames, "frames"), true, iterations);
    }

    /**
     * Returns the immutable detected cycle.
     *
     * @return the cycle report
     */
    @NotNull
    @Contract(pure = true)
    public QueryCycle cycle() {
        return this.cycle;
    }

    /**
     * Reports whether fixpoint iteration, rather than immediate cycle failure, reached its limit.
     *
     * @return {@code true} when a fixpoint loop exceeded its maximum iteration count
     */
    @Contract(pure = true)
    public boolean iterationLimitExceeded() {
        return this.iterationLimitExceeded;
    }

    /**
     * Converts the failure to {@code AN0510} or {@code AN0511} at the requesting source location.
     *
     * @param primary the primary source span that initiated the query
     * @return a new immutable diagnostic
     * @throws NullPointerException if {@code primary} is {@code null}
     */
    @NotNull
    public Diagnostic toDiagnostic(@NotNull final Span primary) {
        Objects.requireNonNull(primary, "primary");
        return this.iterationLimitExceeded
                ? QueryDiagnostics.fixpointLimit(this.cycle, this.iterations, primary)
                : this.cycle.toDiagnostic(primary);
    }
}
