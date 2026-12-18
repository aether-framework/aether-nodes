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

package de.splatgames.aether.nodes.driver.build.internal;

import de.splatgames.aether.nodes.diagnostic.report.Diagnostics;
import de.splatgames.aether.nodes.driver.build.RebuildReason;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.time.Duration;
import java.util.List;
import java.util.Objects;

/**
 * Publishes one immutable worker result to the joiner through a blocking queue.
 *
 * <p>The queue publication supplies the happens-before edge for the value and optional collector. Heap and stack
 * exhaustion deliberately discard the collector because its state may have been interrupted during mutation.
 *
 * @param <T> task result type
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class JobCompletion<T> {

    /**
     * Completion classification.
     */
    @NotNull
    private final Kind kind;

    /**
     * Unit wire id or job id used by failure diagnostics.
     */
    @NotNull
    private final String subject;

    /**
     * Successful task value.
     */
    @Nullable
    private final T value;

    /**
     * Failure retained for joiner-side conversion.
     */
    @Nullable
    private final Throwable failure;

    /**
     * Job collector safe to finish after publication.
     */
    @Nullable
    private final Diagnostics diagnostics;

    /**
     * Cache-lookup reasons retained across an abnormal compile-task boundary.
     */
    @NotNull
    private final List<RebuildReason> reasons;

    /**
     * Worker wall time.
     */
    @NotNull
    private final Duration duration;

    /**
     * Stores one completely classified result.
     *
     * @param kind completion classification
     * @param subject unit or job identity
     * @param value optional successful value
     * @param failure optional failure
     * @param diagnostics optional job collector
     * @param reasons cache-lookup reasons retained for failed compile tasks
     * @param duration non-negative wall time
     * @throws NullPointerException if {@code kind}, {@code subject}, or {@code duration} is {@code null}
     */
    private JobCompletion(@NotNull final Kind kind,
            @NotNull final String subject,
            @Nullable final T value,
            @Nullable final Throwable failure,
            @Nullable final Diagnostics diagnostics,
            @NotNull final List<RebuildReason> reasons,
            @NotNull final Duration duration) {
        this.kind = Objects.requireNonNull(kind, "kind");
        this.subject = Objects.requireNonNull(subject, "subject");
        this.value = value;
        this.failure = failure;
        this.diagnostics = diagnostics;
        this.reasons = List.copyOf(Objects.requireNonNull(reasons, "reasons"));
        this.duration = Objects.requireNonNull(duration, "duration");
    }

    /**
     * Creates a successful completion.
     *
     * @param <T> task value type
     * @param subject unit or job identity
     * @param value task value
     * @param diagnostics optional task collector
     * @return successful completion with zero duration until timed by the runner
     */
    @NotNull
    static <T> JobCompletion<T> succeeded(@NotNull final String subject,
            @Nullable final T value,
            @Nullable final Diagnostics diagnostics) {
        return new JobCompletion<>(Kind.SUCCEEDED, subject, value, null, diagnostics, List.of(), Duration.ZERO);
    }

    /**
     * Creates cooperative cancellation.
     *
     * @param <T> task value type
     * @param subject unit or job identity
     * @param diagnostics optional completed collector
     * @return cancelled completion
     */
    @NotNull
    static <T> JobCompletion<T> cancelled(@NotNull final String subject,
            @Nullable final Diagnostics diagnostics) {
        return new JobCompletion<>(Kind.CANCELLED, subject, null, null, diagnostics, List.of(), Duration.ZERO);
    }

    /**
     * Creates an unexpected user-code or task failure.
     *
     * @param <T> task value type
     * @param subject unit or job identity
     * @param failure original failure
     * @param diagnostics optional task collector
     * @return internal-error completion
     * @throws NullPointerException if {@code failure} is {@code null}
     */
    @NotNull
    static <T> JobCompletion<T> internalError(@NotNull final String subject,
            @NotNull final Throwable failure,
            @Nullable final Diagnostics diagnostics) {
        return internalError(subject, failure, diagnostics, List.of());
    }

    /**
     * Creates an unexpected failure while retaining compile-task cache-lookup reasons.
     *
     * @param <T> task value type
     * @param subject unit or job identity
     * @param failure original failure
     * @param diagnostics optional task collector
     * @param reasons cache-lookup reasons
     * @return internal-error completion
     * @throws NullPointerException if {@code failure} or {@code reasons} is {@code null}
     */
    @NotNull
    static <T> JobCompletion<T> internalError(@NotNull final String subject,
            @NotNull final Throwable failure,
            @Nullable final Diagnostics diagnostics,
            @NotNull final List<RebuildReason> reasons) {
        return new JobCompletion<>(Kind.INTERNAL_ERROR, subject, null,
                Objects.requireNonNull(failure, "failure"), diagnostics, reasons, Duration.ZERO);
    }

    /**
     * Creates heap-exhaustion completion without a collector.
     *
     * @param <T> task value type
     * @param subject unit or job identity
     * @return out-of-memory completion
     */
    @NotNull
    static <T> JobCompletion<T> outOfMemory(@NotNull final String subject) {
        return outOfMemory(subject, List.of());
    }

    /**
     * Creates heap exhaustion while retaining compile-task cache-lookup reasons.
     *
     * @param <T> task value type
     * @param subject unit or job identity
     * @param reasons cache-lookup reasons
     * @return out-of-memory completion
     * @throws NullPointerException if {@code reasons} is {@code null}
     */
    @NotNull
    static <T> JobCompletion<T> outOfMemory(@NotNull final String subject,
            @NotNull final List<RebuildReason> reasons) {
        return new JobCompletion<>(Kind.OUT_OF_MEMORY, subject, null, null, null, reasons, Duration.ZERO);
    }

    /**
     * Creates stack-exhaustion completion without a collector.
     *
     * @param <T> task value type
     * @param subject unit or job identity
     * @return stack-exhaustion completion
     */
    @NotNull
    static <T> JobCompletion<T> stackExhausted(@NotNull final String subject) {
        return stackExhausted(subject, List.of());
    }

    /**
     * Creates stack exhaustion while retaining compile-task cache-lookup reasons.
     *
     * @param <T> task value type
     * @param subject unit or job identity
     * @param reasons cache-lookup reasons
     * @return stack-exhaustion completion
     * @throws NullPointerException if {@code reasons} is {@code null}
     */
    @NotNull
    static <T> JobCompletion<T> stackExhausted(@NotNull final String subject,
            @NotNull final List<RebuildReason> reasons) {
        return new JobCompletion<>(Kind.STACK_EXHAUSTED, subject, null, null, null, reasons, Duration.ZERO);
    }

    /**
     * Creates a fatal VM completion to rethrow on the joiner.
     *
     * @param <T> task value type
     * @param subject unit or job identity
     * @param failure non-OOM virtual-machine error
     * @return fatal completion
     * @throws NullPointerException if {@code failure} is {@code null}
     */
    @NotNull
    static <T> JobCompletion<T> fatal(@NotNull final String subject,
            @NotNull final VirtualMachineError failure) {
        return new JobCompletion<>(Kind.FATAL, subject, null,
                Objects.requireNonNull(failure, "failure"), null, List.of(), Duration.ZERO);
    }

    /**
     * Returns a copy carrying measured worker duration.
     *
     * @param duration non-negative wall time
     * @return timed completion
     */
    @NotNull
    JobCompletion<T> timed(@NotNull final Duration duration) {
        return new JobCompletion<>(
                this.kind, this.subject, this.value, this.failure, this.diagnostics, this.reasons, duration);
    }

    /**
     * Returns the completion classification.
     *
     * @return classification
     */
    @NotNull
    Kind kind() {
        return this.kind;
    }

    /**
     * Returns the subject used by diagnostics.
     *
     * @return unit wire id or job id
     */
    @NotNull
    String subject() {
        return this.subject;
    }

    /**
     * Returns the successful value when present.
     *
     * @return task value or {@code null}
     */
    @Nullable
    T value() {
        return this.value;
    }

    /**
     * Returns the retained failure when present.
     *
     * @return original failure or {@code null}
     */
    @Nullable
    Throwable failure() {
        return this.failure;
    }

    /**
     * Returns a worker-owned collector safe for joiner-side finish.
     *
     * @return collector or {@code null}
     */
    @Nullable
    Diagnostics diagnostics() {
        return this.diagnostics;
    }

    /**
     * Returns cache-lookup reasons retained for an abnormal compile task.
     *
     * @return immutable cache-lookup reasons, or an empty list for successful, cancelled, and non-compile tasks
     */
    @NotNull
    List<RebuildReason> reasons() {
        return this.reasons;
    }

    /**
     * Returns measured worker wall time.
     *
     * @return non-negative duration
     */
    @NotNull
    Duration duration() {
        return this.duration;
    }

    /**
     * Classifies all task-boundary outcomes.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    enum Kind {
        /**
         * Task returned a value.
         */
        SUCCEEDED,
        /**
         * Cooperative cancellation ended the task.
         */
        CANCELLED,
        /**
         * User code or task infrastructure failed unexpectedly.
         */
        INTERNAL_ERROR,
        /**
         * Heap allocation failed.
         */
        OUT_OF_MEMORY,
        /**
         * Native stack space was exhausted.
         */
        STACK_EXHAUSTED,
        /**
         * Another virtual-machine error must be rethrown.
         */
        FATAL
    }

    /**
     * Registers a collector before invoking user code so failure paths can publish it.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    static final class Holder {

        /**
         * Collector currently owned by the task.
         */
        @Nullable
        private Diagnostics diagnostics;

        /**
         * Cache-lookup reasons known before compiler code begins.
         */
        @NotNull
        private List<RebuildReason> reasons = List.of();

        /**
         * Registers the collector before entering user code.
         *
         * @param diagnostics task collector
         * @throws NullPointerException if {@code diagnostics} is {@code null}
         */
        void diagnostics(@NotNull final Diagnostics diagnostics) {
            this.diagnostics = Objects.requireNonNull(diagnostics, "diagnostics");
        }

        /**
         * Returns the registered collector.
         *
         * @return collector or {@code null}
         */
        @Nullable
        Diagnostics diagnostics() {
            return this.diagnostics;
        }

        /**
         * Registers cache-lookup reasons before compiler code begins.
         *
         * @param reasons immutable or mutable lookup reasons to snapshot
         * @throws NullPointerException if {@code reasons} or an element is {@code null}
         */
        void reasons(@NotNull final List<RebuildReason> reasons) {
            this.reasons = List.copyOf(Objects.requireNonNull(reasons, "reasons"));
        }

        /**
         * Returns cache-lookup reasons retained by the active task.
         *
         * @return immutable reasons
         */
        @NotNull
        List<RebuildReason> reasons() {
            return this.reasons;
        }
    }
}
