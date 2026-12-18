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

import de.splatgames.aether.nodes.control.Cancellation;
import de.splatgames.aether.nodes.diagnostic.Diagnostic;
import de.splatgames.aether.nodes.diagnostic.DiagnosticList;
import de.splatgames.aether.nodes.diagnostic.DiagnosticTag;
import de.splatgames.aether.nodes.diagnostic.Label;
import de.splatgames.aether.nodes.diagnostic.LabelStyle;
import de.splatgames.aether.nodes.diagnostic.Note;
import de.splatgames.aether.nodes.diagnostic.NoteKind;
import de.splatgames.aether.nodes.diagnostic.Severity;
import de.splatgames.aether.nodes.diagnostic.TraceFrame;
import de.splatgames.aether.nodes.diagnostic.code.CodeRegistry;
import de.splatgames.aether.nodes.diagnostic.code.CodeSpace;
import de.splatgames.aether.nodes.diagnostic.code.DiagnosticCode;
import de.splatgames.aether.nodes.diagnostic.message.Arg;
import de.splatgames.aether.nodes.diagnostic.message.ArgKind;
import de.splatgames.aether.nodes.diagnostic.message.Message;
import de.splatgames.aether.nodes.diagnostic.message.MessageTemplate;
import de.splatgames.aether.nodes.diagnostic.suggest.Applicability;
import de.splatgames.aether.nodes.diagnostic.suggest.Suggestion;
import de.splatgames.aether.nodes.diagnostic.suggest.SuggestionStyle;
import de.splatgames.aether.nodes.diagnostic.suggest.TextEdit;
import de.splatgames.aether.nodes.json.Json;
import de.splatgames.aether.nodes.json.JsonArray;
import de.splatgames.aether.nodes.json.JsonBoolean;
import de.splatgames.aether.nodes.json.JsonLimits;
import de.splatgames.aether.nodes.json.JsonNull;
import de.splatgames.aether.nodes.json.JsonNumber;
import de.splatgames.aether.nodes.json.JsonObject;
import de.splatgames.aether.nodes.json.JsonParseResult;
import de.splatgames.aether.nodes.json.JsonString;
import de.splatgames.aether.nodes.json.JsonValue;
import de.splatgames.aether.nodes.source.SourceId;
import de.splatgames.aether.nodes.source.SourceMap;
import de.splatgames.aether.nodes.source.SourceUnit;
import de.splatgames.aether.nodes.source.Span;
import org.jetbrains.annotations.Blocking;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.io.IOException;
import java.io.Reader;
import java.io.UncheckedIOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.function.IntFunction;

/**
 * Restores diagnostic records from a mixed JSON Lines build stream.
 *
 * <p>Lines are separated only by U+000A. A U+000D immediately before that separator or at end of input is removed;
 * other carriage returns remain content. Blank lines are ignored and a final unterminated line is accepted. Lines
 * longer than {@link #MAX_LINE_LENGTH} UTF-16 units are discarded through their separator without retaining the excess.
 *
 * <h2>Usage</h2>
 * <!-- @formatter:off -->
 * {@snippet lang=java id=readDiagnostics :
 * final SourceMap sources = SourceMap.create();
 * final SourceUnit unit = sources.addRoot(SourceText.of("main.calc", "1 +"));
 * final StringWriter out = new StringWriter();
 * try (JsonLinesDiagnosticWriter writer = JsonLinesDiagnosticWriter.builder(out, sources).build()) {
 *     writer.accept(de.splatgames.aether.nodes.diagnostic.Diagnostic.error(
 *             unit.span(2, 3), "expected an operand"));
 * }
 * final JsonLinesReadResult result = JsonLinesDiagnosticReader.read(
 *         new StringReader(out.toString()), sources, CodeRegistry.empty(), SourceId::of);
 * return result.diagnostics().size() + ":" + result.isExact() + ":"
 *         + result.diagnostics().all().getFirst().message().toPlainString();
 * }
 * <!-- @formatter:on -->
 *
 * <h2>Recovery</h2>
 * Malformed JSON, wrong record shapes, unsupported diagnostic versions and model validation failures increment the
 * malformed-record count. Well-formed non-diagnostic event records are skipped. Unrestorable primary anchors drop their
 * diagnostic; secondary, note, suggestion and trace locations degrade as described by {@link JsonLinesReadResult}.
 * Display paths, columns, presumed positions, origins, rendered text and the suggestion {@code unmappable} marker are
 * presentation data and are ignored.
 *
 * <h2>Thread safety and bounds</h2>
 * Operations are stateless and thread-safe. Input is read in fixed-size chunks, JSON nesting is limited to 32 and
 * cancellation is checked before each chunk and while finishing every physical line, including blank and overlong
 * lines. Work is iterative and linear in input and model size. The reader is never closed.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see JsonLinesDiagnosticWriter
 */
