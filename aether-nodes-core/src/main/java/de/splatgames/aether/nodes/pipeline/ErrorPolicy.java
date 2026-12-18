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

/**
 * Chooses whether a successful phase invocation may pass newly accepted errors to the next phase.
 *
 * <p>The decision compares the diagnostic collector's accepted error count immediately before and after the phase
 * function. A deduplicated occurrence does not increase that count. Warnings promoted by the collector policy do.
 * Instrumentation and dump failures reported after the phase function never affect the decision.
 *
 * <h2>Usage</h2>
 * <!-- @formatter:off -->
 * {@snippet lang=java id=pipelineContinue :
 * final Phase<String, String> validate = Phase.<String, String>of("validate", (context, input) -> {
 *     context.diagnostics().error("invalid but recoverable input");
 *     return input.trim();
 * }).withErrorPolicy(ErrorPolicy.CONTINUE);
 * final PipelineResult<Integer> result = Pipeline.start(validate)
 *         .then("measure", (context, input) -> input.length())
 *         .run("  value  ");
 * return result.status() + ":" + result.diagnostics().hasErrors();
 * }
 * <!-- @formatter:on -->
 *
 * <h2>Thread safety</h2>
 * Enum constants are immutable and thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see Phase#withErrorPolicy(ErrorPolicy)
 */
public enum ErrorPolicy {

    /**
     * Ends the run with {@link PipelineStatus#STOPPED_ON_ERRORS} when the phase increases the accepted error count.
     */
    STOP_ON_ERROR,

    /**
     * Runs the next phase despite newly accepted errors; the next phase must tolerate partial or poison values.
     */
    CONTINUE
}
