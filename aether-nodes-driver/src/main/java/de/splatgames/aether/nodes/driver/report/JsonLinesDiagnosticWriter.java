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

import de.splatgames.aether.nodes.diagnostic.Diagnostic;
import de.splatgames.aether.nodes.diagnostic.DiagnosticTag;
import de.splatgames.aether.nodes.diagnostic.Label;
import de.splatgames.aether.nodes.diagnostic.Note;
import de.splatgames.aether.nodes.diagnostic.Severity;
import de.splatgames.aether.nodes.diagnostic.TraceFrame;
import de.splatgames.aether.nodes.diagnostic.code.DiagnosticCode;
import de.splatgames.aether.nodes.diagnostic.message.Arg;
import de.splatgames.aether.nodes.diagnostic.message.Message;
import de.splatgames.aether.nodes.diagnostic.render.HumanRenderer;
import de.splatgames.aether.nodes.diagnostic.render.PathFormatter;
import de.splatgames.aether.nodes.diagnostic.render.Provenance;
import de.splatgames.aether.nodes.diagnostic.report.DiagnosticSink;
import de.splatgames.aether.nodes.diagnostic.report.Diagnostics;
import de.splatgames.aether.nodes.diagnostic.suggest.Suggestion;
import de.splatgames.aether.nodes.diagnostic.suggest.TextEdit;
import de.splatgames.aether.nodes.json.JsonWriter;
import de.splatgames.aether.nodes.source.SourceId;
import de.splatgames.aether.nodes.source.SourceMap;
import de.splatgames.aether.nodes.source.Span;
import org.jetbrains.annotations.CheckReturnValue;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.io.Writer;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.function.ToIntFunction;

/**
 * Streams diagnostics as version-one JSON Lines records.
 *
 * <p>Each accepted diagnostic becomes one compact JSON object followed by a line feed. Records use a fixed key order,
 * locale-independent enum spellings, one-based code-point columns and UTF-16 offsets. Presumed positions from line
 * remaps are included while the physical offsets remain authoritative. Malformed or unknown spans degrade to an
 * {@code invalidSpan} location instead of throwing.
 *
 * <h2>Usage</h2>
 * <!-- @formatter:off -->
 * {@snippet lang=java id=jsonLinesWriter :
 * final StringWriter out = new StringWriter();
 * final SourceMap sources = SourceMap.create();
 * final SourceUnit unit = sources.addRoot(SourceText.of("main.calc", "1 +"));
 * try (JsonLinesDiagnosticWriter writer = JsonLinesDiagnosticWriter.builder(out, sources).build()) {
 *     final Diagnostics diagnostics = Diagnostics.builder().sink(writer).build();
 *     diagnostics.error(unit.span(2, 3), "expected an operand");
 *     diagnostics.finish();
 *     writer.writeSummary(diagnostics);
 * }
 * return out.toString();
 * }
 * <!-- @formatter:on -->
 *
 * <h2>Lifecycle</h2>
 * {@link #writeSummary(Diagnostics)} emits at most one terminal summary. Diagnostics cannot be accepted after a summary
 * or after {@link #close()}. Closing flushes but never closes the caller-owned destination and is idempotent. An I/O
 * failure is sticky and prevents later writes.
 *
 * <h2>Thread safety and performance</h2>
 * Instances and their builders are confined to one thread. Emission is linear in the diagnostic's labels, notes,
 * suggestions, trace and rendered text. Provenance walks have the source layer's fixed 256-step bound. No cancellation
 * overload is needed because emission walks a model already held by the caller.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see BuildEventWriter
 */
public final class JsonLinesDiagnosticWriter implements DiagnosticSink, AutoCloseable {

    /**
     * JSON record schema version.
     */
    private static final int VERSION = 1;

    /**
     * Caller-owned destination receiving complete lines.
     */
    @NotNull
    private final Writer out;

    /**
     * Source lineage owning diagnostic spans.
     */
    @NotNull
    private final SourceMap sources;

    /**
     * Shared location-object writer.
     */
    @NotNull
    private final JsonLocations locations;

    /**
     * Optional human renderer whose output is embedded verbatim.
     */
    @Nullable
    private final HumanRenderer renderer;

    /**
     * Distinct accepted code ids in first-appearance order.
     */
    @NotNull
    private final Set<String> codes = new LinkedHashSet<>();

