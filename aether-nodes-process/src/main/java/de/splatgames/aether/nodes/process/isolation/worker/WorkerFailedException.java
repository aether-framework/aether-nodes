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
import org.jetbrains.annotations.NotNull;

import java.io.Serial;
import java.util.Objects;

/**
 * Reports an asynchronously observed failure from a raw worker operation.
 *
 * <p>The exception retains its ordinary Java stack trace and a bounded standard-error tail. It is immutable,
 * serializable, and thread-safe. An empty standard-error string means that the host captured no text.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see IsolationResult.WorkerFailed
 */
public final class WorkerFailedException extends RuntimeException {

    /**
     * Serialization version for the stable exception state.
     */
    @Serial
    private static final long serialVersionUID = 1L;

    /**
     * Classified worker failure.
     */
    @NotNull
    private final WorkerFailure failure;

    /**
     * Deterministic failure detail.
     */
    @NotNull
    private final String detail;

    /**
     * Bounded decoded worker stderr tail.
     */
    @NotNull
    private final String stderrTail;

    /**
     * Creates a worker failure with its classified detail and captured standard error.
     *
     * @param failure classified failure kind
     * @param detail deterministic explanation
     * @param stderrTail bounded decoded stderr tail, or an empty string
     * @throws NullPointerException if an argument is {@code null}
     */
    public WorkerFailedException(@NotNull final WorkerFailure failure,
            @NotNull final String detail,
            @NotNull final String stderrTail) {
        super("worker process " + Objects.requireNonNull(failure, "failure").label() + ": "
                + Objects.requireNonNull(detail, "detail"));
        this.failure = failure;
        this.detail = detail;
        this.stderrTail = Objects.requireNonNull(stderrTail, "stderrTail");
    }

    /**
     * Returns the classified worker failure.
     *
     * @return the non-null failure kind
     */
    @NotNull
    public WorkerFailure failure() {
        return this.failure;
    }

    /**
     * Returns the deterministic failure detail.
     *
     * @return the non-null detail string
     */
    @NotNull
    public String detail() {
        return this.detail;
    }

    /**
     * Returns the bounded decoded worker standard-error tail.
     *
     * @return captured text, or an empty string when no text was captured
     */
    @NotNull
    public String stderrTail() {
        return this.stderrTail;
    }
}
