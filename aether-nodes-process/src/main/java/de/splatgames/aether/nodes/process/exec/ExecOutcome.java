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

package de.splatgames.aether.nodes.process.exec;

import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Range;

import java.time.Duration;
import java.util.Objects;

/**
 * Separates a direct child exit from every termination or launch decision made by Aether Nodes.
 *
 * <h2>Handling every outcome</h2>
 * <!-- @formatter:off -->
 * {@snippet lang=java id=boundedRun :
 * final Command command = Command.of(program, "-version");
 * final ExecLimits limits = ExecLimits.defaults()
 *         .withTimeout(Duration.ofSeconds(10))
 *         .withMaxOutputBytes(1_048_576);
 * try (CancellationSource source = CancellationSource.create()) {
 *     final ExecResult result = Exec.run(command, limits, source.token());
 *     return switch (result.outcome()) {
 *         case ExecOutcome.Exited(final int code) -> "exited " + code;
 *         case ExecOutcome.TimedOut _ -> "timed out";
 *         case ExecOutcome.Cancelled _ -> "cancelled";
 *         case ExecOutcome.OutputLimitExceeded _ -> "too much output";
 *         case ExecOutcome.FailedToStart(final StartFailure reason, _) -> "not started: " + reason;
 *     };
 * }
 * }
 * <!-- @formatter:on -->
 *
 * <p>{@link Exited} means the direct child ended without a Nodes termination decision, including non-zero and
 * signal-shaped exit codes. Timeout, cancellation, and output-cap outcomes retain the number of observed processes
 * still
 * alive after bounded termination attempts. Implementations are immutable and thread-safe. The permitted set is
 * complete
 * and will not grow.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see ExecResult#outcome()
 */
public sealed interface ExecOutcome permits ExecOutcome.Exited, ExecOutcome.TimedOut, ExecOutcome.Cancelled,
        ExecOutcome.OutputLimitExceeded, ExecOutcome.FailedToStart {

    /**
     * Reports a direct child that ended without a prior Nodes termination decision.
     *
     * <p>The code is the operating system value exposed by {@link Process#exitValue()} and can be non-zero.
     *
     * @param code direct-child exit code
     * @author Erik Pförtner
     * @since 0.1.0
     */
    record Exited(int code) implements ExecOutcome {
    }

    /**
     * Reports termination after the configured process timeout won the race with direct-child exit.
     *
     * @param after configured timeout, not measured elapsed time
     * @param leftAlive observed process count still alive after bounded termination
     * @author Erik Pförtner
     * @since 0.1.0
     */
    record TimedOut(@NotNull Duration after,
            @Range(from = 0, to = Integer.MAX_VALUE) int leftAlive) implements ExecOutcome {

        /**
         * Validates the immutable timeout outcome.
         *
         * @throws NullPointerException if {@code after} is {@code null}
         * @throws IllegalArgumentException if {@code leftAlive} is negative
         */
        @SuppressWarnings("RequireJavadocComplete")
        public TimedOut {
            Objects.requireNonNull(after, "after");
            requireNonNegative("leftAlive", leftAlive);
        }
    }

    /**
     * Reports termination requested by cancellation, interruption, or handle closure.
     *
     * @param leftAlive observed process count still alive after bounded termination
     * @author Erik Pförtner
     * @since 0.1.0
     */
    record Cancelled(@Range(from = 0, to = Integer.MAX_VALUE) int leftAlive) implements ExecOutcome {

        /**
         * Validates the immutable cancellation outcome.
         *
         * @throws IllegalArgumentException if {@code leftAlive} is negative
         */
        @SuppressWarnings("RequireJavadocComplete")
        public Cancelled {
            requireNonNegative("leftAlive", leftAlive);
        }
    }

    /**
     * Reports termination after combined stdout and stderr bytes first exceeded the configured cap.
     *
     * @param bytes combined count observed when the cap was crossed
     * @param leftAlive observed process count still alive after bounded termination
     * @author Erik Pförtner
     * @since 0.1.0
     */
    record OutputLimitExceeded(@Range(from = 0, to = Long.MAX_VALUE) long bytes,
            @Range(from = 0, to = Integer.MAX_VALUE) int leftAlive) implements ExecOutcome {

        /**
         * Validates non-negative observed counts.
         *
         * @throws IllegalArgumentException if {@code bytes} or {@code leftAlive} is negative
         */
        @SuppressWarnings("RequireJavadocComplete")
        public OutputLimitExceeded {
            if (bytes < 0) {
                throw new IllegalArgumentException("bytes must not be negative: " + bytes);
            }
            requireNonNegative("leftAlive", leftAlive);
        }
    }

    /**
     * Reports a validated or operating-system launch failure without throwing.
     *
     * <p>The detail is a lower-case phrase without a closing period. It identifies an argument only by index and never
     * includes a redacted value or environment value.
     *
     * @param reason stable failure category
     * @param detail safe human-readable detail phrase
     * @author Erik Pförtner
     * @since 0.1.0
     */
    record FailedToStart(@NotNull StartFailure reason, @NotNull String detail) implements ExecOutcome {

        /**
         * Rejects absent failure components.
         *
         * @throws NullPointerException if a component is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        public FailedToStart {
            Objects.requireNonNull(reason, "reason");
            Objects.requireNonNull(detail, "detail");
        }
    }

    /**
     * Rejects a negative survivor count shared by three outcome records.
     *
     * @param name component name
     * @param value candidate count
     * @throws IllegalArgumentException if {@code value} is negative
     */
    private static void requireNonNegative(@NotNull final String name, final int value) {
        if (value < 0) {
            throw new IllegalArgumentException(name + " must not be negative: " + value);
        }
    }
}
