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

package de.splatgames.aether.nodes.process.isolation;

import de.splatgames.aether.nodes.diagnostic.DiagnosticList;
import de.splatgames.aether.nodes.process.isolation.internal.host.IsolationDiagnostics;
import de.splatgames.aether.nodes.process.isolation.limit.BudgetKind;
import de.splatgames.aether.nodes.process.isolation.limit.HardLimit;
import de.splatgames.aether.nodes.process.isolation.worker.WorkerFailure;
import org.jetbrains.annotations.NotNull;

import java.util.Objects;

/**
 * Represents every settled outcome of one isolated task run.
 *
 * <p>The six permitted cases are frozen so callers may use an exhaustive pattern switch. Results are immutable and
 * thread-safe when a completed value is itself thread-safe. Guest diagnostics preserve worker order; host diagnostics
 * derived by {@link #toDiagnostics()} are deterministic and have no source location.
 *
 * <h2>Exhaustive handling</h2>
 * <!-- @formatter:off -->
 * {@snippet lang=java id=isolationResultSwitch :
 * return switch (result) {
 *     case IsolationResult.Completed<Integer> completed -> "completed " + completed.value();
 *     case IsolationResult.GuestFailure<Integer> _ -> "guest failure";
 *     case IsolationResult.BudgetExceeded<Integer> exceeded -> "budget " + exceeded.kind();
 *     case IsolationResult.LimitExceeded<Integer> exceeded -> "limit " + exceeded.limit();
 *     case IsolationResult.Cancelled<Integer> _ -> "cancelled";
 *     case IsolationResult.WorkerFailed<Integer> failed -> "worker " + failed.failure();
 * };
 * }
 * <!-- @formatter:on -->
 *
 * <h2>Diagnostics</h2>
 * {@link Completed}, {@link GuestFailure}, and {@link BudgetExceeded} expose the diagnostics already decoded from the
 * worker. {@link LimitExceeded} produces {@code AN0793}. {@link WorkerFailed} produces {@code AN0792}, {@code AN0794},
 * {@code AN0795}, or {@code AN0796}, depending on its failure kind. {@link Cancelled} has no diagnostic.
 *
 * @param <O> completed output type
 * @author Erik Pförtner
 * @since 0.1.0
 */
public sealed interface IsolationResult<O> permits IsolationResult.Completed, IsolationResult.GuestFailure,
        IsolationResult.BudgetExceeded, IsolationResult.LimitExceeded, IsolationResult.Cancelled,
        IsolationResult.WorkerFailed {

    /**
     * Represents a successful task value and any non-fatal guest diagnostics.
     *
     * @param <O> output type
     * @param value decoded output value
     * @param diagnostics diagnostics emitted by the task, followed by host warnings
     * @author Erik Pförtner
     * @since 0.1.0
     */
    record Completed<O>(@NotNull O value, @NotNull DiagnosticList diagnostics) implements IsolationResult<O> {

        /**
         * Rejects null output and diagnostics before retaining the immutable outcome.
         *
         * @throws NullPointerException if {@code value} or {@code diagnostics} is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        public Completed {
            Objects.requireNonNull(value, "value");
            Objects.requireNonNull(diagnostics, "diagnostics");
        }
    }

    /**
     * Represents a task-defined failure described by guest diagnostics.
     *
     * @param <O> output type retained for generic result handling
     * @param diagnostics diagnostics emitted by the task, followed by host warnings
     * @author Erik Pförtner
     * @since 0.1.0
     */
    record GuestFailure<O>(@NotNull DiagnosticList diagnostics) implements IsolationResult<O> {

        /**
         * Rejects a null diagnostic list before retaining the immutable outcome.
         *
         * @throws NullPointerException if {@code diagnostics} is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        public GuestFailure {
            Objects.requireNonNull(diagnostics, "diagnostics");
        }
    }

    /**
     * Represents exhaustion of a deterministic cooperative task budget.
     *
     * @param <O> output type retained for generic result handling
     * @param kind exhausted budget dimension
     * @param diagnostics diagnostics emitted before exhaustion, followed by host warnings
     * @author Erik Pförtner
     * @since 0.1.0
     */
    record BudgetExceeded<O>(@NotNull BudgetKind kind, @NotNull DiagnosticList diagnostics)
            implements IsolationResult<O> {

        /**
         * Rejects null components before retaining the immutable outcome.
         *
         * @throws NullPointerException if {@code kind} or {@code diagnostics} is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        public BudgetExceeded {
            Objects.requireNonNull(kind, "kind");
            Objects.requireNonNull(diagnostics, "diagnostics");
        }
    }

    /**
     * Represents enforcement of a hard host or worker-JVM limit.
     *
     * @param <O> output type retained for generic result handling
     * @param limit exceeded hard-limit dimension
     * @param detail deterministic explanation of the observed condition
     * @author Erik Pförtner
     * @since 0.1.0
     */
    record LimitExceeded<O>(@NotNull HardLimit limit, @NotNull String detail) implements IsolationResult<O> {

        /**
         * Rejects null components before retaining the immutable outcome.
         *
         * @throws NullPointerException if {@code limit} or {@code detail} is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        public LimitExceeded {
            Objects.requireNonNull(limit, "limit");
            Objects.requireNonNull(detail, "detail");
        }
    }

    /**
     * Represents host cancellation before the task produced an authoritative outcome.
     *
     * <p>All instances are equal and carry no diagnostic because cancellation is control flow rather than a failure.
     *
     * @param <O> output type retained for generic result handling
     * @author Erik Pförtner
     * @since 0.1.0
     */
    record Cancelled<O>() implements IsolationResult<O> {
    }

    /**
     * Represents a worker-process or task-boundary failure.
     *
     * @param <O> output type retained for generic result handling
     * @param failure classified failure kind
     * @param detail deterministic explanation of the observed condition
     * @param stderrTail bounded decoded tail of worker standard error, or an empty string
     * @author Erik Pförtner
     * @since 0.1.0
     */
    record WorkerFailed<O>(@NotNull WorkerFailure failure,
            @NotNull String detail,
            @NotNull String stderrTail) implements IsolationResult<O> {

        /**
         * Rejects null components before retaining the immutable outcome.
         *
         * @throws NullPointerException if a component is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        public WorkerFailed {
            Objects.requireNonNull(failure, "failure");
            Objects.requireNonNull(detail, "detail");
            Objects.requireNonNull(stderrTail, "stderrTail");
        }
    }

    /**
     * Converts the outcome to its stable diagnostic representation.
     *
     * <p>Guest outcomes return their stored {@link DiagnosticList} instance. Cancellation returns the shared empty
     * list. Other cases return one locationless host diagnostic with a bounded standard-error note when available.
     *
     * @return the outcome diagnostics in deterministic order
     */
    @NotNull
    default DiagnosticList toDiagnostics() {
        return IsolationDiagnostics.of(this);
    }
}
