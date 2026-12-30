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

import de.splatgames.aether.nodes.diagnostic.Diagnostic;
import de.splatgames.aether.nodes.diagnostic.message.Arg;
import de.splatgames.aether.nodes.driver.DriverCodes;
import de.splatgames.aether.nodes.driver.input.UnitId;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.Objects;

/**
 * Binds build-engine and facade failures to locationless driver diagnostics.
 *
 * <p>The factory is shared by the engine and the driver facade in this module. It is stateless and thread-safe.
 * Throwable details are converted to bounded eager strings before a diagnostic crosses a worker-thread boundary.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@ApiStatus.Internal
public final class BuildDiagnostics {

    /**
     * Prevents construction of the stateless factory.
     */
    private BuildDiagnostics() {
    }

    /**
     * Reports an unexpected compiler or scanner failure.
     *
     * <p>The diagnostic names the subject and the exception class but never the exception's message, which may carry
     * data of the program being compiled. The internal error report named by {@code note} keeps the full failure.
     *
     * @param subject unit wire id or job id
     * @param failure unexpected failure
     * @param note optional report note
     * @return {@code AN0850} bug diagnostic
     * @throws NullPointerException if {@code subject} or {@code failure} is {@code null}
     */
    @NotNull
    public static Diagnostic internalCompilerError(@NotNull final String subject,
            @NotNull final Throwable failure,
            @Nullable final String note) {
        Objects.requireNonNull(subject, "subject");
        Objects.requireNonNull(failure, "failure");
        final Diagnostic.Builder builder = Diagnostic.builder(
                DriverCodes.INTERNAL_COMPILER_ERROR,
                DriverCodes.INTERNAL_COMPILER_ERROR.template().bind(
                        Arg.path("unit", subject),
                        Arg.code("type", failure.getClass().getName())));
        final Diagnostic.Builder completed = note == null ? builder : builder.note(note);
        return completed.build();
    }

    /**
     * Reports an internal error after errors already reached the build collector.
     *
     * @param count number of errors delivered before the internal failure
     * @return {@code AN0851} bug diagnostic
     * @throws IllegalArgumentException if {@code count} is negative
     */
    @NotNull
    public static Diagnostic internalErrorAfterErrors(final long count) {
        if (count < 0L) {
            throw new IllegalArgumentException("count must not be negative: " + count);
        }
        return Diagnostic.builder(
                DriverCodes.INTERNAL_ERROR_AFTER_ERRORS,
                DriverCodes.INTERNAL_ERROR_AFTER_ERRORS.template().bind(
                        Arg.count("count", count, "error", "errors"))).build();
    }

    /**
     * Reports a cache verification mismatch.
     *
     * @param unit first member of the compile group
     * @param detail first deterministic difference
     * @return {@code AN0855} error diagnostic
     * @throws NullPointerException if an argument is {@code null}
     */
    @NotNull
    public static Diagnostic cacheVerificationFailed(@NotNull final UnitId unit, @NotNull final String detail) {
        Objects.requireNonNull(unit, "unit");
        Objects.requireNonNull(detail, "detail");
        return Diagnostic.builder(
                DriverCodes.CACHE_VERIFICATION_FAILED,
                DriverCodes.CACHE_VERIFICATION_FAILED.template().bind(
                        Arg.path("unit", unit.toWire()),
                        Arg.text("detail", detail))).build();
    }

    /**
     * Reports a codec collection whose iteration order is not part of its contract.
     *
     * @param unit unit whose codec wrote the collection
     * @param field most recent field name or {@code <none>}
     * @return {@code AN0857} bug diagnostic
     * @throws NullPointerException if an argument is {@code null}
     */
    @NotNull
    public static Diagnostic unorderedInterfaceCollection(@NotNull final UnitId unit, @NotNull final String field) {
        Objects.requireNonNull(unit, "unit");
        Objects.requireNonNull(field, "field");
        return Diagnostic.builder(
                DriverCodes.UNORDERED_INTERFACE_COLLECTION,
                DriverCodes.UNORDERED_INTERFACE_COLLECTION.template().bind(
                        Arg.path("unit", unit.toWire()),
                        Arg.code("field", field))).build();
    }

    /**
     * Reports an external job whose executor is not configured.
     *
     * @param job planned job id
     * @param executor missing executor name
     * @return {@code AN0858} bug diagnostic
     * @throws NullPointerException if an argument is {@code null}
     */
    @NotNull
    public static Diagnostic unknownJobExecutor(@NotNull final String job, @NotNull final String executor) {
        Objects.requireNonNull(job, "job");
        Objects.requireNonNull(executor, "executor");
        return Diagnostic.builder(
                DriverCodes.UNKNOWN_JOB_EXECUTOR,
                DriverCodes.UNKNOWN_JOB_EXECUTOR.template().bind(
                        Arg.code("job", job),
                        Arg.code("executor", executor))).build();
    }

    /**
     * Reports a package or external job failure.
     *
     * @param job job id
     * @param detail deterministic failure detail
     * @return {@code AN0859} error diagnostic
     * @throws NullPointerException if an argument is {@code null}
     */
    @NotNull
    public static Diagnostic jobFailed(@NotNull final String job, @NotNull final String detail) {
        Objects.requireNonNull(job, "job");
        Objects.requireNonNull(detail, "detail");
        return Diagnostic.builder(
                DriverCodes.JOB_FAILED,
                DriverCodes.JOB_FAILED.template().bind(
                        Arg.code("job", job),
                        Arg.text("detail", detail))).build();
    }

    /**
     * Reports cooperative build cancellation.
     *
     * @return {@code AN0860} error diagnostic
     */
    @NotNull
    public static Diagnostic compilationCancelled() {
        return Diagnostic.builder(
                DriverCodes.COMPILATION_CANCELLED,
                DriverCodes.COMPILATION_CANCELLED.template().bind()).build();
    }

    /**
     * Reports heap exhaustion in a compiler job.
     *
     * @param subject unit wire id or job id
     * @return {@code AN0861} error diagnostic
     * @throws NullPointerException if {@code subject} is {@code null}
     */
    @NotNull
    public static Diagnostic outOfMemory(@NotNull final String subject) {
        Objects.requireNonNull(subject, "subject");
        return Diagnostic.builder(
                DriverCodes.OUT_OF_MEMORY,
                DriverCodes.OUT_OF_MEMORY.template().bind(Arg.path("unit", subject))).build();
    }

    /**
     * Reports native stack exhaustion in a compiler job.
     *
     * @param subject unit wire id or job id
     * @return {@code AN0862} error diagnostic
     * @throws NullPointerException if {@code subject} is {@code null}
     */
    @NotNull
    public static Diagnostic stackExhausted(@NotNull final String subject) {
        Objects.requireNonNull(subject, "subject");
        return Diagnostic.builder(
                DriverCodes.STACK_EXHAUSTED,
                DriverCodes.STACK_EXHAUSTED.template().bind(Arg.path("unit", subject))).build();
    }
}