public final class JsonLinesDiagnosticReader {

    /**
     * Maximum accepted UTF-16 length of one physical input line.
     */
    public static final int MAX_LINE_LENGTH = 16_777_216;

    /**
     * Accepted diagnostic-record schema version.
     */
    private static final int VERSION = 1;

    /**
     * Reader chunk size, independent of physical line length.
     */
    private static final int BUFFER_SIZE = 8_192;

    /**
     * JSON limits with the reporting format's fixed depth cap.
     */
    @NotNull
    private static final JsonLimits LIMITS = JsonLimits.defaults().withMaxDepth(32);

    /**
     * Summary attached to recreated but unregistered codes.
     */
    @NotNull
    private static final String AD_HOC_SUMMARY = "code replayed from a diagnostic log";

    /**
     * Prevents construction of the stateless reader namespace.
     */
    private JsonLinesDiagnosticReader() {
        throw new AssertionError("no instances");
    }

    /**
     * Reads a mixed build stream without cancellation.
     *
     * @param in caller-owned character stream
     * @param sources live source lineage used to validate restored spans
     * @param codes registry used to recover exact diagnostic-code identities
     * @param units inverse mapping from non-negative wire numbers to source ids
     * @return immutable diagnostics and recovery counters
     * @throws NullPointerException if an argument is {@code null}
     * @throws UncheckedIOException if reading fails
     */
    @NotNull
    @Blocking
    public static JsonLinesReadResult read(@NotNull final Reader in,
            @NotNull final SourceMap sources,
            @NotNull final CodeRegistry codes,
            @NotNull final IntFunction<SourceId> units) {
        return read(in, sources, codes, units, Cancellation.NONE);
    }

    /**
     * Reads a mixed build stream with cooperative cancellation.
     *
     * @param in caller-owned character stream
     * @param sources live source lineage used to validate restored spans
     * @param codes registry used to recover exact diagnostic-code identities
     * @param units inverse mapping from non-negative wire numbers to source ids
     * @param cancellation cancellation queried before chunks and while finishing physical lines
     * @return immutable diagnostics and recovery counters
     * @throws NullPointerException if an argument is {@code null}
     * @throws de.splatgames.aether.nodes.control.CancelledException if cancellation is observed
     * @throws UncheckedIOException if reading fails
     */
    @NotNull
    @Blocking
    public static JsonLinesReadResult read(@NotNull final Reader in,
            @NotNull final SourceMap sources,
            @NotNull final CodeRegistry codes,
            @NotNull final IntFunction<SourceId> units,
            @NotNull final Cancellation cancellation) {
        return read(in, sources, codes, units, cancellation, MAX_LINE_LENGTH);
    }

    /**
     * Reads with an injected line limit so boundary tests do not allocate multi-megabyte fixtures.
     *
     * @param in caller-owned character stream
     * @param sources live source lineage
     * @param codes code registry
     * @param units inverse unit mapping
     * @param cancellation cancellation token
     * @param maxLineLength positive test line limit
     * @return immutable diagnostics and recovery counters
     * @throws NullPointerException if a reference argument is {@code null}
     * @throws IllegalArgumentException if {@code maxLineLength} is not positive
     * @throws de.splatgames.aether.nodes.control.CancelledException if cancellation is observed
     * @throws UncheckedIOException if reading fails
     */
    @NotNull
    @Blocking
    static JsonLinesReadResult read(@NotNull final Reader in,
            @NotNull final SourceMap sources,
            @NotNull final CodeRegistry codes,
            @NotNull final IntFunction<SourceId> units,
            @NotNull final Cancellation cancellation,
            final int maxLineLength) {
        Objects.requireNonNull(in, "in");
        Objects.requireNonNull(sources, "sources");
        Objects.requireNonNull(codes, "codes");
        Objects.requireNonNull(units, "units");
        Objects.requireNonNull(cancellation, "cancellation");
        if (maxLineLength <= 0) {
            throw new IllegalArgumentException("maxLineLength must be positive: " + maxLineLength);
        }
        final Decoder decoder = new Decoder(sources, codes, units);
        final char[] buffer = new char[BUFFER_SIZE];
        final StringBuilder line = new StringBuilder(Math.min(maxLineLength, BUFFER_SIZE));
        boolean overlong = false;
        try {
            while (true) {
                cancellation.checkCancelled();
                final int count = in.read(buffer, 0, buffer.length);
                if (count < 0) {
                    break;
                }
                if (count == 0) {
                    continue;
                }
                for (int index = 0; index < count; index++) {
                    final char value = buffer[index];
                    if (value == '\n') {
                        overlong = finishLine(line, overlong, decoder, cancellation);
                    } else if (!overlong) {
                        line.append(value);
                        if (line.length() > maxLineLength
                                && (line.length() - maxLineLength > 1 || value != '\r')) {
                            line.setLength(0);
                            overlong = true;
                        }
                    }
                }
            }
        } catch (final IOException exception) {
            throw new UncheckedIOException(exception);
        }
        if (overlong || !line.isEmpty()) {
            finishLine(line, overlong, decoder, cancellation);
        }
        return decoder.result();
    }