    /**
     * First destination I/O failure, retained for sticky failure.
     */
    @Nullable
    private IOException failure;

    /**
     * Number of successfully written diagnostic and summary records.
     */
    private int records;

    /**
     * Accepted error count.
     */
    private int errors;

    /**
     * Accepted warning count.
     */
    private int warnings;

    /**
     * Accepted informational count.
     */
    private int infos;

    /**
     * Accepted hint count.
     */
    private int hints;

    /**
     * Accepted bug count.
     */
    private int bugs;

    /**
     * Whether the terminal summary has been written.
     */
    private boolean summaryWritten;

    /**
     * Whether the writer has been closed.
     */
    private boolean closed;

    /**
     * Creates a configured diagnostic writer from a consumed builder.
     *
     * @param builder validated builder state
     */
    private JsonLinesDiagnosticWriter(@NotNull final Builder builder) {
        this.out = builder.out;
        this.sources = builder.sources;
        this.locations = new JsonLocations(
                builder.sources, builder.pathFormatter, builder.numbering, builder.origins);
        this.renderer = builder.renderer;
    }

    /**
     * Starts a single-use builder over a caller-owned destination and source lineage.
     *
     * @param out destination for complete JSON Lines records
     * @param sources source lineage owning every diagnostic span
     * @return a new builder with unit-name paths, origins enabled and source-index numbering
     * @throws NullPointerException if {@code out} or {@code sources} is {@code null}
     */
    @NotNull
    @Contract(value = "_, _ -> new", pure = true)
    public static Builder builder(@NotNull final Writer out, @NotNull final SourceMap sources) {
        return new Builder(out, sources);
    }

    /**
     * Writes one diagnostic record immediately.
     *
     * <p>Unit numbers are requested in the exact order their {@code unit} keys appear in the record. Diagnostic
     * counters and the first-seen code list advance only after the complete line is accepted by the destination.
     *
     * @param diagnostic immutable diagnostic to emit
     * @throws NullPointerException if {@code diagnostic} is {@code null}, a path formatter returns {@code null}, or a
     * configured callback violates its non-null contract
     * @throws IllegalStateException if a summary was written, the writer is closed, or unit numbering returns a
     * negative value
     * @throws UncheckedIOException if this or an earlier destination operation fails
     */
    @Override
    public void accept(@NotNull final Diagnostic diagnostic) {
        Objects.requireNonNull(diagnostic, "diagnostic");
        this.ensureAccepting();
        final JsonWriter json = JsonWriter.compact().beginObject()
                .name("type").value("diagnostic")
                .name("version").value(VERSION)
                .name("severity").value(WireNames.kebab(diagnostic.severity()));
        final DiagnosticCode code = diagnostic.code();
        if (code != null) {
            json.name("code").value(code.id())
                    .name("codeSpace").value(code.space().key());
        }
        this.writeMessage(json, diagnostic.message());
        final Span anchor = diagnostic.anchorSpan();
        if (anchor != null) {
            json.name("location");
            this.locations.write(json, anchor);
        }
        this.writeLabels(json, diagnostic.labels());
        if (!diagnostic.notes().isEmpty()) {
            this.writeNotes(json, diagnostic.notes());
        }
        if (!diagnostic.suggestions().isEmpty()) {
            this.writeSuggestions(json, diagnostic.suggestions());
        }
        if (!diagnostic.trace().isEmpty()) {
            this.writeTrace(json, diagnostic.trace());
        }
        if (!diagnostic.tags().isEmpty()) {
            json.name("tags").beginArray();
            for (final DiagnosticTag tag : DiagnosticTag.values()) {
                if (diagnostic.tags().contains(tag)) {
                    json.value(WireNames.kebab(tag));
                }
            }
            json.endArray();
        }
        if (diagnostic.payload() != null) {
            json.name("payload").value(diagnostic.payload());
        }
        if (this.renderer != null) {
            json.name("rendered").value(this.render(diagnostic));
        }
        json.endObject();
        this.writeLine(json);
        this.count(diagnostic.severity());
        if (code != null) {
            this.codes.add(code.id());
        }
    }

