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

package de.splatgames.aether.nodes.driver.report;

import de.splatgames.aether.nodes.driver.ExitCode;
import de.splatgames.aether.nodes.driver.build.RebuildReason;
import de.splatgames.aether.nodes.driver.build.UnitReport;
import de.splatgames.aether.nodes.driver.input.UnitId;
import de.splatgames.aether.nodes.driver.output.OutputKind;
import de.splatgames.aether.nodes.driver.output.OutputPath;
import de.splatgames.aether.nodes.json.JsonWriter;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.io.Writer;
import java.time.Duration;
import java.util.Objects;

/**
 * Writes compiler build artifact, unit, timing, and exit events as JSON Lines records.
 *
 * <p>Each call assembles its complete compact record before making one {@link Writer#write(String)} call. The
 * destination may therefore be shared with {@code JsonLinesDiagnosticWriter} when both writers are confined to the same
 * thread. Artifact and exit records are deterministic. Timing records intentionally describe measured elapsed time and
 * are the only non-deterministic event kind.
 *
 * <h2>Usage</h2>
 * <!-- @formatter:off -->
 * {@snippet lang=java id=buildEvents :
 * final StringWriter out = new StringWriter();
 * final BuildEventWriter events = BuildEventWriter.of(out);
 * final UnitId unit = new UnitId("src", "Main.calc");
 * events.artifact(OutputPath.of("classes/Main.class"), unit, OutputKind.CLASS);
 * events.unit(new UnitReport(
 *         unit,
 *         de.splatgames.aether.nodes.driver.build.UnitStatus.COMPILED,
 *         java.util.List.of(new RebuildReason.NoEntry()),
 *         Duration.ZERO));
 * events.timing("compile", Duration.ofNanos(25_000L));
 * events.exit(ExitCode.SUCCESS);
 * return out.toString();
 * }
 * <!-- @formatter:on -->
 *
 * <h2>Lifecycle</h2>
 * {@link #exit(ExitCode)} writes the final event and flushes the destination. After that event every operation fails
 * with {@link IllegalStateException}. An I/O failure is sticky: the failing cause is retained, no later operation
 * writes, and each later call throws a new {@link UncheckedIOException} carrying that same cause. The destination is
 * never closed.
 *
 * <h2>Thread safety</h2>
 * Instances are confined to one thread. A caller serializes all access when sharing a destination with another writer.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see Writer
 */
public final class BuildEventWriter {

    /**
     * JSON record schema version.
     */
    private static final int VERSION = 1;

    /**
     * Destination that receives complete records.
     */
    @NotNull
    private final Writer out;

    /**
     * First I/O cause, retained to make failure sticky.
     */
    @Nullable
    private IOException failure;

    /**
     * Number of complete records accepted by the destination.
     */
    private int events;

    /**
     * Whether the final exit operation has begun.
     */
    private boolean exited;

    /**
     * Creates a writer over a caller-owned destination.
     *
     * @param out destination that remains open after the final event
     * @throws NullPointerException if {@code out} is {@code null}
     */
    private BuildEventWriter(@NotNull final Writer out) {
        this.out = Objects.requireNonNull(out, "out");
    }

    /**
     * Creates an event writer over a caller-owned character destination.
     *
     * @param out destination for complete JSON Lines records
     * @return a new thread-confined writer
     * @throws NullPointerException if {@code out} is {@code null}
     */
    @NotNull
    @Contract(value = "_ -> new", pure = true)
    public static BuildEventWriter of(@NotNull final Writer out) {
        return new BuildEventWriter(out);
    }

    /**
     * Writes one produced-artifact event.
     *
     * <p>The record contains the portable output path, the unit's stable wire id, and the lower-case kebab spelling of
     * the output kind.
     *
     * @param path portable output path
     * @param unit source unit that produced the artifact
     * @param kind artifact kind
     * @throws NullPointerException if an argument is {@code null}
     * @throws IllegalStateException if the exit event was already attempted
     * @throws UncheckedIOException if this or an earlier destination operation fails
     */
    public void artifact(@NotNull final OutputPath path,
            @NotNull final UnitId unit,
            @NotNull final OutputKind kind) {
        Objects.requireNonNull(path, "path");
        Objects.requireNonNull(unit, "unit");
        Objects.requireNonNull(kind, "kind");
        this.ensureWritable();
        final JsonWriter json = JsonWriter.compact()
                .beginObject()
                .name("type").value("artifact")
                .name("version").value(VERSION)
                .name("path").value(path.value())
                .name("unit").value(unit.toWire())
                .name("kind").value(WireNames.kebab(kind))
                .endObject();
        this.write(json);
    }

