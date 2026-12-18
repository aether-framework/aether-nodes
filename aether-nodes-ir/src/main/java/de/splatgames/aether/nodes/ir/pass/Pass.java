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
 * Mutates one intermediate-representation unit and reports which cached results remain exact.
 *
 * <p>{@link #name()} is captured once when the pass is added to a {@link PassPipeline.Builder}. The run may freely
 * mutate its unit but returns a truthful result claim. {@link PreservedAnalyses#none()} is always safe. Returning
 * {@link PreservedAnalyses#all()} promises equality with a fresh computation for every cached analysis, including
 * side-table analyses and index-based analyses affected by renumbering or unit replacement. A false claim can leave a
 * stale result unless preservation verification is enabled.
 *
 * <!-- @formatter:off -->
 * {@snippet lang=java id=passPipelineRun :
 * final AnalysisCache<DemoFunction> analyses = AnalysisCache.create(DemoFunction::name);
 * final PassPipeline<DemoFunction> passes = PassPipeline.<DemoFunction>builder()
 *         .add(new RenumberNothing())
 *         .verifyPreserved(true)
 *         .build();
 * final PassRunResult result = passes.run(function, analyses, diagnostics);
 * return result.completed() ? "COMPLETED:" + result.timings().size() : "FAILED";
 * }
 * <!-- @formatter:on -->
 *
 * <p>A pass does not retain its context, does not assume that structural verification was skipped and does not retain
 * private cached facts across invocations. Returning {@code null} is a contract violation handled as a failed pass.
 *
 * @param <U> unit type
 * @author Erik Pförtner
 * @since 0.1.0
 * @see PassPipeline
 * @see PreservedAnalyses
 */
@ApiStatus.OverrideOnly
public interface Pass<U> {

    /**
     * Returns the stable non-blank display name captured by a pipeline builder.
     *
     * @return the stable pass name
     */
    @NotNull
    String name();

    /**
     * Mutates one unit and describes exactly which prior analysis results remain valid.
     *
     * @param context the context valid only during this invocation
     * @param unit the unit to mutate
     * @return the non-null preservation claim
     * @throws NullPointerException if {@code context} or {@code unit} is {@code null}
     */
    @NotNull
    PreservedAnalyses run(@NotNull final PassContext<U> context, @NotNull final U unit);
}