    /**
     * Writes the terminal summary for a finished diagnostic collector.
     *
     * <p>Severity and code counts describe records accepted by this writer. Hidden and suppressed counts come from the
     * supplied finished collector, including diagnostics that were never sent to the sink.
     *
     * @param finished finished collector whose hidden and suppressed counts complete the summary
     * @throws NullPointerException if {@code finished} is {@code null}
     * @throws IllegalArgumentException if the collector is still open
     * @throws IllegalStateException if a summary was written or the writer is closed
     * @throws UncheckedIOException if this or an earlier destination operation fails
     */
    public void writeSummary(@NotNull final Diagnostics finished) {
        Objects.requireNonNull(finished, "finished");
        if (!finished.isFinished()) {
            throw new IllegalArgumentException("collector is not finished");
        }
        this.ensureAccepting();
        final JsonWriter json = JsonWriter.compact().beginObject()
                .name("type").value("summary")
                .name("version").value(VERSION)
                .name("errors").value(this.errors)
                .name("warnings").value(this.warnings)
                .name("infos").value(this.infos)
                .name("hints").value(this.hints)
                .name("bugs").value(this.bugs)
                .name("hidden").value(finished.hiddenCount())
                .name("suppressed").value(finished.suppressedCount())
                .name("codes").beginArray();
        for (final String code : this.codes) {
            json.value(code);
        }
        json.endArray().endObject();
        this.writeLine(json);
        this.summaryWritten = true;
    }

    /**
     * Flushes the destination without closing it.
     *
     * <p>The writer becomes closed before checking retained I/O state or flushing, so every repeated call is a no-op.
     * A flush failure is retained as the writer's sticky I/O failure.
     *
     * @throws UncheckedIOException if flushing or an earlier destination operation fails
     */
    @Override
    public void close() {
        if (this.closed) {
            return;
        }
        this.closed = true;
        this.ensureIoHealthy();
        try {
            this.out.flush();
        } catch (final IOException exception) {
            throw this.remember(exception);
        }
    }

    /**
     * Returns a bounded lifecycle description without diagnostic or destination content.
     *
     * @return record count, summary state and closed state
     */
    @NotNull
    @Override
    public String toString() {
        return "JsonLinesDiagnosticWriter[records=" + this.records + ", summary=" + this.summaryWritten
                + ", closed=" + this.closed + "]";
    }

    /**
     * Writes the plain message followed by optional template metadata.
     *
     * @param json open object receiving message fields
     * @param message structured message
     */
    private void writeMessage(@NotNull final JsonWriter json, @NotNull final Message message) {
        json.name("message").value(message.toPlainString());
        if (message instanceof final Message.Formatted formatted) {
            json.name("template").value(formatted.template().pattern())
                    .name("args").beginArray();
            for (final Arg argument : formatted.args()) {
                json.beginObject()
                        .name("name").value(argument.name())
                        .name("value").value(argument.value())
                        .name("kind").value(WireNames.kebab(argument.kind()))
                        .endObject();
            }
            json.endArray();
        }
    }

    /**
     * Writes the always-present label array in model order.
     *
     * @param json open diagnostic or note object
     * @param labels labels to emit
     */
    private void writeLabels(@NotNull final JsonWriter json, @NotNull final List<Label> labels) {
        json.name("labels").beginArray();
        for (final Label label : labels) {
            json.beginObject()
                    .name("style").value(WireNames.kebab(label.style()))
                    .name("message");
            if (label.message() == null) {
                json.nullValue();
            } else {
                json.value(label.message().toPlainString());
                if (label.message() instanceof final Message.Formatted formatted) {
                    this.writeTemplate(json, formatted);
                }
            }
            json.name("location");
            this.locations.write(json, label.span());
            json.endObject();
        }
        json.endArray();
    }

    /**
     * Writes non-empty notes and each note's always-present labels.
     *
     * @param json open diagnostic object
     * @param notes notes in model order
     */
    private void writeNotes(@NotNull final JsonWriter json, @NotNull final List<Note> notes) {
        json.name("notes").beginArray();
        for (final Note note : notes) {
            json.beginObject()
                    .name("kind").value(WireNames.kebab(note.kind()));
            this.writeMessage(json, note.message());
            this.writeLabels(json, note.labels());
            json.endObject();
        }
        json.endArray();
    }