    /**
     * Finishes one physical line, strips its framing carriage return and dispatches non-empty content.
     *
     * @param line bounded line buffer
     * @param overlong whether the line exceeded its configured bound
     * @param decoder stream decoder and counters
     * @param cancellation token checked before all physical-line work
     * @return always {@code false}, ready for the next line
     */
    private static boolean finishLine(@NotNull final StringBuilder line,
            final boolean overlong,
            @NotNull final Decoder decoder,
            @NotNull final Cancellation cancellation) {
        cancellation.checkCancelled();
        if (overlong) {
            decoder.malformedRecords++;
            line.setLength(0);
            return false;
        }
        if (!line.isEmpty() && line.charAt(line.length() - 1) == '\r') {
            line.setLength(line.length() - 1);
        }
        if (!line.isEmpty()) {
            decoder.decode(line.toString());
        }
        line.setLength(0);
        return false;
    }

    /**
     * Holds stream-local output and counters while decoding independent records.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class Decoder {

        /**
         * Source lineage used for span validation.
         */
        @NotNull
        private final SourceMap sources;

        /**
         * Registry used for exact code identity.
         */
        @NotNull
        private final CodeRegistry codes;

        /**
         * Inverse wire-unit mapping.
         */
        @NotNull
        private final IntFunction<SourceId> units;

        /**
         * Restored diagnostics in stream order.
         */
        @NotNull
        private final List<Diagnostic> diagnostics = new ArrayList<>();

        /**
         * Dropped anchored records.
         */
        private int droppedDiagnostics;

        /**
         * Dropped secondary locations.
         */
        private int droppedLocations;

        /**
         * Malformed record count.
         */
        private int malformedRecords;

        /**
         * Skipped non-diagnostic record count.
         */
        private int skippedRecords;

        /**
         * Recreated ad hoc code count.
         */
        private int adHocCodes;

        /**
         * Creates a stream-local decoder.
         *
         * @param sources source lineage
         * @param codes code registry
         * @param units inverse unit mapping
         */
        private Decoder(@NotNull final SourceMap sources,
                @NotNull final CodeRegistry codes,
                @NotNull final IntFunction<SourceId> units) {
            this.sources = sources;
            this.codes = codes;
            this.units = units;
        }

        /**
         * Decodes one non-empty bounded physical line without leaking content failures.
         *
         * @param text physical-line content without framing
         */
        private void decode(@NotNull final String text) {
            final JsonParseResult parsed = Json.read(text, LIMITS);
            if (!parsed.isSuccess() || !(parsed.value() instanceof final JsonObject object)) {
                this.malformedRecords++;
                return;
            }
            final JsonValue typeValue = object.find("type");
            if (!(typeValue instanceof final JsonString type)) {
                this.malformedRecords++;
                return;
            }
            if (!"diagnostic".equals(type.value())) {
                this.skippedRecords++;
                return;
            }
            try {
                if (requireInt(object, "version") != VERSION) {
                    this.malformedRecords++;
                    return;
                }
                final RecordDecoder record = new RecordDecoder(this.sources, this.codes, this.units);
                final Decoded decoded = record.decode(object);
                if (decoded.dropped()) {
                    this.droppedDiagnostics++;
                } else {
                    this.diagnostics.add(Objects.requireNonNull(decoded.diagnostic(), "decoded diagnostic"));
                }
                this.droppedLocations += decoded.droppedLocations();
                this.adHocCodes += decoded.adHocCodes();
            } catch (final RuntimeException failure) {
                this.malformedRecords++;
            }
        }

