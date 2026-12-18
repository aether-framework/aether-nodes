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

package de.splatgames.aether.nodes.process.isolation.internal.host;

import de.splatgames.aether.nodes.process.isolation.IsolationResult;
import de.splatgames.aether.nodes.process.isolation.limit.HardLimit;
import de.splatgames.aether.nodes.process.isolation.worker.WorkerFailedException;
import de.splatgames.aether.nodes.process.isolation.worker.WorkerFailure;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.Objects;

/**
 * Carries the supervisor's authoritative ending before it is projected to a facade-specific result.
 *
 * <p>The classification is chosen before any host kill, so teardown cannot rewrite an external exit as a host-caused
 * outcome. Standard error can be replaced with the final post-teardown capture by constructing a copy.
 *
 * @param kind broad ending family
 * @param limit hard limit for {@link Kind#LIMIT}, otherwise {@code null}
 * @param failure worker failure for {@link Kind#WORKER}, otherwise {@code null}
 * @param detail deterministic detail
 * @param stderrTail bounded stderr tail
 * @author Erik Pförtner
 * @since 0.1.0
 */
public record Ending(@NotNull Kind kind,
        @Nullable HardLimit limit,
        @Nullable WorkerFailure failure,
        @NotNull String detail,
        @NotNull String stderrTail) {

    /**
     * Identifies the facade-independent ending family.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public enum Kind {

        /**
         * A hard limit was enforced.
         */
        LIMIT,

        /**
         * The host cancelled the operation.
         */
        CANCELLED,

        /**
         * A worker or task-boundary failure occurred.
         */
        WORKER
    }

    /**
     * Validates nullness and the limit-or-failure discriminator.
     *
     * @throws NullPointerException if {@code kind}, {@code detail}, or {@code stderrTail} is {@code null}
     * @throws IllegalArgumentException if the selected kind lacks or conflicts with its classified value
     */
    @SuppressWarnings("RequireJavadocComplete")
    public Ending {
        Objects.requireNonNull(kind, "kind");
        Objects.requireNonNull(detail, "detail");
        Objects.requireNonNull(stderrTail, "stderrTail");
        if (kind == Kind.LIMIT && (limit == null || failure != null)) {
            throw new IllegalArgumentException("LIMIT requires only a hard limit");
        }
        if (kind == Kind.WORKER && (failure == null || limit != null)) {
            throw new IllegalArgumentException("WORKER requires only a worker failure");
        }
        if (kind == Kind.CANCELLED && (limit != null || failure != null)) {
            throw new IllegalArgumentException("CANCELLED cannot carry a limit or worker failure");
        }
    }

    /**
     * Converts the ending to the public one-shot isolation result.
     *
     * @param <O> output type retained by the result
     * @return immutable result case
     */
    @NotNull
    public <O> IsolationResult<O> toResult() {
        return switch (this.kind) {
            case LIMIT -> new IsolationResult.LimitExceeded<>(
                    Objects.requireNonNull(this.limit, "limit"), this.detail);
            case CANCELLED -> new IsolationResult.Cancelled<>();
            case WORKER -> new IsolationResult.WorkerFailed<>(
                    Objects.requireNonNull(this.failure, "failure"), this.detail, this.stderrTail);
        };
    }

    /**
     * Converts a raw-connection worker or hard-limit ending to its asynchronous exception.
     *
     * @return immutable worker-failure exception
     * @throws IllegalStateException for cancellation, which closes a raw connection without a worker exception
     */
    @NotNull
    public WorkerFailedException toException() {
        return switch (this.kind) {
            case WORKER -> new WorkerFailedException(
                    Objects.requireNonNull(this.failure, "failure"), this.detail, this.stderrTail);
            case LIMIT -> limitException();
            case CANCELLED -> throw new IllegalStateException("a cancelled ending has no worker failure exception");
        };
    }

    /**
     * Maps hard limits to the failure vocabulary available to raw connections.
     *
     * @return mapped exception
     */
    @NotNull
    private WorkerFailedException limitException() {
        return switch (Objects.requireNonNull(this.limit, "limit")) {
            case HEAP -> new WorkerFailedException(
                    WorkerFailure.EXITED, "ran out of heap memory (exit code 3)", this.stderrTail);
            case METASPACE -> new WorkerFailedException(
                    WorkerFailure.EXITED, "ran out of metaspace (exit code 3)", this.stderrTail);
            case FRAME_SIZE -> new WorkerFailedException(
                    WorkerFailure.PROTOCOL_VIOLATION, this.detail, this.stderrTail);
            case SOURCE_SIZE, WALL_TIME -> new WorkerFailedException(
                    WorkerFailure.EXITED, this.detail, this.stderrTail);
        };
    }
}
