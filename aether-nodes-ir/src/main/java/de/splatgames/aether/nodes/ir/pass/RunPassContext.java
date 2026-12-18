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

import de.splatgames.aether.nodes.control.Cancellation;
import de.splatgames.aether.nodes.diagnostic.report.Diagnostics;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.Objects;
import java.util.concurrent.Executor;

/**
 * Owns the short-lived services exposed during one pass body.
 *
 * <p>Optional outer cache state exists only for an inner pipeline invoked by a fan-out pass. Erased lookup is safe
 * because both caches compare analysis keys by identity.
 *
 * @param <U> unit type
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class RunPassContext<U> implements PassContext<U> {

    /**
     * Exact cache supplied to the active pipeline run.
     */
    @NotNull
    private final AnalysisCache<U> analyses;

    /**
     * Collector assigned to this pass invocation.
     */
    @NotNull
    private final Diagnostics diagnostics;

    /**
     * Cooperative token for the active run.
     */
    @NotNull
    private final Cancellation cancellation;

    /**
     * Optional executor configured on the active pipeline.
     */
    @Nullable
    private final Executor executor;

    /**
     * Optional cache of the enclosing fan-out unit.
     */
    @Nullable
    private final AnalysisCache<?> outerAnalyses;

    /**
     * Optional enclosing unit paired with {@link #outerAnalyses}.
     */
    @Nullable
    private final Object outerUnit;

    /**
     * Captured pass name used in retained-context failures.
     */
    @NotNull
    private final String pass;

    /**
     * Whether the pass body is still active, published to a thread misusing a retained context.
     */
    private volatile boolean valid = true;

    /**
     * Creates one active pass context.
     *
     * @param analyses the run's exact cache
     * @param diagnostics the assigned collector
     * @param cancellation the run token
     * @param executor the configured executor, or {@code null}
     * @param outerAnalyses the enclosing cache, or {@code null}
     * @param outerUnit the enclosing unit, or {@code null}
     * @param pass the captured pass name
     */
    RunPassContext(@NotNull final AnalysisCache<U> analyses,
            @NotNull final Diagnostics diagnostics,
            @NotNull final Cancellation cancellation,
            @Nullable final Executor executor,
            @Nullable final AnalysisCache<?> outerAnalyses,
            @Nullable final Object outerUnit,
            @NotNull final String pass) {
        this.analyses = analyses;
        this.diagnostics = diagnostics;
        this.cancellation = cancellation;
        this.executor = executor;
        this.outerAnalyses = outerAnalyses;
        this.outerUnit = outerUnit;
        this.pass = pass;
    }

    /**
     * Returns the exact active cache.
     *
     * @return the run cache
     * @throws IllegalStateException if the pass has returned
     */
    @NotNull
    @Override
    public AnalysisCache<U> analyses() {
        this.requireValid();
        return this.analyses;
    }

    /**
     * Reads one identity-keyed outer result without computation.
     *
     * @param <P> outer unit type
     * @param <R> result type
     * @param analysis outer analysis key
     * @return the cached result, or {@code null}
     * @throws NullPointerException if {@code analysis} is {@code null}
     * @throws IllegalStateException if the pass has returned
     */
    @Nullable
    @Override
    @SuppressWarnings("unchecked") // Identity lookup guarantees a value was produced by this exact Analysis<P, R>.
    public <P, R> R outerCached(@NotNull final Analysis<P, R> analysis) {
        this.requireValid();
        Objects.requireNonNull(analysis, "analysis");
        if (this.outerAnalyses == null || this.outerUnit == null) {
            return null;
        }
        return (R) this.outerAnalyses.cachedErased(analysis, this.outerUnit);
    }

    /**
     * Returns the active collector.
     *
     * @return the assigned diagnostics
     * @throws IllegalStateException if the pass has returned
     */
    @NotNull
    @Override
    public Diagnostics diagnostics() {
        this.requireValid();
        return this.diagnostics;
    }

    /**
     * Returns the active cancellation token.
     *
     * @return the run token
     * @throws IllegalStateException if the pass has returned
     */
    @NotNull
    @Override
    public Cancellation cancellation() {
        this.requireValid();
        return this.cancellation;
    }

    /**
     * Returns the pipeline executor when configured.
     *
     * @return the executor, or {@code null}
     * @throws IllegalStateException if the pass has returned
     */
    @Nullable
    @Override
    public Executor executor() {
        this.requireValid();
        return this.executor;
    }

    /**
     * Invalidates all access after the pass body exits.
     */
    void invalidate() {
        this.valid = false;
    }

    /**
     * Rejects retained-context access with the captured pass name.
     *
     * @throws IllegalStateException if the pass body has exited
     */
    private void requireValid() {
        if (!this.valid) {
            throw new IllegalStateException("the pass context of " + this.pass + " is no longer valid");
        }
    }
}
