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

package de.splatgames.aether.nodes.pipeline;

import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.NotNull;

/**
 * Transforms one phase input into the artifact passed to the next phase.
 *
 * <h2>Contract</h2>
 * A pipeline invokes the function exactly once per phase and run on the thread that called
 * {@link Pipeline#run(Object)}. Returning {@code null} is a contract violation represented as
 * {@link PipelineStatus#FAILED} with {@link PipelineCodes#PHASE_FAILED}; it does not escape from the run. The context
 * is valid only during the call and must not be retained.
 *
 * <p>Loops proportional to input size call {@link PhaseContext#checkCancelled()} at least once every 4,096
 * iterations. Implementations report malformed input through {@link PhaseContext#diagnostics()} rather than throwing.
 *
 * <h2>Thread safety</h2>
 * The same function may be invoked concurrently by independent runs. Implementations are stateless or provide their
 * own thread safety.
 *
 * @param <I> phase input type
 * @param <O> phase output type
 * @author Erik Pförtner
 * @since 0.1.0
 * @see Phase#of(String, PhaseFunction)
 */
@FunctionalInterface
@ApiStatus.OverrideOnly
public interface PhaseFunction<I, O> {

    /**
     * Computes one non-null output from the supplied input.
     *
     * @param context the context valid for this invocation
     * @param input the non-null artifact from the preceding phase or pipeline caller
     * @return the non-null artifact for the next phase
     * @throws de.splatgames.aether.nodes.control.CancelledException if cooperative cancellation is observed
     */
    @NotNull
    O apply(@NotNull final PhaseContext context, @NotNull final I input);
}
