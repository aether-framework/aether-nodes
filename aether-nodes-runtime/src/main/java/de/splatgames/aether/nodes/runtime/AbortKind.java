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

package de.splatgames.aether.nodes.runtime;

/**
 * Classifies the closed set of reasons that abort guest evaluation.
 *
 * <p>The permitted values are frozen. Deterministic kinds depend only on guest work and configured limits;
 * non-deterministic kinds observe host time or an external request. Enum values are immutable and thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see EvaluationAbort
 */
public enum AbortKind {

    /**
     * A deterministic {@link StepLimitExceeded} exhausted available guest work steps.
     */
    STEPS,

    /**
     * A {@link CallDepthExceeded} reached a deterministic guest bound or a host-dependent native stack boundary.
     */
    CALL_DEPTH,

    /**
     * An {@link AllocationLimitExceeded} crossed a deterministic unit bound or a host-dependent measured heap guard.
     */
    ALLOCATION,

    /**
     * A deterministic {@link OutputLimitExceeded} crossed the output-character bound.
     */
    OUTPUT,

    /**
     * A non-deterministic {@link DeadlineExceeded} observed elapsed host time.
     */
    DEADLINE,

    /**
     * A non-deterministic {@link EvaluationCancelled} observed cancellation or interruption.
     */
    CANCELLED,

    /**
     * A deterministic {@link ThunkCycleDetected} found a cyclic lazy dependency.
     */
    CYCLE
}
