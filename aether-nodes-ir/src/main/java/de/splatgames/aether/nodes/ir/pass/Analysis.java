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

import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Unmodifiable;

import java.util.Set;

/**
 * Computes one immutable fact about a unit for an {@link AnalysisCache}.
 *
 * <h2>Contract</h2>
 * An analysis is identified by object identity, not by {@link Object#equals(Object)}. A language therefore creates one
 * instance and normally keeps it in a {@code static final} field. Distinct instances occupy distinct cache entries
 * even when they compare equal. {@link #compute(AnalysisContext, Object)} is deterministic, does not mutate its unit,
 * returns a non-null result and does not retain its context.
 *
 * <!-- @formatter:off -->
 * {@snippet lang=java id=analysisDeclaration :
 * static final Analysis<DemoFunction, Dominators> DOMINATORS =
 *         CfgAnalyses.dominators(DemoFunction::cfg);
 * }
 * <!-- @formatter:on -->
 *
 * <p>The sets returned by {@link #sets()} name all unit properties that together determine the result. An empty set is
 * conservative: only an explicit analysis claim or {@link PreservedAnalyses#all()} preserves the result.
 *
 * <h2>Thread safety</h2>
 * Implementations shared between pipelines must be thread-safe. A computation for one unit is confined to the thread
 * using that unit's cache entry.
 *
 * @param <U> unit type
 * @param <R> result type
 * @author Erik Pförtner
 * @since 0.1.0
 * @see AnalysisCache
 * @see PreservedAnalyses
 */
@ApiStatus.OverrideOnly
public interface Analysis<U, R> {

    /**
     * Returns the stable display name used by instrumentation and diagnostics.
     *
     * @return a non-blank stable name
     */
    @NotNull
    String name();

    /**
     * Computes a result from the current state of one unit.
     *
     * <p>Other analyses are read through {@link AnalysisContext#get(Analysis, Object)} so the cache can record the
     * dependency. Returning {@code null} is a contract violation reported as an {@link IllegalStateException} by the
     * cache.
     *
     * @param context the valid context for this computation
     * @param unit the unit to inspect without mutation
     * @return the non-null deterministic result
     * @throws NullPointerException if {@code context} or {@code unit} is {@code null}
     * @throws IllegalStateException if a nested analysis cycle or another cache contract violation is detected
     */
    @NotNull
    R compute(@NotNull final AnalysisContext<U> context, @NotNull final U unit);

    /**
     * Returns the unit properties that together fully determine the result.
     *
     * <p>The returned set and its elements must be non-null and stable. The default empty set prevents preservation by
     * a set-only claim.
     *
     * @return the immutable determining-property set
     */
    @NotNull
    @Unmodifiable
    default Set<AnalysisSet> sets() {
        return Set.of();
    }
}
