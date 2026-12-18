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

package de.splatgames.aether.nodes.process.toolchain;

import de.splatgames.aether.nodes.diagnostic.Diagnostic;
import de.splatgames.aether.nodes.diagnostic.Severity;
import de.splatgames.aether.nodes.diagnostic.message.Arg;
import de.splatgames.aether.nodes.diagnostic.message.Message;
import de.splatgames.aether.nodes.process.exec.ExecOutcome;
import de.splatgames.aether.nodes.process.exec.ExecResult;
import de.splatgames.aether.nodes.process.exec.StartFailure;
import de.splatgames.aether.nodes.process.internal.OsFamily;
import de.splatgames.aether.nodes.process.toolchain.diagnostic.ParsedToolOutput;
import de.splatgames.aether.nodes.process.toolchain.diagnostic.ToolDiagnostic;
import de.splatgames.aether.nodes.process.toolchain.diagnostic.ToolLocation;
import de.splatgames.aether.nodes.process.toolchain.diagnostic.ToolSeverity;
import de.splatgames.aether.nodes.source.Span;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/**
 * Converts parsed tool output and settled execution state into one {@link ToolResult} variant.
 *
 * <p>The conversion is deterministic and process-free. Preservation is delegated to {@link InputPreservation} only for
 * crash results and failed generated-code runs. User-supplied parser, mapper, and demangler exceptions are deliberately
 * allowed to propagate to the invocation boundary.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class ResultDiagnostics {

    /**
     * Maximum tool message length retained in a diagnostic headline.
     */
    private static final int MAX_MESSAGE = 2_048;

    /**
     * Maximum flattened child notes retained per converted diagnostic.
     */
    private static final int MAX_CHILD_NOTES = 16;

    /**
     * Maximum stderr lines included in a note.
     */
    private static final int MAX_STDERR_LINES = 16;

    /**
     * Maximum complete stderr note length.
     */
    private static final int MAX_STDERR_NOTE = 2_048;

    /**
     * Prevents construction of the static utility.
     */
    private ResultDiagnostics() {
    }

    /**
     * Classifies one settled execution using explicit host semantics.
     *
     * @param invocation immutable invocation contract
     * @param exec settled process result
     * @param os host signal semantics
     * @param preservationDirectory caller-owned preservation parent, or {@code null}
     * @return immutable tool result
     * @throws NullPointerException if a required argument is {@code null}
     */
    @NotNull
    static ToolResult classify(@NotNull final Invocation invocation,
            @NotNull final ExecResult exec,
            @NotNull final OsFamily os,
            @Nullable final Path preservationDirectory) {
        Objects.requireNonNull(invocation, "invocation");
        Objects.requireNonNull(exec, "exec");
        Objects.requireNonNull(os, "os");
        if (exec.outcome() instanceof ExecOutcome.FailedToStart failed) {
            if (failed.reason() == StartFailure.PROGRAM_NOT_FOUND
                    || failed.reason() == StartFailure.NOT_EXECUTABLE) {
                return unavailable(invocation, failed);
            }
            final List<Diagnostic> diagnostics = new ArrayList<>(exec.diagnostics());
            return new ToolResult.Failed(
                    preserveFailed(invocation, exec, diagnostics, preservationDirectory), exec);
        }
        if (!(exec.outcome() instanceof ExecOutcome.Exited exited)) {
            final List<Diagnostic> diagnostics = new ArrayList<>(exec.diagnostics());
            return new ToolResult.Failed(
                    preserveFailed(invocation, exec, diagnostics, preservationDirectory), exec);
        }

        final ParsedToolOutput parsed = invocation.parser().parse(exec.stderr().utf8(), null);
        final ToolDiagnostic ice = firstIce(parsed.diagnostics());
        final int signal = !os.isWindows() && exited.code() >= 129 && exited.code() <= 192
                ? exited.code() - 128
                : 0;
        if (exited.code() != 0 && (ice != null || signal != 0)) {
            final InputPreservation.Preservation preservation = preserve(
                    preservationDirectory, invocation, exec);
            return crashed(invocation, exec, ice, signal, preservation, preservationDirectory);
        }

        final List<Diagnostic> converted = convert(invocation, parsed.diagnostics());
        if (exited.code() == 0) {
            boolean missingOutput = false;
            for (final Path output : invocation.outputs()) {
                if (!Files.exists(output)) {
                    missingOutput = true;
                    final String message = toolName(invocation)
                            + " exited successfully without producing " + output;
                    converted.add(Diagnostic.builder(Severity.ERROR, Message.text(message)).build());
                }
            }
            if (!missingOutput) {
                return new ToolResult.Succeeded(invocation.outputs(), converted, exec);
            }
            final List<Diagnostic> preserved = preserveFailed(
                    invocation, exec, converted, preservationDirectory);
            return new ToolResult.Failed(preserved, exec);
        }

        if (parsed.unparsedLines() > 0) {
            Diagnostic.Builder builder = Diagnostic.builder(
                    ToolchainCodes.UNPARSED_OUTPUT,
                    ToolchainCodes.UNPARSED_OUTPUT.template().bind(
                            Arg.count("count", parsed.unparsedLines(), "line", "lines"),
                            Arg.code("tool", toolName(invocation))));
            final String stderr = stderrNote(exec);
            if (!stderr.isEmpty()) {
                builder = builder.note(stderr);
            }
            converted.add(builder.build());
        }
        if (converted.stream().noneMatch(diagnostic -> diagnostic.severity().isError())) {
            converted.addAll(exec.diagnostics());
        }
        final List<Diagnostic> preserved = preserveFailed(
                invocation, exec, converted, preservationDirectory);
        return new ToolResult.Failed(preserved, exec);
    }

    /**
     * Builds a vanished-installation result with one explanatory note.
     *
     * @param invocation source invocation
     * @param failed start failure
     * @return unavailable result
     */
    @NotNull
    private static ToolResult.Unavailable unavailable(@NotNull final Invocation invocation,
            @NotNull final ExecOutcome.FailedToStart failed) {
        final String executable = invocation.tool().executable().toString();
        final Diagnostic diagnostic = Diagnostic.builder(
                        ToolchainCodes.TOOL_UNAVAILABLE,
                        ToolchainCodes.TOOL_UNAVAILABLE.template().bind(
                                Arg.code("tool", invocation.tool().kind().programName())))
                .note(executable + " could not be started: " + failed.detail())
                .help("install it, put it on PATH, or configure its location")
                .build();
        return new ToolResult.Unavailable(List.of(diagnostic), invocation.tool().kind());
    }

    /**
     * Builds a crash result that intentionally drops all non-crash parsed diagnostics.
     *
     * <p>The stderr-tail algorithm has the same line and character limits as
     * {@code process.exec.ExecDiagnostics.stderrNote}; the copy stays package-local to preserve module boundaries.
     *
     * @param invocation source invocation
     * @param exec settled execution
     * @param ice first parsed internal-error message, or {@code null}
     * @param signal POSIX signal guess, or zero
     * @param preservation preservation outcome
     * @param preservationDirectory configured parent, or {@code null}
     * @return crash result headed by {@code AN0789}
     */
    @NotNull
    private static ToolResult.Crashed crashed(@NotNull final Invocation invocation,
            @NotNull final ExecResult exec,
            @Nullable final ToolDiagnostic ice,
            final int signal,
            @NotNull final InputPreservation.Preservation preservation,
            @Nullable final Path preservationDirectory) {
        final String detail = ice == null
                ? "terminated by signal " + signal
                : truncate(ice.message(), MAX_MESSAGE);
        Diagnostic.Builder builder = Diagnostic.builder(
                ToolchainCodes.TOOL_CRASHED,
                ToolchainCodes.TOOL_CRASHED.template().bind(
                        Arg.code("tool", toolName(invocation)),
                        Arg.text("detail", detail)));
        final String stderr = stderrNote(exec);
        if (!stderr.isEmpty()) {
            builder = builder.note(stderr);
        }
        builder = appendPreservationNote(builder, preservation, preservationDirectory);
        return new ToolResult.Crashed(List.of(builder.build()), exec, preservation.path());
    }

    /**
     * Converts parsed top-level diagnostics in tool order.
     *
     * @param invocation conversion policy
     * @param parsed parsed top-level values
     * @return mutable converted sequence
     */
    @NotNull
    private static List<Diagnostic> convert(@NotNull final Invocation invocation,
            @NotNull final List<ToolDiagnostic> parsed) {
        final List<Diagnostic> diagnostics = new ArrayList<>();
        boolean hasLinkerDetail = false;
        for (final ToolDiagnostic toolDiagnostic : parsed) {
            if (hasLinkerDetail && isLinkerSummary(toolDiagnostic.message())) {
                continue;
            }
            final Diagnostic converted = convertOne(invocation, toolDiagnostic);
            if (converted != null) {
                diagnostics.add(converted);
            }
            hasLinkerDetail = isLinkerDetail(toolDiagnostic);
        }
        return diagnostics;
    }

    /**
     * Reports whether a parsed error supplies the cause for a following linker-driver summary.
     *
     * @param diagnostic parsed top-level tool diagnostic
     * @return {@code true} when the diagnostic identifies an undefined symbol or missing library
     */
    private static boolean isLinkerDetail(@NotNull final ToolDiagnostic diagnostic) {
        return diagnostic.severity().isFailure()
                && (diagnostic.undefinedSymbol() != null || isLinkerConfiguration(diagnostic.message()));
    }

    /**
     * Reports whether a linker message describes a caller-visible link configuration failure or a driver summary.
     *
     * <p>Generated source is not responsible for an unavailable library or for the driver's restatement of a preceding
     * linker failure. Those messages remain codeless errors so callers do not mistake their configuration for a backend
     * defect.
     *
     * @param message unmodified linker message
     * @return {@code true} when the message is a configuration failure or a driver summary
     */
    private static boolean isLinkerUserError(@NotNull final String message) {
        return isLinkerConfiguration(message) || isLinkerSummary(message);
    }

    /**
     * Reports whether a message names a missing linker library.
     *
     * @param message unmodified linker message
     * @return {@code true} when the linker could not locate a requested library
     */
    private static boolean isLinkerConfiguration(@NotNull final String message) {
        return message.startsWith("cannot find -l") || message.startsWith("unable to find library ");
    }

    /**
     * Reports whether a message merely restates that the compiler driver's link command failed.
     *
     * @param message unmodified driver message
     * @return {@code true} when the message has a recognised GNU or clang driver-summary shape
     */
    private static boolean isLinkerSummary(@NotNull final String message) {
        return message.startsWith("ld returned ") && message.endsWith(" exit status")
                || message.startsWith("linker command failed with exit code ");
    }

    /**
     * Converts one top-level tool diagnostic and flattens its note descendants.
     *
     * @param invocation conversion policy
     * @param diagnostic parsed value
     * @return framework diagnostic, or {@code null} for generated top-level notes and internal-error markers
     * @throws IllegalStateException if an internal-error marker reaches the severity conversion
     */
    @Nullable
    private static Diagnostic convertOne(@NotNull final Invocation invocation,
            @NotNull final ToolDiagnostic diagnostic) {
        if (diagnostic.severity() == ToolSeverity.ICE
                || diagnostic.severity() == ToolSeverity.NOTE && invocation.generatedCode()) {
            return null;
        }
        final String tool = toolName(invocation);
        final String message = truncate(diagnostic.message(), MAX_MESSAGE);
        final String undefined = diagnostic.severity().isFailure() ? diagnostic.undefinedSymbol() : null;
        final boolean linker = undefined != null || isLinkerUserError(diagnostic.message());
        Diagnostic.Builder builder;
        if (undefined != null) {
            final String mapped = invocation.demangler().apply(undefined);
            final boolean changed = mapped != null && !mapped.isEmpty() && !mapped.equals(undefined);
            final String symbol = truncate(changed ? mapped : undefined, MAX_MESSAGE);
            Diagnostic.Builder symbolBuilder = Diagnostic.builder(
                    ToolchainCodes.UNDEFINED_SYMBOL,
                    ToolchainCodes.UNDEFINED_SYMBOL.template().bind(Arg.symbol("symbol", symbol)));
            if (changed) {
                symbolBuilder = symbolBuilder.note(truncate("linker symbol: " + undefined, MAX_MESSAGE));
            }
            builder = symbolBuilder;
        } else {
            builder = switch (diagnostic.severity()) {
                case FATAL, ERROR -> invocation.generatedCode() && !linker
                        ? Diagnostic.builder(
                                ToolchainCodes.GENERATED_CODE_REJECTED,
                                ToolchainCodes.GENERATED_CODE_REJECTED.template().bind(
                                        Arg.code("tool", tool), Arg.text("message", message)))
                        : Diagnostic.builder(Severity.ERROR, Message.text(tool + ": " + message));
                case WARNING -> invocation.generatedCode()
                        ? Diagnostic.builder(
                                ToolchainCodes.GENERATED_CODE_WARNING,
                                ToolchainCodes.GENERATED_CODE_WARNING.template().bind(
                                        Arg.code("tool", tool), Arg.text("message", message)))
                        : Diagnostic.builder(Severity.WARNING, Message.text(tool + ": " + message));
                case NOTE -> Diagnostic.builder(Severity.INFO, Message.text(tool + ": " + message));
                case ICE -> throw new IllegalStateException("internal-error diagnostics are handled before conversion");
            };
        }
        if (!linker) {
            builder = appendLocation(builder, invocation, diagnostic.location(), invocation.generatedCode());
        }
        if (diagnostic.option() != null) {
            builder = builder.note(truncate("tool option: " + diagnostic.option(), MAX_MESSAGE));
        }
        builder = appendChildren(builder, invocation, diagnostic.children());
        return builder.build();
    }

    /**
     * Appends a primary mapped span or an unlocated tool-position note.
     *
     * @param builder target builder
     * @param invocation source-mapping policy
     * @param location optional parsed location
     * @param generated whether label and note text identify generated code
     * @return the target builder after mutation
     */
    @NotNull
    private static Diagnostic.Builder appendLocation(@NotNull final Diagnostic.Builder builder,
            @NotNull final Invocation invocation,
            @Nullable final ToolLocation location,
            final boolean generated) {
        if (location == null) {
            return builder;
        }
        final Span span = invocation.mapper().map(location);
        if (span != null) {
            return builder.primary(span, generated ? "generated from here" : null);
        }
        return builder.note(truncate(
                "at " + location + (generated ? " of the generated code" : ""), MAX_MESSAGE));
    }

    /**
     * Flattens descendant messages depth-first with a fixed visible-note cap.
     *
     * @param builder target builder
     * @param invocation source-mapping policy
     * @param children direct parsed children
     * @return the target builder after mutation
     */
    @NotNull
    private static Diagnostic.Builder appendChildren(@NotNull final Diagnostic.Builder builder,
            @NotNull final Invocation invocation,
            @NotNull final List<ToolDiagnostic> children) {
        Diagnostic.Builder current = builder;
        final ArrayDeque<ToolDiagnostic> pending = new ArrayDeque<>();
        for (int index = children.size() - 1; index >= 0; index--) {
            pending.addLast(children.get(index));
        }
        int total = 0;
        int shown = 0;
        while (!pending.isEmpty()) {
            final ToolDiagnostic child = pending.removeLast();
            total++;
            if (shown < MAX_CHILD_NOTES) {
                current = appendChild(current, invocation, child);
                shown++;
            }
            final List<ToolDiagnostic> nested = child.children();
            for (int index = nested.size() - 1; index >= 0; index--) {
                pending.addLast(nested.get(index));
            }
        }
        if (total > shown) {
            current = current.note("and " + (total - shown) + " more");
        }
        return current;
    }

    /**
     * Appends one child as a located or locationless note.
     *
     * @param builder target builder
     * @param invocation source-mapping policy
     * @param child parsed child
     * @return the target builder after mutation
     */
    @NotNull
    private static Diagnostic.Builder appendChild(@NotNull final Diagnostic.Builder builder,
            @NotNull final Invocation invocation,
            @NotNull final ToolDiagnostic child) {
        final String message = truncate(child.message(), MAX_MESSAGE);
        final ToolLocation location = child.location();
        if (location == null) {
            return builder.note(message);
        }
        final Span span = invocation.mapper().map(location);
        if (span != null) {
            return builder.note(span, message);
        }
        return builder.note(truncate(message + " (at " + location + ')', MAX_MESSAGE));
    }

    /**
     * Preserves inputs for a failed generated-code run and annotates the first generated-code error.
     *
     * @param invocation source invocation
     * @param exec settled execution
     * @param diagnostics mutable failure diagnostics
     * @param directory preservation parent, or {@code null}
     * @return the same list or a list with one replaced annotated diagnostic
     */
    @NotNull
    private static List<Diagnostic> preserveFailed(@NotNull final Invocation invocation,
            @NotNull final ExecResult exec,
            @NotNull final List<Diagnostic> diagnostics,
            @Nullable final Path directory) {
        if (!invocation.generatedCode() || directory == null) {
            return diagnostics;
        }
        final InputPreservation.Preservation preservation = preserve(directory, invocation, exec);
        if (diagnostics.isEmpty()) {
            return diagnostics;
        }
        int target = 0;
        for (int index = 0; index < diagnostics.size(); index++) {
            if (diagnostics.get(index).code() == ToolchainCodes.GENERATED_CODE_REJECTED) {
                target = index;
                break;
            }
        }
        Diagnostic.Builder builder = diagnostics.get(target).toBuilder();
        builder = appendPreservationNote(builder, preservation, directory);
        diagnostics.set(target, builder.build());
        return diagnostics;
    }

    /**
     * Runs bounded preservation when configured.
     *
     * @param directory preservation parent, or {@code null}
     * @param invocation source invocation
     * @param exec settled result
     * @return no-op or completed preservation status
     */
    @NotNull
    private static InputPreservation.Preservation preserve(@Nullable final Path directory,
            @NotNull final Invocation invocation,
            @NotNull final ExecResult exec) {
        return directory == null
                ? new InputPreservation.Preservation(null, false)
                : InputPreservation.preserve(directory, invocation, exec, invocation.arguments());
    }

    /**
     * Appends the stable success or failure preservation note.
     *
     * @param builder target diagnostic builder
     * @param preservation preservation status
     * @param directory configured parent, or {@code null}
     * @return the target builder after mutation
     */
    @NotNull
    private static Diagnostic.Builder appendPreservationNote(@NotNull final Diagnostic.Builder builder,
            @NotNull final InputPreservation.Preservation preservation,
            @Nullable final Path directory) {
        if (preservation.path() != null) {
            return builder.note("inputs preserved at " + preservation.path());
        }
        if (preservation.failed() && directory != null) {
            return builder.note("inputs could not be preserved in " + directory);
        }
        return builder;
    }

    /**
     * Finds the first top-level tool-reported internal error.
     *
     * @param diagnostics parsed top-level diagnostics
     * @return first internal-error value, or {@code null}
     */
    @Nullable
    private static ToolDiagnostic firstIce(@NotNull final List<ToolDiagnostic> diagnostics) {
        for (final ToolDiagnostic diagnostic : diagnostics) {
            if (diagnostic.severity() == ToolSeverity.ICE) {
                return diagnostic;
            }
        }
        return null;
    }

    /**
     * Keeps the last sixteen decoded stderr lines in a 2,048-unit note.
     *
     * <p>{@code process.exec.ExecDiagnostics.stderrNote} uses the same limits and boundary-safe shape for
     * execution-level failures; the copy remains local because that helper is package-private.
     *
     * @param exec settled execution
     * @return empty text for empty stderr, otherwise a bounded note
     */
    @NotNull
    private static String stderrNote(@NotNull final ExecResult exec) {
        if (exec.stderr().totalBytes() == 0) {
            return "";
        }
        final List<String> lines = exec.stderr().utf8().lines().toList();
        final int first = Math.max(0, lines.size() - MAX_STDERR_LINES);
        final String body = String.join("\n", lines.subList(first, lines.size()));
        final String prefix = "stderr ended with:\n";
        final int allowed = MAX_STDERR_NOTE - prefix.length();
        int start = Math.max(0, body.length() - allowed);
        if (start > 0 && Character.isLowSurrogate(body.charAt(start))
                && Character.isHighSurrogate(body.charAt(start - 1))) {
            start++;
        }
        return prefix + body.substring(start);
    }

    /**
     * Returns the invoked executable's file name for diagnostic text.
     *
     * @param invocation source invocation
     * @return file name or complete executable text
     */
    @NotNull
    private static String toolName(@NotNull final Invocation invocation) {
        final Path fileName = invocation.tool().executable().getFileName();
        return fileName == null ? invocation.tool().executable().toString() : fileName.toString();
    }

    /**
     * Cuts tool text without leaving half a surrogate pair at the boundary.
     *
     * @param text tool-controlled text
     * @param maximum maximum complete length including ellipsis
     * @return unchanged text or a bounded prefix ending in three dots
     */
    @NotNull
    private static String truncate(@NotNull final String text, final int maximum) {
        if (text.length() <= maximum) {
            return text;
        }
        int end = maximum - 3;
        if (Character.isHighSurrogate(text.charAt(end - 1)) && Character.isLowSurrogate(text.charAt(end))) {
            end--;
        }
        return text.substring(0, end) + "...";
    }
}
