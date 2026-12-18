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
 * Runs the body of one whole-input artifact-graph phase.
 *
 * <h2>Contract</h2>
 * A graph invokes an action exactly once per phase and run on the thread that called
 * {@link PhaseGraph#run(RunOptions)}. The action reads declared requirements and run seeds through
 * {@link PhaseContext#require(ArtifactKey)} or {@link PhaseContext#find(ArtifactKey)}, and publishes every declared
 * product exactly once through {@link PhaseContext#produce(ArtifactKey, Object)}. The context is valid only during the
 * call and must not be retained.
 *
 * <p>Malformed program input is reported through {@link PhaseContext#diagnostics()} rather than thrown. Loops
 * proportional to input size call {@link PhaseContext#checkCancelled()} at least once every 4,096 iterations.
 * Cancellation, diagnostic aborts, budget exhaustion and unexpected failures are represented in the graph result;
 * {@link VirtualMachineError} propagates unchanged.
 *
 * <h2>Thread safety</h2>
 * Independent graph runs may invoke the same action concurrently. Implementations are stateless or provide their own
 * thread safety.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see GraphPhase.Builder#action(PhaseAction)
 */
@FunctionalInterface
@ApiStatus.OverrideOnly
public interface PhaseAction {

    /**
     * Reads requirements and publishes every declared product.
     *
     * @param context the context valid for this invocation
     * @throws de.splatgames.aether.nodes.control.CancelledException if cooperative cancellation is observed
     */
    void run(@NotNull final PhaseContext context);
}
