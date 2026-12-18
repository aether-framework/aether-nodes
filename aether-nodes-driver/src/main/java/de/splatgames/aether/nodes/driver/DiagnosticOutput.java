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
import de.splatgames.aether.nodes.diagnostic.DiagnosticList;
import de.splatgames.aether.nodes.diagnostic.Severity;
import de.splatgames.aether.nodes.diagnostic.render.ColorMode;
import de.splatgames.aether.nodes.diagnostic.render.HumanRenderer;
import de.splatgames.aether.nodes.diagnostic.render.RawRenderer;
import de.splatgames.aether.nodes.diagnostic.render.ShortRenderer;
import de.splatgames.aether.nodes.diagnostic.report.DiagnosticSink;
import de.splatgames.aether.nodes.diagnostic.report.Diagnostics;
import de.splatgames.aether.nodes.driver.cli.ParsedOptions;
import de.splatgames.aether.nodes.driver.cli.StandardOptions;
import de.splatgames.aether.nodes.driver.report.BuildEventWriter;
import de.splatgames.aether.nodes.driver.report.DiagnosticFormat;
import de.splatgames.aether.nodes.driver.report.JsonLinesDiagnosticWriter;
import de.splatgames.aether.nodes.driver.report.SarifLogWriter;
import de.splatgames.aether.nodes.driver.report.SarifOptions;
import de.splatgames.aether.nodes.driver.report.ToolDescriptor;
import de.splatgames.aether.nodes.driver.report.UnitNumbering;
import de.splatgames.aether.nodes.source.SourceMap;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.io.IOException;
import java.io.Writer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;