    /**
     * Writes suggestions, preserving model edit order while pairing each mapped edit independently.
     *
     * @param json open diagnostic object
     * @param suggestions suggestions in model order
     */
    private void writeSuggestions(@NotNull final JsonWriter json, @NotNull final List<Suggestion> suggestions) {
        json.name("suggestions").beginArray();
        for (final Suggestion suggestion : suggestions) {
            final boolean mappable = Provenance.mapToEditable(suggestion, this.sources) != null;
            json.beginObject();
            this.writeMessage(json, suggestion.message());
            json.name("applicability").value(WireNames.kebab(suggestion.applicability()))
                    .name("style").value(WireNames.kebab(suggestion.style()))
                    .name("unmappable").value(!mappable)
                    .name("edits").beginArray();
            for (final TextEdit edit : suggestion.edits()) {
                json.beginObject().name("location");
                if (mappable) {
                    final Suggestion single = Suggestion.of(
                            suggestion.message(), suggestion.applicability(), List.of(edit));
                    final Suggestion mapped = Objects.requireNonNull(
                            Provenance.mapToEditable(single, this.sources), "mapped edit");
                    final Span target = mapped.edits().getFirst().span();
                    this.locations.writeEdit(json, target, target.equals(edit.span()) ? null : edit.span());
                } else {
                    this.locations.write(json, edit.span());
                }
                json.name("replacement").value(edit.replacement()).endObject();
            }
            json.endArray().endObject();
        }
        json.endArray();
    }

    /**
     * Writes trace frames in their innermost-first model order.
     *
     * @param json open diagnostic object
     * @param trace trace frames to emit
     */
    private void writeTrace(@NotNull final JsonWriter json, @NotNull final List<TraceFrame> trace) {
        json.name("trace").beginArray();
        for (final TraceFrame frame : trace) {
            json.beginObject();
            this.writeMessage(json, frame.description());
            if (frame.span() != null) {
                json.name("location");
                this.locations.write(json, frame.span());
            }
            json.endObject();
        }
        json.endArray();
    }

    /**
     * Writes template metadata after a message value already supplied by the surrounding object.
     *
     * @param json open object
     * @param formatted formatted message
     */
    private void writeTemplate(@NotNull final JsonWriter json, @NotNull final Message.Formatted formatted) {
        json.name("template").value(formatted.template().pattern())
                .name("args").beginArray();
        for (final Arg argument : formatted.args()) {
            json.beginObject()
                    .name("name").value(argument.name())
                    .name("value").value(argument.value())
                    .name("kind").value(WireNames.kebab(argument.kind()))
                    .endObject();
        }
        json.endArray();
    }

    /**
     * Renders one diagnostic into an in-memory appendable.
     *
     * @param diagnostic diagnostic to render
     * @return exact renderer output, including any terminal line feed
     * @throws UncheckedIOException if the in-memory renderer unexpectedly fails
     */
    @NotNull
    private String render(@NotNull final Diagnostic diagnostic) {
        final StringBuilder result = new StringBuilder();
        try {
            Objects.requireNonNull(this.renderer, "renderer").render(diagnostic, this.sources, result);
        } catch (final IOException exception) {
            throw new UncheckedIOException("in-memory diagnostic rendering failed", exception);
        }
        return result.toString();
    }

    /**
     * Writes one assembled record atomically and advances the successful-record count.
     *
     * @param json complete compact record
     * @throws UncheckedIOException if the destination rejects the line
     */
    private void writeLine(@NotNull final JsonWriter json) {
        final String line = JsonLine.line(json);
        try {
            JsonLine.write(this.out, line);
            this.records++;
        } catch (final IOException exception) {
            throw this.remember(exception);
        }
    }

    /**
     * Advances exactly one accepted-severity counter.
     *
     * @param severity accepted diagnostic severity
     */
    private void count(@NotNull final Severity severity) {
        switch (severity) {
            case HINT -> this.hints++;
            case INFO -> this.infos++;
            case WARNING -> this.warnings++;
            case ERROR -> this.errors++;
            case BUG -> this.bugs++;
        }
    }

    /**
     * Rejects diagnostic or summary writes after terminal state.
     *
     * @throws UncheckedIOException if a previous I/O operation failed
     * @throws IllegalStateException if a summary was written or the writer is closed
     */
    private void ensureAccepting() {
        this.ensureIoHealthy();
        if (this.summaryWritten) {
            throw new IllegalStateException("summary already written");
        }
        if (this.closed) {
            throw new IllegalStateException("writer is closed");
        }
    }