    /**
     * Writes one unit completion event without non-deterministic timing data.
     *
     * <p>The record contains the unit wire id, lower-case kebab status, and rebuild reasons in report order. An empty
     * reason list is written as an empty JSON array.
     *
     * @param report completed unit report
     * @throws NullPointerException if {@code report} is {@code null}
     * @throws IllegalStateException if the exit event was already attempted
     * @throws UncheckedIOException if this or an earlier destination operation fails
     */
    public void unit(@NotNull final UnitReport report) {
        Objects.requireNonNull(report, "report");
        this.ensureWritable();
        final JsonWriter json = JsonWriter.compact()
                .beginObject()
                .name("type").value("unit")
                .name("version").value(VERSION)
                .name("unit").value(report.unit().toWire())
                .name("status").value(WireNames.kebab(report.status()))
                .name("reasons").beginArray();
        for (final RebuildReason reason : report.reasons()) {
            json.value(reason.toWire());
        }
        json.endArray().endObject();
        this.write(json);
    }

    /**
     * Writes one measured phase duration.
     *
     * <p>Durations are recorded in nanoseconds. A positive duration too large for {@link Duration#toNanos()} is
     * saturated to {@link Long#MAX_VALUE} instead of failing.
     *
     * @param phase non-empty phase name
     * @param duration non-negative elapsed duration
     * @throws NullPointerException if an argument is {@code null}
     * @throws IllegalArgumentException if {@code phase} is empty or {@code duration} is negative
     * @throws IllegalStateException if the exit event was already attempted
     * @throws UncheckedIOException if this or an earlier destination operation fails
     */
    public void timing(@NotNull final String phase, @NotNull final Duration duration) {
        Objects.requireNonNull(phase, "phase");
        Objects.requireNonNull(duration, "duration");
        if (phase.isEmpty()) {
            throw new IllegalArgumentException("phase must not be empty");
        }
        if (duration.isNegative()) {
            throw new IllegalArgumentException("duration must not be negative: " + duration);
        }
        this.ensureWritable();
        final long nanos;
        try {
            nanos = duration.toNanos();
        } catch (final ArithmeticException ignored) {
            this.writeTiming(phase, Long.MAX_VALUE);
            return;
        }
        this.writeTiming(phase, nanos);
    }

    /**
     * Writes the final process status and flushes the destination.
     *
     * @param code final driver status
     * @throws NullPointerException if {@code code} is {@code null}
     * @throws IllegalStateException if the exit event was already attempted
     * @throws UncheckedIOException if writing, flushing, or an earlier destination operation fails
     */
    public void exit(@NotNull final ExitCode code) {
        Objects.requireNonNull(code, "code");
        this.ensureWritable();
        this.exited = true;
        final JsonWriter json = JsonWriter.compact()
                .beginObject()
                .name("type").value("exit")
                .name("version").value(VERSION)
                .name("code").value(code.code())
                .name("status").value(WireNames.kebab(code))
                .endObject();
        this.write(json);
        try {
            this.out.flush();
        } catch (final IOException exception) {
            throw this.remember(exception);
        }
    }

    /**
     * Returns a bounded lifecycle description without destination content.
     *
     * @return event count and whether exit was attempted
     */
    @NotNull
    @Override
    public String toString() {
        return "BuildEventWriter[events=" + this.events + ", exited=" + this.exited + "]";
    }

    /**
     * Writes a timing record after public argument and lifecycle validation.
     *
     * @param phase validated non-empty phase
     * @param nanos non-negative, possibly saturated duration
     */
    private void writeTiming(@NotNull final String phase, final long nanos) {
        final JsonWriter json = JsonWriter.compact()
                .beginObject()
                .name("type").value("timing")
                .name("version").value(VERSION)
                .name("phase").value(phase)
                .name("nanos").value(nanos)
                .endObject();
        this.write(json);
    }

    /**
     * Writes one fully assembled line and increments the successful-record count.
     *
     * @param json completed compact record
     * @throws UncheckedIOException if the destination rejects the line
     */
    private void write(@NotNull final JsonWriter json) {
        final String line = JsonLine.line(json);
        try {
            JsonLine.write(this.out, line);
            this.events++;
        } catch (final IOException exception) {
            throw this.remember(exception);
        }
    }

    /**
     * Rejects operations after the terminal event or first I/O failure.
     *
     * @throws IllegalStateException if exit was already attempted
     * @throws UncheckedIOException if an earlier I/O operation failed
     */
    private void ensureWritable() {
        if (this.failure != null) {
            throw new UncheckedIOException(this.failure);
        }
        if (this.exited) {
            throw new IllegalStateException("exit already written");
        }
    }

    /**
     * Stores the first I/O cause and wraps it for the current call.
     *
     * @param exception destination failure
     * @return a fresh unchecked wrapper around the retained first cause
     * @throws NullPointerException if {@code exception} is {@code null}
     */
    @NotNull
    private UncheckedIOException remember(@NotNull final IOException exception) {
        if (this.failure == null) {
            this.failure = Objects.requireNonNull(exception, "exception");
        }
        return new UncheckedIOException(this.failure);
    }
}