/**
 * Owns one run's diagnostic format, destination, renderer and machine-readable epilogue.
 *
 * <p>Every format writes through one {@link DestinationWriter}, so checked destination failures are sticky and never
 * escape into the build engine. Opening a requested file may fall back to deterministic human rendering on standard
 * error; the opening failure remains available to the run for {@code AN0890}.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class DiagnosticOutput implements AutoCloseable {

    /**
     * Stores the effective format after any destination-opening fallback.
     */
    @NotNull
    private final DiagnosticFormat format;

    /**
     * Stores the never-throwing destination shared by all writers.
     */
    @NotNull
    private final DestinationWriter writer;

    /**
     * Stores the effective sink wrapped with delivered-BUG tracking.
     */
    @NotNull
    private final DiagnosticSink sink;

    /**
     * Stores the optional human renderer for per-diagnostic output and its footer.
     */
    @Nullable
    private final HumanRenderer human;

    /**
     * Stores the optional JSON Lines diagnostic writer.
     */
    @Nullable
    private final JsonLinesDiagnosticWriter json;

    /**
     * Stores optional JSON build-event output on the same destination.
     */
    @Nullable
    private final BuildEventWriter events;

    /**
     * Stores the optional SARIF document writer.
     */
    @Nullable
    private final SarifLogWriter sarif;

    /**
     * Stores a failure to open the requested diagnostics file.
     */
    @Nullable
    private final IOException openFailure;

    /**
     * Stores the originally requested file display text for an opening failure.
     */
    @Nullable
    private final String openFailureDisplay;

    /**
     * Records whether the effective destination is an owned file.
     */
    private final boolean fileDestination;

    /**
     * Records whether an effective BUG diagnostic reached the sink.
     */
    private boolean bugDelivered;

    /**
     * Records epilogue completion.
     */
    private boolean finished;

    /**
     * Stores one fully assembled output pipeline.
     *
     * @param format effective format
     * @param writer shared destination
     * @param delegate format-specific sink
     * @param human optional human renderer
     * @param json optional JSON Lines writer
     * @param events optional event writer
     * @param sarif optional SARIF writer
     * @param openFailure optional opening failure
     * @param openFailureDisplay optional requested path
     * @param fileDestination whether the effective writer owns a file
     */
    private DiagnosticOutput(@NotNull final DiagnosticFormat format,
            @NotNull final DestinationWriter writer,
            @NotNull final DiagnosticSink delegate,
            @Nullable final HumanRenderer human,
            @Nullable final JsonLinesDiagnosticWriter json,
            @Nullable final BuildEventWriter events,
            @Nullable final SarifLogWriter sarif,
            @Nullable final IOException openFailure,
            @Nullable final String openFailureDisplay,
            final boolean fileDestination) {
        this.format = format;
        this.writer = writer;
        this.human = human;
        this.json = json;
        this.events = events;
        this.sarif = sarif;
        this.openFailure = openFailure;
        this.openFailureDisplay = openFailureDisplay;
        this.fileDestination = fileDestination;
        this.sink = diagnostic -> {
            if (diagnostic.severity() == Severity.BUG) {
                this.bugDelivered = true;
            }
            delegate.accept(diagnostic);
        };
    }

    /**
     * Opens the requested destination and assembles the selected format without propagating an opening failure.
     *
     * @param options successfully parsed or partial options
     * @param invocation invocation streams and working directory
     * @param sources run-local source lineage
     * @param identity compiler identity used by renderers
     * @return open diagnostic output, possibly carrying a file-opening failure
     * @throws NullPointerException if an argument is {@code null}
     */
    @NotNull
    static DiagnosticOutput open(@NotNull final ParsedOptions options,
            @NotNull final DriverInvocation invocation,
            @NotNull final SourceMap sources,
            @NotNull final CompilerIdentity identity) {
        Objects.requireNonNull(options, "options");
        Objects.requireNonNull(invocation, "invocation");
        Objects.requireNonNull(sources, "sources");
        Objects.requireNonNull(identity, "identity");
        final DiagnosticFormat format = options.optionSet().contains(StandardOptions.DIAGNOSTIC_FORMAT)
                ? options.get(StandardOptions.DIAGNOSTIC_FORMAT)
                : DiagnosticFormat.HUMAN;
        final Path configured = options.optionSet().contains(StandardOptions.DIAGNOSTICS_OUTPUT)
                ? options.find(StandardOptions.DIAGNOSTICS_OUTPUT)
                : null;
        if (configured == null) {
            final DestinationWriter writer = DestinationWriter.appendable(
                    invocation.stderr(), "standard error");
            return createFormat(
                    format, writer, options, invocation, sources, identity, null, null, false);
        }
        final String display = configured.toString();
        final Path resolved = configured.isAbsolute()
                ? configured.normalize()
                : invocation.workingDirectory().resolve(configured).normalize();
        try {
            final Writer file = Files.newBufferedWriter(resolved, StandardCharsets.UTF_8);
            final DestinationWriter writer = DestinationWriter.owned(file, display);
            return createFormat(
                    format, writer, options, invocation, sources, identity, null, null, true);
        } catch (final IOException exception) {
            return fallback(options, invocation, sources, identity, exception, display);
        } catch (final RuntimeException exception) {
            return fallback(
                    options,
                    invocation,
                    sources,
                    identity,
                    new IOException(exception.toString(), exception),
                    display);
        }
    }

    /**
     * Creates deterministic human output on standard error after file opening fails.
     *
     * @param options parsed options
     * @param invocation invocation streams and working directory
     * @param sources run-local source lineage
     * @param identity compiler identity
     * @param failure opening failure
     * @param display originally requested destination text
     * @return human fallback carrying the opening failure
     */
    @NotNull
    private static DiagnosticOutput fallback(@NotNull final ParsedOptions options,
            @NotNull final DriverInvocation invocation,
            @NotNull final SourceMap sources,
            @NotNull final CompilerIdentity identity,
            @NotNull final IOException failure,
            @NotNull final String display) {
        final DestinationWriter writer = DestinationWriter.appendable(
                invocation.stderr(), "standard error");
        return createFormat(
                DiagnosticFormat.HUMAN,
                writer,
                options,
                invocation,
                sources,
                identity,
                failure,
                display,
                false);
    }

    /**
     * Returns the sink supplied to the root diagnostic collector.
     *
     * @return format sink with delivered-BUG tracking
     */
    @NotNull
    DiagnosticSink sink() {
        return this.sink;
    }

    /**
     * Returns the optional JSON event writer shared with the build engine.
     *
     * @return event writer only for JSON Lines format
     */
    @Nullable
    BuildEventWriter events() {
        return this.events;
    }

    /**
     * Returns a failure to open the requested diagnostic file.
     *
     * @return opening failure, or {@code null}
     */
    @Nullable
    IOException openFailure() {
        return this.openFailure;
    }

    /**
     * Returns the path text associated with an opening failure.
     *
     * @return original option value, or {@code null} when no opening failure occurred
     */
    @Nullable
    String openFailureDisplay() {
        return this.openFailureDisplay;
    }

    /**
     * Indicates whether any delivered effective diagnostic was a bug.
     *
     * @return delivered-BUG flag
     */
    boolean bugDelivered() {
        return this.bugDelivered;
    }

    /**
     * Writes one rebuild separator to text formats and omits it from structured formats.
     *
     * <p>The method appends a deterministic line feed. Destination failures remain sticky on the shared writer and are
     * classified by the normal run epilogue.
     *
     * @param line separator text without a line terminator
     * @throws NullPointerException if {@code line} is {@code null}
     */
    void separator(@NotNull final String line) {
        Objects.requireNonNull(line, "line");
        if (this.format == DiagnosticFormat.HUMAN
                || this.format == DiagnosticFormat.SHORT
                || this.format == DiagnosticFormat.RAW) {
            final String record = line + '\n';
            this.writer.write(record, 0, record.length());
        }
    }

    /**
     * Writes the format-specific footer, optional timings and final exit status exactly once.
     *
     * @param collector finished collector used by JSON summary counters
     * @param diagnostics retained finished diagnostics
     * @param exit folded final status before destination-failure classification
     * @param timings reached phase timings in order
     * @param timingsEnabled whether timing output was requested
     */
    void finish(@NotNull final Diagnostics collector,
            @NotNull final DiagnosticList diagnostics,
            @NotNull final ExitCode exit,
            @NotNull final LinkedHashMap<String, Duration> timings,
            final boolean timingsEnabled) {
        if (this.finished) {
            return;
        }
        this.finished = true;
        switch (this.format) {
            case HUMAN -> this.finishHuman(diagnostics);
            case SHORT, RAW -> {
                // These streaming formats have no aggregate footer.
            }
            case JSON -> this.finishJson(collector, exit, timings, timingsEnabled);
            case SARIF -> this.finishSarif(exit);
        }
        if (timingsEnabled && this.format != DiagnosticFormat.JSON && this.format != DiagnosticFormat.SARIF) {
            this.writeTextTimings(timings);
        }
    }

    /**
     * Returns the first checked destination failure from writing, flushing or closing.
     *
     * @return sticky failure, or {@code null}
     */
    @Nullable
    IOException failure() {
        return this.writer.failure();
    }

    /**
     * Returns the effective destination name used by a completion-failure diagnostic.
     *
     * @return file option text or standard error
     */
    @NotNull
    String display() {
        return this.writer.display();
    }

    /**
     * Indicates whether a completion failure came from an owned file destination.
     *
     * @return file-destination flag
     */
    boolean fileDestination() {
        return this.fileDestination;
    }

    /**
     * Flushes pending diagnostic bytes so completion can classify an early destination failure.
     */
    void flush() {
        this.writer.flush();
    }

    /**
     * Closes the shared destination idempotently after format completion.
     */
    @Override
    public void close() {
        this.writer.close();
    }

    /**
     * Creates format-specific writers after destination selection has completed.
     *
     * @param format effective format
     * @param writer shared destination
     * @param options parsed options
     * @param invocation invocation context
     * @param sources source lineage
     * @param identity compiler identity
     * @param openFailure optional file-opening failure
     * @param openFailureDisplay optional rejected path text
     * @param fileDestination whether the effective destination is a file
     * @return assembled output pipeline
     */
    @NotNull
    private static DiagnosticOutput createFormat(@NotNull final DiagnosticFormat format,
            @NotNull final DestinationWriter writer,
            @NotNull final ParsedOptions options,
            @NotNull final DriverInvocation invocation,
            @NotNull final SourceMap sources,
            @NotNull final CompilerIdentity identity,
            @Nullable final IOException openFailure,
            @Nullable final String openFailureDisplay,
            final boolean fileDestination) {
        return switch (format) {
            case HUMAN -> {
                final HumanRenderer human = humanRenderer(options, invocation, identity, fileDestination);
                final DiagnosticSink delegate = diagnostic -> renderHuman(human, diagnostic, sources, writer);
                yield new DiagnosticOutput(
                        format,
                        writer,
                        delegate,
                        human,
                        null,
                        null,
                        null,
                        openFailure,
                        openFailureDisplay,
                        fileDestination);
            }
            case SHORT -> {
                final ShortRenderer renderer = ShortRenderer.standard();
                final DiagnosticSink delegate = diagnostic -> renderShort(renderer, diagnostic, sources, writer);
                yield new DiagnosticOutput(
                        format,
                        writer,
                        delegate,
                        null,
                        null,
                        null,
                        null,
                        openFailure,
                        openFailureDisplay,
                        fileDestination);
            }
            case RAW -> {
                final RawRenderer renderer = RawRenderer.standard();
                final DiagnosticSink delegate = diagnostic -> renderRaw(renderer, diagnostic, sources, writer);
                yield new DiagnosticOutput(
                        format,
                        writer,
                        delegate,
                        null,
                        null,
                        null,
                        null,
                        openFailure,
                        openFailureDisplay,
                        fileDestination);
            }
            case JSON -> {
                final JsonLinesDiagnosticWriter json = JsonLinesDiagnosticWriter.builder(writer, sources)
                        .unitNumbering(UnitNumbering.create())
                        .build();
                final BuildEventWriter events = BuildEventWriter.of(writer);
                yield new DiagnosticOutput(
                        format,
                        writer,
                        json,
                        null,
                        json,
                        events,
                        null,
                        openFailure,
                        openFailureDisplay,
                        fileDestination);
            }
            case SARIF -> {
                final SarifOptions sarifOptions = SarifOptions.defaults().toBuilder()
                        .sourceRoot(invocation.workingDirectory())
                        .build();
                final SarifLogWriter sarif = SarifLogWriter.create(
                        writer,
                        sources,
                        new ToolDescriptor(identity.language(), identity.version(), null),
                        sarifOptions);
                yield new DiagnosticOutput(
                        format,
                        writer,
                        sarif,
                        null,
                        null,
                        null,
                        sarif,
                        openFailure,
                        openFailureDisplay,
                        fileDestination);
            }
        };
    }

    /**
     * Configures terminal-sensitive or deterministic human rendering.
     *
     * @param options parsed colour and explanation options
     * @param invocation invocation streams
     * @param identity compiler identity
     * @param fileDestination whether diagnostics target a file
     * @return configured human renderer
     */
    @NotNull
    private static HumanRenderer humanRenderer(@NotNull final ParsedOptions options,
            @NotNull final DriverInvocation invocation,
            @NotNull final CompilerIdentity identity,
            final boolean fileDestination) {
        final ColorMode color = options.optionSet().contains(StandardOptions.COLOR)
                ? options.get(StandardOptions.COLOR)
                : ColorMode.AUTO;
        final HumanRenderer.Builder builder;
        if (!fileDestination && invocation.stderr() == System.err) {
            builder = HumanRenderer.forTerminal().toBuilder().color(color);
        } else {
            builder = HumanRenderer.builder().color(color == ColorMode.ALWAYS ? ColorMode.ALWAYS : ColorMode.NEVER);
        }
        if (options.optionSet().contains(StandardOptions.EXPLAIN)) {
            builder.explainCommand(identity.language() + " --explain");
        }
        return builder.build();
    }

    /**
     * Renders one human diagnostic while retaining an impossible declared checked failure defensively.
     *
     * @param renderer renderer
     * @param diagnostic diagnostic
     * @param sources source lineage
     * @param writer destination
     */
    private static void renderHuman(@NotNull final HumanRenderer renderer,
            @NotNull final Diagnostic diagnostic,
            @NotNull final SourceMap sources,
            @NotNull final DestinationWriter writer) {
        try {
            renderer.render(diagnostic, sources, writer);
        } catch (final IOException exception) {
            writer.record(exception);
        }
    }

    /**
     * Renders one short diagnostic without throwing a checked destination failure.
     *
     * @param renderer renderer
     * @param diagnostic diagnostic
     * @param sources source lineage
     * @param writer destination
     */
    private static void renderShort(@NotNull final ShortRenderer renderer,
            @NotNull final Diagnostic diagnostic,
            @NotNull final SourceMap sources,
            @NotNull final DestinationWriter writer) {
        try {
            renderer.render(diagnostic, sources, writer);
        } catch (final IOException exception) {
            writer.record(exception);
        }
    }

    /**
     * Renders one raw diagnostic without throwing a checked destination failure.
     *
     * @param renderer renderer
     * @param diagnostic diagnostic
     * @param sources source lineage
     * @param writer destination
     */
    private static void renderRaw(@NotNull final RawRenderer renderer,
            @NotNull final Diagnostic diagnostic,
            @NotNull final SourceMap sources,
            @NotNull final DestinationWriter writer) {
        try {
            renderer.render(diagnostic, sources, writer);
        } catch (final IOException exception) {
            writer.record(exception);
        }
    }

    /**
     * Writes the aggregate human footer.
     *
     * @param diagnostics finished retained diagnostics
     */
    private void finishHuman(@NotNull final DiagnosticList diagnostics) {
        try {
            Objects.requireNonNull(this.human, "human").renderFooter(diagnostics, this.writer);
        } catch (final IOException exception) {
            this.writer.record(exception);
        }
    }

    /**
     * Writes JSON summary, timing and exit records before closing the diagnostic writer.
     *
     * @param collector finished collector
     * @param exit folded exit code
     * @param timings phase timings
     * @param timingsEnabled whether timings were requested
     */
    private void finishJson(@NotNull final Diagnostics collector,
            @NotNull final ExitCode exit,
            @NotNull final LinkedHashMap<String, Duration> timings,
            final boolean timingsEnabled) {
        final JsonLinesDiagnosticWriter selected = Objects.requireNonNull(this.json, "json");
        selected.writeSummary(collector);
        if (timingsEnabled) {
            final BuildEventWriter eventWriter = Objects.requireNonNull(this.events, "events");
            for (final Map.Entry<String, Duration> timing : timings.entrySet()) {
                eventWriter.timing(timing.getKey(), timing.getValue());
            }
        }
        Objects.requireNonNull(this.events, "events").exit(exit);
        selected.close();
    }

    /**
     * Completes a SARIF invocation with abort classification and the process exit code.
     *
     * @param exit folded exit code
     */
    private void finishSarif(@NotNull final ExitCode exit) {
        final SarifLogWriter selected = Objects.requireNonNull(this.sarif, "sarif");
        if (exit == ExitCode.CANCELLED) {
            selected.markAborted("the build was cancelled");
        } else if (exit == ExitCode.INTERNAL_ERROR) {
            selected.markAborted("an internal compiler error occurred");
        }
        selected.exitCode(exit.code());
        selected.close();
    }

    /**
     * Writes reached phase durations in insertion order for text formats.
     *
     * @param timings phase timings
     */
    private void writeTextTimings(@NotNull final LinkedHashMap<String, Duration> timings) {
        for (final Map.Entry<String, Duration> timing : timings.entrySet()) {
            final String line = "timing: " + timing.getKey() + ' ' + timing.getValue().toMillis() + " ms\n";
            this.writer.write(line, 0, line.length());
        }
    }
}