        /**
         * Freezes all accumulated values.
         *
         * @return immutable public result
         */
        @NotNull
        private JsonLinesReadResult result() {
            return new JsonLinesReadResult(
                    DiagnosticList.of(this.diagnostics),
                    this.droppedDiagnostics,
                    this.droppedLocations,
                    this.malformedRecords,
                    this.skippedRecords,
                    this.adHocCodes);
        }
    }

    /**
     * Decodes one diagnostic record while keeping its lossy counts transactional.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class RecordDecoder {

        /**
         * Source lineage used for span validation.
         */
        @NotNull
        private final SourceMap sources;

        /**
         * Registry used for exact code identity.
         */
        @NotNull
        private final CodeRegistry codes;

        /**
         * Inverse wire-unit mapping.
         */
        @NotNull
        private final IntFunction<SourceId> units;

        /**
         * Record-local dropped secondary location count.
         */
        private int droppedLocations;

        /**
         * Record-local recreated code count.
         */
        private int adHocCodes;

        /**
         * Whether the first primary label was unrestorable.
         */
        private boolean dropDiagnostic;

        /**
         * Creates one transactional record decoder.
         *
         * @param sources source lineage
         * @param codes code registry
         * @param units inverse unit mapping
         */
        private RecordDecoder(@NotNull final SourceMap sources,
                @NotNull final CodeRegistry codes,
                @NotNull final IntFunction<SourceId> units) {
            this.sources = sources;
            this.codes = codes;
            this.units = units;
        }

        /**
         * Rebuilds one diagnostic and every nested value.
         *
         * @param object diagnostic record
         * @return diagnostic or deliberate anchor-drop outcome
         * @throws IllegalArgumentException if the record structure or value vocabulary is malformed
         */
        @NotNull
        private Decoded decode(@NotNull final JsonObject object) {
            final Severity severity = requireEnum(object, "severity", Severity.class);
            final Message message = decodeMessage(object, false);
            Diagnostic.Builder builder = Diagnostic.builder(severity, message);
            final JsonValue codeValue = object.find("code");
            if (codeValue == null) {
                if (object.has("codeSpace")) {
                    throw new IllegalArgumentException("codeSpace without code");
                }
            } else {
                final String id = requireString(codeValue);
                final String spaceKey = requireString(object, "codeSpace");
                final DiagnosticCode code = this.resolveCode(id, spaceKey, severity);
                builder = builder.code(code);
            }
            final JsonValue anchor = object.find("location");
            if (anchor != null && this.decodeLocation(anchor) == null) {
                this.dropDiagnostic = true;
            }
            final JsonArray labels = requireArray(object, "labels");
            boolean primarySeen = false;
            for (final JsonValue value : labels.elements()) {
                final DecodedLabel decoded = this.decodeLabel(requireObject(value));
                final boolean firstPrimary = decoded.style() == LabelStyle.PRIMARY && !primarySeen;
                if (firstPrimary) {
                    primarySeen = true;
                    if (decoded.label() == null) {
                        this.dropDiagnostic = true;
                    }
                }
                if (decoded.label() == null) {
                    if (!firstPrimary) {
                        this.droppedLocations++;
                    }
                } else if (!this.dropDiagnostic) {
                    builder = builder.label(decoded.label());
                }
            }
            for (final Note note : this.decodeNotes(object)) {
                if (!this.dropDiagnostic) {
                    builder = builder.child(note);
                }
            }
            for (final Suggestion suggestion : this.decodeSuggestions(object)) {
                if (!this.dropDiagnostic) {
                    builder = builder.suggest(suggestion);
                }
            }
            for (final TraceFrame frame : this.decodeTrace(object)) {
                if (!this.dropDiagnostic) {
                    builder = builder.trace(frame);
                }
            }
            for (final DiagnosticTag tag : decodeTags(object)) {
                if (!this.dropDiagnostic) {
                    builder = builder.tag(tag);
                }
            }
            final JsonValue payload = object.find("payload");
            if (payload != null && !this.dropDiagnostic) {
                builder = builder.payload(requireString(payload));
            }
            if (this.dropDiagnostic) {
                return new Decoded(null, true, this.droppedLocations, this.adHocCodes);
            }
            return new Decoded(builder.build(), false, this.droppedLocations, this.adHocCodes);
        }

        /**
         * Resolves an exact registered code or recreates one validated ad hoc declaration.
         *
         * <p>The compatible isolation-protocol decoder repeats this reconstruction in
         * {@code de.splatgames.aether.nodes.process.isolation.internal.wire.DiagnosticWireCodec}; change both copies
         * together.
         *
         * @param id wire code id
         * @param spaceKey wire code-space key
         * @param severity effective severity used as the ad hoc default
         * @return registered identity or new ad hoc declaration
         */
        @NotNull
        private DiagnosticCode resolveCode(@NotNull final String id,
                @NotNull final String spaceKey,
                @NotNull final Severity severity) {
            final DiagnosticCode found = this.codes.find(id);
            if (found != null && found.id().equals(id) && found.space().key().equals(spaceKey)) {
                return found;
            }
            final CodeSpace space;
            if ("AN".equals(spaceKey)) {
                space = CodeSpace.FRAMEWORK;
            } else if (id.indexOf(':') >= 0) {
                space = CodeSpace.identifier(spaceKey).build();
            } else {
                space = CodeSpace.numeric(spaceKey).build();
            }
            final DiagnosticCode declared = space.declare(id, severity, AD_HOC_SUMMARY);
            this.adHocCodes++;
            return declared;
        }

        /**
         * Decodes one label, returning an absent label for an unrestorable location.
         *
         * @param object label object
         * @return style and optional rebuilt label
         */
        @NotNull
        private DecodedLabel decodeLabel(@NotNull final JsonObject object) {
            final LabelStyle style = requireEnum(object, "style", LabelStyle.class);
            final Message message = decodeMessage(object, true);
            final Span span = this.decodeLocation(object.require("location"));
            if (span == null) {
                return new DecodedLabel(style, null);
            }
            return new DecodedLabel(style, new Label(span, message, style));
        }

        /**
         * Decodes optional notes and drops only their unrestorable labels.
         *
         * @param object diagnostic object
         * @return notes in wire order
         */
        @NotNull
        private List<Note> decodeNotes(@NotNull final JsonObject object) {
            final JsonArray array = optionalArray(object, "notes");
            if (array == null) {
                return List.of();
            }
            final List<Note> result = new ArrayList<>(array.size());
            for (final JsonValue value : array.elements()) {
                final JsonObject note = requireObject(value);
                final NoteKind kind = requireEnum(note, "kind", NoteKind.class);
                final Message message = decodeMessage(note, false);
                final JsonArray labels = requireArray(note, "labels");
                final List<Label> restored = new ArrayList<>(labels.size());
                for (final JsonValue labelValue : labels.elements()) {
                    final DecodedLabel decoded = this.decodeLabel(requireObject(labelValue));
                    if (decoded.label() == null) {
                        this.droppedLocations++;
                    } else {
                        restored.add(decoded.label());
                    }
                }
                result.add(Note.of(kind, message, restored));
            }
            return result;
        }

        /**
         * Decodes optional suggestions and drops an entire suggestion after one unrestorable edit.
         *
         * @param object diagnostic object
         * @return restorable suggestions in wire order
         */
        @NotNull
        private List<Suggestion> decodeSuggestions(@NotNull final JsonObject object) {
            final JsonArray array = optionalArray(object, "suggestions");
            if (array == null) {
                return List.of();
            }
            final List<Suggestion> result = new ArrayList<>(array.size());
            for (final JsonValue value : array.elements()) {
                final JsonObject suggestion = requireObject(value);
                final Message message = decodeMessage(suggestion, false);
                final Applicability applicability = requireEnum(
                        suggestion, "applicability", Applicability.class);
                final SuggestionStyle style = requireEnum(suggestion, "style", SuggestionStyle.class);
                final JsonArray edits = requireArray(suggestion, "edits");
                final List<TextEdit> restored = new ArrayList<>(edits.size());
                boolean drop = false;
                for (final JsonValue editValue : edits.elements()) {
                    final JsonObject edit = requireObject(editValue);
                    final Span span = this.decodeLocation(edit.require("location"));
                    final String replacement = requireString(edit, "replacement");
                    if (span == null) {
                        drop = true;
                    } else {
                        restored.add(new TextEdit(span, replacement));
                    }
                }
                if (drop) {
                    this.droppedLocations++;
                } else {
                    result.add(Suggestion.of(message, applicability, restored).withStyle(style));
                }
            }
            return result;
        }

        /**
         * Decodes optional trace frames, retaining frames whose location is unrestorable with a null span.
         *
         * @param object diagnostic object
         * @return trace frames in wire order
         */
        @NotNull
        private List<TraceFrame> decodeTrace(@NotNull final JsonObject object) {
            final JsonArray array = optionalArray(object, "trace");
            if (array == null) {
                return List.of();
            }
            final List<TraceFrame> result = new ArrayList<>(array.size());
            for (final JsonValue value : array.elements()) {
                final JsonObject frame = requireObject(value);
                final Message message = decodeMessage(frame, false);
                final JsonValue location = frame.find("location");
                final Span span = location == null ? null : this.decodeLocation(location);
                if (location != null && span == null) {
                    this.droppedLocations++;
                }
                result.add(new TraceFrame(message, span));
            }
            return result;
        }

        /**
         * Restores a model span from {@code original} when present, otherwise from the location itself.
         *
         * @param value location candidate
         * @return live in-range span, or {@code null} when unresolvable
         * @throws IllegalArgumentException if the location structure is malformed
         */
        @Nullable
        private Span decodeLocation(@NotNull final JsonValue value) {
            final JsonObject location = requireObject(value);
            final JsonValue invalid = location.find("invalidSpan");
            if (invalid != null) {
                if (!(invalid instanceof final JsonBoolean flag)) {
                    throw new IllegalArgumentException("invalidSpan is not boolean");
                }
                if (flag.value()) {
                    return null;
                }
            }
            final JsonObject coordinates;
            final JsonValue original = location.find("original");
            if (original == null) {
                coordinates = location;
            } else {
                coordinates = requireObject(original);
            }
            final Integer number = findInt(coordinates, "unit");
            final Integer start = findInt(coordinates, "start");
            final Integer end = findInt(coordinates, "end");
            if (number == null || start == null || end == null || number < 0 || start < 0 || end < start) {
                return null;
            }
            final SourceId id = this.units.apply(number);
            if (id == null) {
                return null;
            }
            final SourceUnit unit = this.sources.findUnit(id);
            if (unit == null || end > unit.length()) {
                return null;
            }
            return new Span(id, start, end);
        }
    }

    /**
     * Decodes a required or nullable message with optional template metadata.
     *
     * @param object containing object
     * @param nullable whether explicit JSON null is accepted
     * @return rebuilt message, or {@code null} for an accepted null
     * @throws IllegalArgumentException if the message structure or template is malformed
     */
    @Nullable
    private static Message decodeMessage(@NotNull final JsonObject object, final boolean nullable) {
        final JsonValue plainValue = object.require("message");
        if (plainValue == JsonNull.INSTANCE) {
            if (!nullable || object.has("template") || object.has("args")) {
                throw new IllegalArgumentException("invalid null message");
            }
            return null;
        }
        requireString(plainValue);
        final JsonValue templateValue = object.find("template");
        if (templateValue == null) {
            if (object.has("args")) {
                throw new IllegalArgumentException("args without template");
            }
            return Message.text(requireString(plainValue));
        }
        final String template = requireString(templateValue);
        final JsonArray rawArgs = requireArray(object, "args");
        final List<Arg> args = new ArrayList<>(rawArgs.size());
        for (final JsonValue value : rawArgs.elements()) {
            final JsonObject argument = requireObject(value);
            args.add(new Arg(
                    requireString(argument, "name"),
                    requireString(argument, "value"),
                    requireEnum(argument, "kind", ArgKind.class)));
        }
        return MessageTemplate.of(template).bind(args);
    }

    /**
     * Decodes optional diagnostic tags in wire order.
     *
     * @param object diagnostic object
     * @return tags in wire order
     * @throws IllegalArgumentException if a tag value is malformed or unknown
     */
    @NotNull
    private static List<DiagnosticTag> decodeTags(@NotNull final JsonObject object) {
        final JsonArray array = optionalArray(object, "tags");
        if (array == null) {
            return List.of();
        }
        final List<DiagnosticTag> result = new ArrayList<>(array.size());
        for (final JsonValue value : array.elements()) {
            final String spelling = requireString(value);
            final DiagnosticTag tag = WireNames.parse(DiagnosticTag.class, spelling);
            if (tag == null) {
                throw new IllegalArgumentException("unknown diagnostic tag");
            }
            result.add(tag);
        }
        return result;
    }

    /**
     * Requires an object value.
     *
     * @param value candidate JSON value
     * @return object value
     * @throws IllegalArgumentException if the candidate is not an object
     */
    @NotNull
    private static JsonObject requireObject(@NotNull final JsonValue value) {
        if (value instanceof final JsonObject object) {
            return object;
        }
        throw new IllegalArgumentException("object required");
    }

    /**
     * Requires a string member.
     *
     * @param object containing object
     * @param name member name
     * @return decoded string
     * @throws IllegalArgumentException if absent or not a string
     */
    @NotNull
    private static String requireString(@NotNull final JsonObject object, @NotNull final String name) {
        return requireString(object.require(name));
    }

    /**
     * Requires a string value.
     *
     * @param value candidate value
     * @return decoded string
     * @throws IllegalArgumentException if not a string
     */
    @NotNull
    private static String requireString(@NotNull final JsonValue value) {
        if (value instanceof final JsonString string) {
            return string.value();
        }
        throw new IllegalArgumentException("string required");
    }

    /**
     * Requires an array member.
     *
     * @param object containing object
     * @param name member name
     * @return decoded array
     * @throws IllegalArgumentException if absent or not an array
     */
    @NotNull
    private static JsonArray requireArray(@NotNull final JsonObject object, @NotNull final String name) {
        final JsonValue value = object.require(name);
        if (value instanceof final JsonArray array) {
            return array;
        }
        throw new IllegalArgumentException("array required");
    }

    /**
     * Finds an optional array member.
     *
     * @param object containing object
     * @param name member name
     * @return decoded array, or {@code null} when absent
     * @throws IllegalArgumentException if present but not an array
     */
    @Nullable
    private static JsonArray optionalArray(@NotNull final JsonObject object, @NotNull final String name) {
        final JsonValue value = object.find(name);
        if (value == null) {
            return null;
        }
        if (value instanceof final JsonArray array) {
            return array;
        }
        throw new IllegalArgumentException("array required");
    }

    /**
     * Requires an exact integer member.
     *
     * @param object containing object
     * @param name member name
     * @return exact integer
     * @throws IllegalArgumentException if absent, non-numeric or non-integral
     */
    private static int requireInt(@NotNull final JsonObject object, @NotNull final String name) {
        final Integer value = findInt(object, name);
        if (value == null) {
            throw new IllegalArgumentException("integer required");
        }
        return value;
    }

    /**
     * Finds an exactly representable integer member.
     *
     * @param object containing object
     * @param name member name
     * @return exact integer, or {@code null} for absence or non-integer content
     */
    @Nullable
    private static Integer findInt(@NotNull final JsonObject object, @NotNull final String name) {
        final JsonValue value = object.find(name);
        if (!(value instanceof final JsonNumber number)) {
            return null;
        }
        try {
            return number.intValueExact();
        } catch (final ArithmeticException failure) {
            return null;
        }
    }

    /**
     * Requires one enum member using the shared kebab spelling.
     *
     * @param <E> enum type
     * @param object containing object
     * @param name member name
     * @param type enum class
     * @return decoded enum constant
     * @throws IllegalArgumentException if absent or unknown
     */
    @NotNull
    private static <E extends Enum<E>> E requireEnum(@NotNull final JsonObject object,
            @NotNull final String name,
            @NotNull final Class<E> type) {
        final String spelling = requireString(object, name);
        final E result = WireNames.parse(type, spelling);
        if (result == null) {
            throw new IllegalArgumentException("unknown enum spelling");
        }
        return result;
    }

    /**
     * Stores one successful or deliberately dropped diagnostic decode.
     *
     * @param diagnostic restored diagnostic, or {@code null} when dropped
     * @param dropped whether the diagnostic anchor was unrestorable
     * @param droppedLocations record-local dropped secondary count
     * @param adHocCodes record-local recreated code count
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record Decoded(@Nullable Diagnostic diagnostic,
            boolean dropped,
            int droppedLocations,
            int adHocCodes) {
    }

    /**
     * Carries a decoded label style even when its location is unrestorable.
     *
     * @param style decoded style
     * @param label rebuilt label, or {@code null}
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record DecodedLabel(@NotNull LabelStyle style, @Nullable Label label) {
    }
}
