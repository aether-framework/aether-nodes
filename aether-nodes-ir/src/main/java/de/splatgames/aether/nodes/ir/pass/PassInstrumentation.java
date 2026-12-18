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

/**
 * Observes pass invocations and cache-miss analysis computations.
 *
 * <p>Every method has an empty default. Pass events are emitted by {@link PassPipeline}; analysis events are emitted by
 * an {@link AnalysisCache} created with the same instrumentation object. Cache hits emit no analysis events. Durations
 * are monotonic {@link System#nanoTime()} deltas and may be zero.
 *
 * <h2>Contract</h2>
 * Hooks must not retain the unit and must not throw. A hook failure propagates unchanged and is not converted into a
 * pass diagnostic. When {@link #beforePass(String, Object)} returns normally, the pipeline invokes exactly one
 * terminal pass hook for a normal return or recoverable abrupt stop: {@link #afterPass(String, Object, long,
 * PreservedAnalyses)} for a normal return or {@link #afterPassFailed(String, Object, Throwable)} for an abrupt stop,
 * including cancellation. A {@link VirtualMachineError} bypasses terminal hooks so it can propagate unchanged.
 * Implementations can be called from fan-out workers and therefore must be thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see AnalysisCache#create(java.util.function.Function, PassInstrumentation)
 * @see PassPipeline.Builder#instrumentation(PassInstrumentation)
 */
@ApiStatus.OverrideOnly
public interface PassInstrumentation {

    /**
     * Observes a pass immediately before its body starts.
     *
     * @param pass the captured non-blank pass name
     * @param unit the unit about to be mutated
     */
    default void beforePass(@NotNull final String pass, @NotNull final Object unit) {
    }

    /**
     * Observes a normally returned pass before verification and invalidation.
     *
     * @param pass the captured non-blank pass name
     * @param unit the mutated unit
     * @param nanos elapsed nanoseconds around the pass body
     * @param preserved the non-null returned claim
     */
    default void afterPass(@NotNull final String pass,
            @NotNull final Object unit,
            final long nanos,
            @NotNull final PreservedAnalyses preserved) {
    }

    /**
     * Observes an abrupt pass, verifier or preservation-check failure.
     *
     * @param pass the captured non-blank pass name
     * @param unit the unit whose state is no longer trusted
     * @param failure the failure that stopped the run
     */
    default void afterPassFailed(@NotNull final String pass,
            @NotNull final Object unit,
            @NotNull final Throwable failure) {
    }

    /**
     * Observes an analysis immediately before a cache-miss computation starts.
     *
     * @param analysis the stable analysis name
     * @param unit the unit being inspected
     */
    default void beforeAnalysis(@NotNull final String analysis, @NotNull final Object unit) {
    }

    /**
     * Observes a normally completed cache-miss computation.
     *
     * @param analysis the stable analysis name
     * @param unit the inspected unit
     * @param nanos elapsed nanoseconds around the computation
     */
    default void afterAnalysis(@NotNull final String analysis,
            @NotNull final Object unit,
            final long nanos) {
    }
}
