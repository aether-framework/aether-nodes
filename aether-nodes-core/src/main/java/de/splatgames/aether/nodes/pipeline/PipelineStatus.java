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
 * Classifies how a pipeline run reached its boundary.
 *
 * <p>{@link #COMPLETED} means every phase returned normally; it does not mean that no diagnostics were reported. A
 * phase using {@link ErrorPolicy#CONTINUE} may report errors and still complete. Callers inspect
 * {@link PipelineResult#diagnostics()} when diagnostic success matters.
 *
 * <h2>Thread safety</h2>
 * Enum constants are immutable and thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see PipelineResult#status()
 */
public enum PipelineStatus {

    /**
     * Every phase completed; output is non-null and stopped phase, failure and failed input are null.
     */
    COMPLETED,

    /**
     * A stop-on-error phase added an accepted error; stopped phase is present and other terminal values are null.
     */
    STOPPED_ON_ERRORS,

    /**
     * Cancellation was observed; stopped phase and cancellation failure are present while output and failed input are
     * null.
     */
    CANCELLED,

    /**
     * A fatal diagnostic or exhausted budget aborted a phase; stopped phase and abort failure are present while output
     * and failed input are null.
     */
    ABORTED,

    /**
     * A phase violated its contract or threw unexpectedly; stopped phase and failure are present while output is null.
     * A linear run also retains the input handed to the failing phase; a graph run has no single failing input.
     */
    FAILED
}
