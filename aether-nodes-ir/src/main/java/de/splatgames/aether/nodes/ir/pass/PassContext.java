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
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.concurrent.Executor;

/**
 * Exposes analyses, diagnostics and execution services during one pass invocation.
 *
 * <p>The context is valid only until the pass returns or throws. Every method rejects later use, including an
 * incorrectly retained reference accessed from another thread afterwards. A context is confined to the invocation
 * thread except that a fan-out pass creates a separate context for each worker.
 *
 * @param <U> unit type
 * @author Erik Pförtner
 * @since 0.1.0
 * @see Pass
 */
@ApiStatus.NonExtendable
public interface PassContext<U> {

    /**
     * Returns the exact cache supplied to the pipeline run.
     *
     * <p>The two-argument {@link AnalysisCache#get(Analysis, Object)} uses {@link Cancellation#NONE}. A pass starting a
     * size-proportional analysis passes {@link #cancellation()} to the three-argument overload.
     *
     * @return the run's mutable analysis cache
     * @throws IllegalStateException if the context is no longer valid
     */
    @NotNull
    AnalysisCache<U> analyses();

    /**
     * Reads a result cached for the enclosing unit of a {@link PassPipeline#forEachUnit} pass.
     *
     * <p>The method never computes and never records a dependency. It returns {@code null} at top level, on a miss or
     * for an analysis belonging to another cache. The result is a snapshot used only for facts the outer pass
     * guarantees stable throughout the fan-out.
     *
     * @param <P> outer unit type
     * @param <R> result type
     * @param analysis the identity-keyed outer analysis
     * @return the cached outer result, or {@code null}
     * @throws NullPointerException if {@code analysis} is {@code null}
     * @throws IllegalStateException if the context is no longer valid
     */
    @Nullable
    <P, R> R outerCached(@NotNull final Analysis<P, R> analysis);

    /**
     * Returns the collector assigned to this invocation.
     *
     * @return the caller collector at top level or a per-unit fork during concurrent fan-out
     * @throws IllegalStateException if the context is no longer valid
     */
    @NotNull
    Diagnostics diagnostics();

    /**
     * Returns the cooperative cancellation token for the run.
     *
     * @return the non-null run token
     * @throws IllegalStateException if the context is no longer valid
     */
    @NotNull
    Cancellation cancellation();

    /**
     * Returns the executor configured on the pipeline running this pass.
     *
     * @return the executor used for fan-out, or {@code null} for calling-thread execution
     * @throws IllegalStateException if the context is no longer valid
     */
    @Nullable
    Executor executor();
}
