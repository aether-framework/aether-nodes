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

package de.splatgames.aether.nodes.driver;

import de.splatgames.aether.nodes.diagnostic.Diagnostic;
import de.splatgames.aether.nodes.diagnostic.message.Arg;
import de.splatgames.aether.nodes.driver.report.ReportCodes;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.time.Duration;
import java.util.Objects;

/**
 * Binds facade failures to locationless driver and report diagnostics.
 *
 * <p>The stateless factory keeps message arguments eager and deterministic before diagnostics enter the root collector.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class FacadeDiagnostics {

    /**
     * Prevents construction of the stateless factory.
     */
    private FacadeDiagnostics() {
    }

    /**
     * Reports an invocation that supplied or discovered no inputs.
     *
     * @return {@code AN0811} usage diagnostic
     */
    @NotNull
    static Diagnostic noInputFiles() {
        return Diagnostic.builder(
                DriverCodes.NO_INPUT_FILES,
                DriverCodes.NO_INPUT_FILES.template().bind()).build();
    }

    /**
     * Reports an operand that cannot form or identify an input path.
     *
     * <p>The binding intentionally matches {@code input.InputDiagnostics.notFound}; both factories serve package-local
     * callers and must retain the same message arguments.
     *
     * @param path original operand text
     * @return {@code AN0820} usage diagnostic
     * @throws NullPointerException if {@code path} is {@code null}
     */
    @NotNull
    static Diagnostic inputNotFound(@NotNull final String path) {
        Objects.requireNonNull(path, "path");
        return Diagnostic.builder(
                DriverCodes.INPUT_NOT_FOUND,
                DriverCodes.INPUT_NOT_FOUND.template().bind(Arg.path("path", path))).build();
    }

    /**
     * Reports a requested output destination that cannot be written.
     *
     * @param path destination display text
     * @param reason deterministic I/O reason
     * @return {@code AN0835} environment diagnostic
     * @throws NullPointerException if an argument is {@code null}
     */
    @NotNull
    static Diagnostic unwritableOutput(@NotNull final String path, @NotNull final String reason) {
        Objects.requireNonNull(path, "path");
        Objects.requireNonNull(reason, "reason");
        return Diagnostic.builder(
                DriverCodes.UNWRITABLE_OUTPUT,
                DriverCodes.UNWRITABLE_OUTPUT.template().bind(
                        Arg.path("path", path),
                        Arg.text("reason", reason))).build();
    }

    /**
     * Reports an unexpected facade failure outside a compile job.
     *
     * <p>The diagnostic names the phase and the exception class but never the exception's message: the message of an
     * unexpected failure may carry data of the program being compiled, and diagnostics reach terminals and logs. The
     * internal error report named by {@code note} keeps the full failure.
     *
     * @param phase fixed driver phase name
     * @param failure unexpected failure
     * @param note optional internal-error report note
     * @return {@code AN0852} bug diagnostic
     * @throws NullPointerException if {@code phase} or {@code failure} is {@code null}
     */
    @NotNull
    static Diagnostic internalDriverError(@NotNull final String phase,
            @NotNull final Throwable failure,
            @Nullable final String note) {
        Objects.requireNonNull(phase, "phase");
        Objects.requireNonNull(failure, "failure");
        final Diagnostic.Builder builder = Diagnostic.builder(
                DriverCodes.INTERNAL_DRIVER_ERROR,
                DriverCodes.INTERNAL_DRIVER_ERROR.template().bind(
                        Arg.text("phase", phase),
                        Arg.code("type", failure.getClass().getName())));
        return (note == null ? builder : builder.note(note)).build();
    }

    /**
     * Reports that platform file watching failed and polling will be used instead.
     *
     * @param reason deterministic I/O reason
     * @param pollInterval configured polling interval
     * @return {@code AN0870} warning diagnostic
     * @throws NullPointerException if an argument is {@code null}
     */
    @NotNull
    static Diagnostic watchUnavailable(@NotNull final String reason, @NotNull final Duration pollInterval) {
        Objects.requireNonNull(reason, "reason");
        Objects.requireNonNull(pollInterval, "pollInterval");
        return Diagnostic.builder(
                DriverCodes.WATCH_UNAVAILABLE,
                DriverCodes.WATCH_UNAVAILABLE.template().bind(
                        Arg.text("reason", reason),
                        Arg.text("interval", interval(pollInterval)))).build();
    }

    /**
     * Reports that lost file events require a complete input rescan.
     *
     * @return {@code AN0871} information diagnostic
     */
    @NotNull
    static Diagnostic watchOverflow() {
        return Diagnostic.builder(
                DriverCodes.WATCH_OVERFLOW,
                DriverCodes.WATCH_OVERFLOW.template().bind()).build();
    }

    /**
     * Formats a positive watch interval, rounding any partial millisecond upward.
     *
     * @param duration duration no greater than one hour
     * @return seconds when the rounded value is a whole second, otherwise milliseconds
     * @throws NullPointerException if {@code duration} is {@code null}
     */
    @NotNull
    static String interval(@NotNull final Duration duration) {
        Objects.requireNonNull(duration, "duration");
        final long floorMillis = duration.toMillis();
        final long roundedMillis = duration.equals(Duration.ofMillis(floorMillis))
                ? floorMillis
                : floorMillis + 1L;
        if (roundedMillis % 1_000L == 0L) {
            return roundedMillis / 1_000L + " s";
        }
        return roundedMillis + " ms";
    }

    /**
     * Reports a diagnostics destination that could not be opened or completed.
     *
     * @param path destination display text
     * @param reason deterministic I/O reason
     * @return {@code AN0890} environment diagnostic
     * @throws NullPointerException if an argument is {@code null}
     */
    @NotNull
    static Diagnostic diagnosticOutputFailed(@NotNull final String path, @NotNull final String reason) {
        Objects.requireNonNull(path, "path");
        Objects.requireNonNull(reason, "reason");
        return Diagnostic.builder(
                ReportCodes.DIAGNOSTIC_OUTPUT_FAILED,
                ReportCodes.DIAGNOSTIC_OUTPUT_FAILED.template().bind(
                        Arg.path("path", path),
                        Arg.text("reason", reason))).build();
    }

    /**
     * Reports a lint selector that names no code, lint or group.
     *
     * @param selector rejected selector
     * @return {@code AN0893} usage diagnostic
     * @throws NullPointerException if {@code selector} is {@code null}
     */
    @NotNull
    static Diagnostic unknownLint(@NotNull final String selector) {
        Objects.requireNonNull(selector, "selector");
        return Diagnostic.builder(
                ReportCodes.UNKNOWN_LINT,
                ReportCodes.UNKNOWN_LINT.template().bind(Arg.code("name", selector))).build();
    }

    /**
     * Reports an attempt to lower a selector related to an earlier forbidden selector.
     *
     * @param selector requested selector
     * @param level requested lower-case level name
     * @return {@code AN0894} usage diagnostic
     * @throws NullPointerException if an argument is {@code null}
     */
    @NotNull
    static Diagnostic forbiddenLintLevel(@NotNull final String selector, @NotNull final String level) {
        Objects.requireNonNull(selector, "selector");
        Objects.requireNonNull(level, "level");
        return Diagnostic.builder(
                ReportCodes.FORBIDDEN_LINT_LEVEL,
                ReportCodes.FORBIDDEN_LINT_LEVEL.template().bind(
                        Arg.code("name", selector),
                        Arg.code("level", level))).build();
    }
}