    /**
     * Rethrows a fresh wrapper around the retained first I/O cause.
     *
     * @throws UncheckedIOException if an earlier I/O operation failed
     */
    private void ensureIoHealthy() {
        if (this.failure != null) {
            throw new UncheckedIOException(this.failure);
        }
    }

    /**
     * Retains the first destination failure and wraps it for the current call.
     *
     * @param exception current destination failure
     * @return fresh unchecked wrapper around the first cause
     * @throws NullPointerException if {@code exception} is {@code null}
     */
    @NotNull
    private UncheckedIOException remember(@NotNull final IOException exception) {
        if (this.failure == null) {
            this.failure = Objects.requireNonNull(exception, "exception");
        }
        return new UncheckedIOException(this.failure);
    }

    /**
     * Configures one JSON Lines diagnostic writer.
     *
     * <p>Builders are mutable, confined to one thread and single-use. Defaults use unit names as paths, omit embedded
     * human rendering, include provenance origins, and emit each {@link SourceId#index()} as its unit number.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public static final class Builder {

        /**
         * Caller-owned destination.
         */
        @NotNull
        private final Writer out;

        /**
         * Source lineage owning emitted spans.
         */
        @NotNull
        private final SourceMap sources;

        /**
         * Path callback, defaulting to source-unit names.
         */
        @NotNull
        private PathFormatter pathFormatter = PathFormatter.unitName();

        /**
         * Optional renderer for the final {@code rendered} field.
         */
        @Nullable
        private HumanRenderer renderer;

        /**
         * Whether location origin frames are emitted.
         */
        private boolean origins = true;

        /**
         * Unit number callback, defaulting to lineage indices.
         */
        @NotNull
        private ToIntFunction<SourceId> numbering = SourceId::index;

        /**
         * Whether {@link #build()} has consumed the builder.
         */
        private boolean built;

        /**
         * Creates a builder over validated required state.
         *
         * @param out caller-owned destination
         * @param sources source lineage
         * @throws NullPointerException if an argument is {@code null}
         */
        private Builder(@NotNull final Writer out, @NotNull final SourceMap sources) {
            this.out = Objects.requireNonNull(out, "out");
            this.sources = Objects.requireNonNull(sources, "sources");
        }

        /**
         * Selects the callback used to present each live physical source unit.
         *
         * @param formatter non-null path callback
         * @return this builder
         * @throws NullPointerException if {@code formatter} is {@code null}
         */
        @NotNull
        @Contract(value = "_ -> this", mutates = "this")
        public Builder pathFormatter(@NotNull final PathFormatter formatter) {
            this.pathFormatter = Objects.requireNonNull(formatter, "formatter");
            return this;
        }

        /**
         * Selects optional embedded human rendering.
         *
         * @param renderer renderer to invoke for every diagnostic, or {@code null} to omit the field
         * @return this builder
         */
        @NotNull
        @Contract(value = "_ -> this", mutates = "this")
        public Builder embedRendered(@Nullable final HumanRenderer renderer) {
            this.renderer = renderer;
            return this;
        }

        /**
         * Selects whether resolved include and expansion frames are emitted.
         *
         * <p>Disabling origins does not remove the compact {@code original} span of a relocated location.
         *
         * @param enabled whether to emit origin frames
         * @return this builder
         */
        @NotNull
        @Contract(value = "_ -> this", mutates = "this")
        public Builder origins(final boolean enabled) {
            this.origins = enabled;
            return this;
        }

        /**
         * Selects the unit-number callback invoked in output-key order.
         *
         * @param numbering callback returning non-negative output numbers
         * @return this builder
         * @throws NullPointerException if {@code numbering} is {@code null}
         */
        @NotNull
        @Contract(value = "_ -> this", mutates = "this")
        public Builder unitNumbering(@NotNull final ToIntFunction<SourceId> numbering) {
            this.numbering = Objects.requireNonNull(numbering, "numbering");
            return this;
        }

        /**
         * Consumes the builder and creates a writer.
         *
         * @return a new configured writer
         * @throws IllegalStateException if the builder was already consumed
         */
        @NotNull
        @CheckReturnValue
        public JsonLinesDiagnosticWriter build() {
            if (this.built) {
                throw new IllegalStateException("builder already used");
            }
            this.built = true;
            return new JsonLinesDiagnosticWriter(this);
        }
    }
}
