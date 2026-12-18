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
import org.jetbrains.annotations.NotNull;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/**
 * Buffers nested reads until its owning analysis completes successfully.
 *
 * <p>Delayed edge publication prevents a failed caller from leaving reverse edges to otherwise valid nested results.
 * The context also owns the cross-unit check because it knows the active stable key.
 *
 * @param <U> unit type
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class CacheAnalysisContext<U> implements AnalysisContext<U> {

    /**
     * Cache that owns the active computation.
     */
    @NotNull
    private final AnalysisCache<U> cache;

    /**
     * Stable id of the active unit.
     */
    @NotNull
    private final Object unitKey;

    /**
     * Analysis whose reads are being recorded.
     */
    @NotNull
    private final Analysis<U, ?> analysis;

    /**
     * Token inherited from the outer cache read.
     */
    @NotNull
    private final Cancellation cancellation;

    /**
     * Successful nested reads in call order.
     */
    @NotNull
    private final ArrayList<Analysis<?, ?>> dependencies = new ArrayList<>();

    /**
     * Whether the enclosing computation is still active, published to a thread misusing a retained context.
     */
    private volatile boolean valid = true;

    /**
     * Creates a context for one active cache-miss computation.
     *
     * @param cache the owning cache
     * @param unitKey the active stable id
     * @param analysis the caller analysis
     * @param cancellation the inherited token
     */
    CacheAnalysisContext(@NotNull final AnalysisCache<U> cache,
            @NotNull final Object unitKey,
            @NotNull final Analysis<U, ?> analysis,
            @NotNull final Cancellation cancellation) {
        this.cache = cache;
        this.unitKey = unitKey;
        this.analysis = analysis;
        this.cancellation = cancellation;
    }

    /**
     * Reads one nested result and buffers its dependency edge.
     *
     * @param <R> result type
     * @param nested the nested analysis
     * @param requestedUnit the requested unit
     * @return the cached or computed nested result
     * @throws NullPointerException if an argument is {@code null}
     * @throws IllegalArgumentException if the requested unit has a different stable id
     * @throws IllegalStateException if the context is no longer active
     */
    @NotNull
    @Override
    public <R> R get(@NotNull final Analysis<U, R> nested, @NotNull final U requestedUnit) {
        this.requireValid();
        Objects.requireNonNull(nested, "analysis");
        Objects.requireNonNull(requestedUnit, "unit");
        this.cancellation.checkCancelled();
        final Object requestedKey = this.cache.requireKey(requestedUnit);
        if (!this.unitKey.equals(requestedKey)) {
            throw new IllegalArgumentException("analysis " + this.analysis.name()
                    + " may only read results of unit \"" + this.unitKey + "\", not \""
                    + requestedKey + "\"");
        }
        final R result = this.cache.getNested(nested, requestedUnit, this.unitKey, this.cancellation);
        this.dependencies.add(nested);
        return result;
    }

    /**
     * Returns the token inherited from the outer cache lookup.
     *
     * @return the active cancellation token
     * @throws IllegalStateException if the context is no longer active
     */
    @NotNull
    @Override
    public Cancellation cancellation() {
        this.requireValid();
        return this.cancellation;
    }

    /**
     * Returns the successfully completed nested reads for atomic edge publication.
     *
     * @return an unmodifiable snapshot in call order
     */
    @NotNull
    List<Analysis<?, ?>> dependencies() {
        return List.copyOf(this.dependencies);
    }

    /**
     * Invalidates every public operation after the analysis returns.
     */
    void invalidate() {
        this.valid = false;
    }

    /**
     * Rejects retained-context use with the caller analysis name.
     *
     * @throws IllegalStateException if the enclosing computation has returned
     */
    private void requireValid() {
        if (!this.valid) {
            throw new IllegalStateException("the analysis context of " + this.analysis.name()
                    + " is no longer valid");
        }
    }
}
