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

package de.splatgames.aether.nodes.process.isolation.worker;

import de.splatgames.aether.nodes.process.isolation.IsolationResult;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.NotNull;

/**
 * Identifies why an isolated worker could not complete an operation.
 *
 * <p>The enum is immutable and thread-safe. Additional worker-failure kinds may be added in later releases, so a switch
 * requires a {@code default} branch when it must remain source-compatible. {@link IsolationResult#toDiagnostics()}
 * maps each kind to the corresponding isolation diagnostic.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see IsolationResult.WorkerFailed
 * @see WorkerFailedException
 */
public enum WorkerFailure {

    /**
     * The host could not construct or start the worker; reported as {@code AN0792}.
     */
    LAUNCH_FAILED("could not be launched"),

    /**
     * A required class was absent from the configured class path; reported as {@code AN0796}.
     */
    CLASS_NOT_FOUND("is missing a class"),

    /**
     * The worker did not become ready or initialize before the startup deadline; reported as {@code AN0792}.
     */
    START_TIMEOUT("did not become ready"),

    /**
     * The worker rejected its configured task during initialization; reported as {@code AN0792}.
     */
    TASK_LOAD_FAILED("could not load its task"),

    /**
     * The worker JVM produced crash evidence or an unclassified fatal memory failure; reported as {@code AN0794}.
     */
    CRASHED("crashed"),

    /**
     * The ready worker exited without a host request to terminate it; reported as {@code AN0794}.
     */
    EXITED("exited"),

    /**
     * The ready worker received an external termination signal; reported as {@code AN0794}.
     */
    KILLED_EXTERNALLY("was killed externally"),

    /**
     * The ready worker stopped answering heartbeat requests; reported as {@code AN0794}.
     */
    UNRESPONSIVE("stopped responding"),

    /**
     * The worker sent malformed or unexpected protocol traffic; reported as {@code AN0795}.
     */
    PROTOCOL_VIOLATION("violated the protocol"),

    /**
     * The task boundary or its codecs failed; reported as {@code AN0794}.
     */
    TASK_BUG("reported a task failure");

    /**
     * Stores the phrase used between “worker process” and its detail.
     */
    @NotNull
    private final String label;

    /**
     * Creates a kind with its stable human-readable label.
     *
     * @param label the lower-case diagnostic phrase
     */
    WorkerFailure(@NotNull final String label) {
        this.label = label;
    }

    /**
     * Returns the phrase used to identify the failure in messages.
     *
     * @return the lower-case stable label
     */
    @ApiStatus.Internal
    @NotNull
    public String label() {
        return this.label;
    }
}
