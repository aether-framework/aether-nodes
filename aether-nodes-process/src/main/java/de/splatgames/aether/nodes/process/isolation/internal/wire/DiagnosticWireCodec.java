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

package de.splatgames.aether.nodes.process.isolation.internal.wire;

import de.splatgames.aether.nodes.diagnostic.Diagnostic;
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
import de.splatgames.aether.nodes.json.JsonArray;
import de.splatgames.aether.nodes.json.JsonNull;
import de.splatgames.aether.nodes.json.JsonObject;
import de.splatgames.aether.nodes.json.JsonString;
import de.splatgames.aether.nodes.json.JsonValue;
import de.splatgames.aether.nodes.json.codec.JsonCodec;
import de.splatgames.aether.nodes.json.codec.JsonCodecs;
import de.splatgames.aether.nodes.json.codec.JsonDecodeException;
import de.splatgames.aether.nodes.json.codec.JsonFields;
import de.splatgames.aether.nodes.process.isolation.IsolationProtocol;
import de.splatgames.aether.nodes.source.SourceMap;
import de.splatgames.aether.nodes.source.SourceUnit;
import de.splatgames.aether.nodes.source.Span;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * Converts diagnostics to and from the isolation protocol's source-key wire form.
 *
 * <p>Encoding maps worker spans to the first matching host source key and drops only shapes whose locations cannot be
 * represented safely. Every encoded span must belong to the retained source-map lineage: {@link Span} retains only a
 * lineage-local {@code SourceId}, so a span from another map with the same index cannot be distinguished safely.
 * Decoding validates every location against its registered source text. The retained source mapping and code registry
 * are immutable snapshots or immutable values; codec instances are thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class DiagnosticWireCodec implements JsonCodec<Diagnostic> {

    /**
     * Summary attached to a valid wire code absent from the supplied registry.
     */
    private static final String AD_HOC_SUMMARY = "code reported by an isolated worker";

    /**
     * Codec for fixed-depth arrays whose elements are decoded explicitly.
     */
    @NotNull
    private static final JsonCodec<List<JsonValue>> RAW_LIST = JsonCodecs.listOf(JsonCodecs.RAW);

    /**
     * Source key mapping retained in preferred encoding order.
     */
    @NotNull
    private final Map<String, SourceUnit> sourcesByKey;

    /**
     * Shared map used for expansion-to-file mapping, or {@code null} when no sources were registered.
     */
    @Nullable
    private final SourceMap sourceMap;

    /**
     * Registry used to preserve known diagnostic-code identity.
     */
    @NotNull
    private final CodeRegistry codes;

    /**
     * Copies one already validated source-key mapping.
     *
     * @param sourcesByKey ordered source mapping
     * @param codes code registry
     * @throws NullPointerException if an argument, key or value is {@code null}
     */
    public DiagnosticWireCodec(@NotNull final Map<String, SourceUnit> sourcesByKey,
            @NotNull final CodeRegistry codes) {
        Objects.requireNonNull(sourcesByKey, "sourcesByKey");
        final LinkedHashMap<String, SourceUnit> copy = new LinkedHashMap<>();
        SourceMap map = null;
        for (final Map.Entry<String, SourceUnit> entry : sourcesByKey.entrySet()) {
            final String key = Objects.requireNonNull(entry.getKey(), "sourcesByKey contains null key");
            final SourceUnit unit = Objects.requireNonNull(entry.getValue(), "sourcesByKey contains null value");
            copy.put(key, unit);
            if (map == null) {
                map = unit.map();
            }
        }
        this.sourcesByKey = Collections.unmodifiableMap(copy);
        this.sourceMap = map;
        this.codes = Objects.requireNonNull(codes, "codes");
    }

    /**
     * Encodes every representable diagnostic part in fixed protocol order.
     *
     * @param value the diagnostic
     * @return the immutable wire object
     * @throws NullPointerException if {@code value} is {@code null}
     */
    @NotNull
    @Override
    public JsonValue encode(@NotNull final Diagnostic value) {
        Objects.requireNonNull(value, "value");
        final JsonObject.Builder builder = JsonObject.builder().put("severity", severityName(value.severity()));
        final DiagnosticCode code = value.code();
        if (code != null) {
            builder.put("code", code.id()).put("codeSpace", code.space().key());
        }
        putMessage(builder, value.message());
        final JsonObject anchor = encodeAnchor(value.labels());
        if (anchor != null) {
            builder.put("location", anchor);
        }
        final List<JsonValue> labels = encodeDiagnosticLabels(value.labels());
        putArrayIfNotEmpty(builder, "labels", labels);
        putArrayIfNotEmpty(builder, "notes", encodeNotes(value.notes()));
        putArrayIfNotEmpty(builder, "suggestions", encodeSuggestions(value.suggestions()));
        putArrayIfNotEmpty(builder, "trace", encodeTrace(value.trace()));
        putArrayIfNotEmpty(builder, "tags", encodeTags(value.tags()));
        if (value.payload() != null) {
            builder.put("payload", value.payload());
        }
        return builder.build();
    }

    /**
     * Decodes one diagnostic and converts every malformed model construction into a path-aware decode failure.
     *
     * @param json the candidate wire value
     * @return the decoded diagnostic
     * @throws NullPointerException if {@code json} is {@code null}
     * @throws JsonDecodeException if any wire part is invalid
     */
    @NotNull
    @Override
    public Diagnostic decode(@NotNull final JsonValue json) {
        Objects.requireNonNull(json, "json");
        try {
            return this.decodeDiagnostic(json);
        } catch (final JsonDecodeException failure) {
            throw failure;
        } catch (final IllegalArgumentException | NullPointerException failure) {
            throw new JsonDecodeException(stableReason(failure));
        }
    }

    /**
     * Decodes one validated object into the complete diagnostic model.
     *
     * @param json the candidate wire value
     * @return the decoded diagnostic
     */
    @NotNull
    private Diagnostic decodeDiagnostic(@NotNull final JsonValue json) {
        final JsonObject object = JsonFields.requireObject(json);
        final Severity severity = decodeSeverityField(object, "severity");
        final Message message = this.decodeRequiredMessage(object);
        Diagnostic.Builder builder = Diagnostic.builder(severity, message);
        final String codeId = JsonFields.find(object, "code", JsonCodecs.STRING);
        if (codeId != null) {
            final String spaceKey = JsonFields.require(object, "codeSpace", JsonCodecs.STRING);
            try {
                builder = builder.code(this.resolveCode(codeId, spaceKey, severity));
            } catch (final IllegalArgumentException failure) {
                throw new JsonDecodeException(stableReason(failure)).within("code");
            }
        }
        final JsonValue location = object.find("location");
        if (location != null) {
            try {
                this.decodeLocation(location);
            } catch (final JsonDecodeException failure) {
                throw failure.within("location");
            }
        }
        for (final Label label : this.decodeLabels(object, "labels", false)) {
            builder = builder.label(label);
        }
        for (final Note note : this.decodeNotes(object)) {
            builder = builder.child(note);
        }
        for (final Suggestion suggestion : this.decodeSuggestions(object)) {
            builder = builder.suggest(suggestion);
        }
        for (final TraceFrame frame : this.decodeTrace(object)) {
            builder = builder.trace(frame);
        }
        for (final DiagnosticTag tag : decodeTags(object)) {
            builder = builder.tag(tag);
        }
        final String payload = JsonFields.find(object, "payload", JsonCodecs.STRING);
        if (payload != null) {
            builder = builder.payload(payload);
        }
        try {
            return builder.build();
        } catch (final IllegalArgumentException failure) {
            final String field = failure.getMessage() != null && failure.getMessage().contains("payload")
                    ? "payload"
                    : "labels";
            throw new JsonDecodeException(stableReason(failure)).within(field);
        }
    }

    /**
     * Resolves an exact registered code or creates a validated ad hoc code.
     *
     * <p>The diagnostic-log reader repeats this reconstruction in
     * {@code de.splatgames.aether.nodes.driver.report.JsonLinesDiagnosticReader}; change both copies together.
     *
     * @param id wire code id
     * @param spaceKey wire code-space key
     * @param severity effective wire severity used as the ad hoc default
     * @return the registered identity or a new ad hoc code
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
        return space.declare(id, severity, AD_HOC_SUMMARY);
    }

    /**
     * Encodes the first primary label that has a representable location.
     *
     * @param labels diagnostic labels in presentation order
     * @return the location object, or {@code null} when no primary survives
     */
    @Nullable
    private JsonObject encodeAnchor(@NotNull final List<Label> labels) {
        for (final Label label : labels) {
            if (label.style() == LabelStyle.PRIMARY) {
                final JsonObject location = this.encodeLocation(label.span());
                if (location != null) {
                    return location;
                }
            }
        }
        return null;
    }

    /**
     * Encodes representable labels and drops all of them when no primary location survives.
     *
     * @param labels source labels in presentation order
     * @return encoded label objects
     */
    @NotNull
    private List<JsonValue> encodeDiagnosticLabels(@NotNull final List<Label> labels) {
        final List<JsonValue> encoded = new ArrayList<>();
        boolean primary = false;
        for (final Label label : labels) {
            final JsonObject location = this.encodeLocation(label.span());
            if (location != null) {
                encoded.add(encodeLabel(label, location));
                primary |= label.style() == LabelStyle.PRIMARY;
            }
        }
        return primary ? List.copyOf(encoded) : List.of();
    }

    /**
     * Encodes all notes while dropping only unrepresentable note labels.
     *
     * @param notes flat note children
     * @return encoded note objects
     */
    @NotNull
    private List<JsonValue> encodeNotes(@NotNull final List<Note> notes) {
        final List<JsonValue> encoded = new ArrayList<>(notes.size());
        for (final Note note : notes) {
            final JsonObject.Builder builder = JsonObject.builder().put("kind", noteKindName(note.kind()));
            putMessage(builder, note.message());
            final List<JsonValue> labels = new ArrayList<>();
            for (final Label label : note.labels()) {
                final JsonObject location = this.encodeLocation(label.span());
                if (location != null) {
                    labels.add(encodeLabel(label, location));
                }
            }
            builder.put("labels", JsonArray.of(labels));
            encoded.add(builder.build());
        }
        return List.copyOf(encoded);
    }

    /**
     * Encodes suggestions and drops an entire suggestion when any edit location is unrepresentable.
     *
     * @param suggestions fix alternatives
     * @return encoded suggestion objects
     */
    @NotNull
    private List<JsonValue> encodeSuggestions(@NotNull final List<Suggestion> suggestions) {
        final List<JsonValue> encoded = new ArrayList<>(suggestions.size());
        for (final Suggestion suggestion : suggestions) {
            final JsonObject value = this.encodeSuggestion(suggestion);
            if (value != null) {
                encoded.add(value);
            }
        }
        return List.copyOf(encoded);
    }

    /**
     * Encodes one suggestion only when every edit location is representable.
     *
     * @param suggestion the suggestion
     * @return encoded object, or {@code null} when an edit cannot be mapped
     */
    @Nullable
    private JsonObject encodeSuggestion(@NotNull final Suggestion suggestion) {
        final List<JsonValue> edits = new ArrayList<>(suggestion.edits().size());
        for (final TextEdit edit : suggestion.edits()) {
            final JsonObject location = this.encodeEditLocation(edit.span());
            if (location == null) {
                return null;
            }
            edits.add(JsonObject.builder()
                    .put("location", location)
                    .put("replacement", edit.replacement())
                    .build());
        }
        final JsonObject.Builder builder = JsonObject.builder();
        putMessage(builder, suggestion.message());
        return builder
                .put("applicability", applicabilityName(suggestion.applicability()))
                .put("style", suggestionStyleName(suggestion.style()))
                .put("edits", JsonArray.of(edits))
                .build();
    }

    /**
     * Encodes trace frames while retaining a locationless frame when mapping fails.
     *
     * @param frames innermost-first trace frames
     * @return encoded frame objects
     */
    @NotNull
    private List<JsonValue> encodeTrace(@NotNull final List<TraceFrame> frames) {
        final List<JsonValue> encoded = new ArrayList<>(frames.size());
        for (final TraceFrame frame : frames) {
            final JsonObject.Builder builder = JsonObject.builder();
            putMessage(builder, frame.description());
            if (frame.span() != null) {
                final JsonObject location = this.encodeLocation(frame.span());
                if (location != null) {
                    builder.put("location", location);
                }
            }
            encoded.add(builder.build());
        }
        return List.copyOf(encoded);
    }

    /**
     * Encodes diagnostic tags in their stable set iteration order.
     *
     * @param tags diagnostic tags
     * @return encoded strings
     */
    @NotNull
    private static List<JsonValue> encodeTags(@NotNull final java.util.Set<DiagnosticTag> tags) {
        final List<JsonValue> encoded = new ArrayList<>(tags.size());
        for (final DiagnosticTag tag : tags) {
            encoded.add(new JsonString(tagName(tag)));
        }
        return List.copyOf(encoded);
    }

    /**
     * Encodes one label with an already mapped location.
     *
     * @param label the source label
     * @param location its mapped location
     * @return encoded label object
     */
    @NotNull
    private static JsonObject encodeLabel(@NotNull final Label label, @NotNull final JsonObject location) {
        final JsonObject.Builder builder = JsonObject.builder().put("style", labelStyleName(label.style()));
        if (label.message() == null) {
            builder.put("message", JsonNull.INSTANCE);
        } else {
            putMessage(builder, label.message());
        }
        return builder.put("location", location).build();
    }

    /**
     * Adds plain text and optional structured-template members to an object builder.
     *
     * @param builder destination builder
     * @param message structured message
     */
    private static void putMessage(@NotNull final JsonObject.Builder builder, @NotNull final Message message) {
        builder.put("message", truncate(message.toPlainString()));
        if (message instanceof final Message.Formatted formatted) {
            builder.put("template", formatted.template().pattern());
            final List<JsonValue> args = new ArrayList<>(formatted.args().size());
            for (final Arg argument : formatted.args()) {
                args.add(JsonObject.builder()
                        .put("name", argument.name())
                        .put("value", truncate(argument.value()))
                        .put("kind", argKindName(argument.kind()))
                        .build());
            }
            builder.put("args", JsonArray.of(args));
        }
    }

    /**
     * Adds a non-empty JSON array under one member name.
     *
     * @param builder destination builder
     * @param name member name
     * @param values encoded values
     */
    private static void putArrayIfNotEmpty(@NotNull final JsonObject.Builder builder,
            @NotNull final String name,
            @NotNull final List<JsonValue> values) {
        if (!values.isEmpty()) {
            builder.put(name, JsonArray.of(values));
        }
    }

    /**
     * Maps one edit span only through an exact spelling transformation.
     *
     * <p>Labels may safely use a whole expansion call site, but an edit must retain its exact replacement range. A
     * synthesized or collapsed expansion range is therefore unencodable rather than widened to a host call site.
     *
     * @param span worker edit span
     * @return encoded location, or {@code null} when no exact host spelling exists
     */
    @Nullable
    private JsonObject encodeEditLocation(@NotNull final Span span) {
        final KeyedSpan direct = this.findHostSpan(span);
        if (direct != null) {
            return direct.toJson();
        }
        if (this.sourceMap == null || this.sourceMap.findUnit(span.unit()) == null) {
            return null;
        }
        final Span spelling;
        try {
            spelling = this.sourceMap.spelling(span);
        } catch (final IllegalArgumentException | IndexOutOfBoundsException failure) {
            return null;
        }
        if (spelling.end() - spelling.start() != span.end() - span.start()) {
            return null;
        }
        final KeyedSpan host = this.findHostSpan(spelling);
        return host == null ? null : host.toJson();
    }

    /**
     * Maps one worker span to a host source-key location.
     *
     * @param span worker span
     * @return encoded location, or {@code null} when the span cannot be represented
     */
    @Nullable
    private JsonObject encodeLocation(@NotNull final Span span) {
        final KeyedSpan direct = this.findHostSpan(span);
        if (direct != null) {
            return direct.toJson();
        }
        if (this.sourceMap == null || this.sourceMap.findUnit(span.unit()) == null) {
            return null;
        }
        final Span mapped;
        try {
            mapped = this.sourceMap.fileRange(span);
        } catch (final IllegalArgumentException | IndexOutOfBoundsException failure) {
            return null;
        }
        if (mapped == null) {
            return null;
        }
        final KeyedSpan host = this.findHostSpan(mapped);
        return host == null ? null : host.toJson();
    }

    /**
     * Finds the first host key whose unit id equals a bounded span's unit id.
     *
     * @param span candidate span
     * @return keyed span, or {@code null} when no sent source matches
     */
    @Nullable
    private KeyedSpan findHostSpan(@NotNull final Span span) {
        for (final Map.Entry<String, SourceUnit> entry : this.sourcesByKey.entrySet()) {
            final SourceUnit unit = entry.getValue();
            if (unit.id().equals(span.unit()) && span.start() >= 0 && span.end() <= unit.length()) {
                return new KeyedSpan(entry.getKey(), span);
            }
        }
        return null;
    }

    /**
     * Decodes the required diagnostic headline, including optional template metadata.
     *
     * @param object diagnostic object
     * @return decoded message
     */
    @NotNull
    private Message decodeRequiredMessage(@NotNull final JsonObject object) {
        final String plain = JsonFields.require(object, "message", JsonCodecs.STRING);
        return this.decodeMessageMetadata(object, plain);
    }

    /**
     * Decodes optional label text, accepting only an explicit JSON null or string.
     *
     * @param object label object
     * @return decoded message, or {@code null}
     */
    @Nullable
    private Message decodeNullableMessage(@NotNull final JsonObject object) {
        final JsonValue value = object.require("message");
        if (value == JsonNull.INSTANCE) {
            if (object.has("template")) {
                throw new JsonDecodeException("null message cannot carry a template").within("template");
            }
            return null;
        }
        final String plain;
        try {
            plain = JsonCodecs.STRING.decode(value);
        } catch (final JsonDecodeException failure) {
            throw failure.within("message");
        }
        return this.decodeMessageMetadata(object, plain);
    }

    /**
     * Rebuilds a text or formatted message from already type-checked plain text.
     *
     * @param object containing object
     * @param plain type-checked plain message text
     * @return decoded structured message
     */
    @NotNull
    private Message decodeMessageMetadata(@NotNull final JsonObject object, @NotNull final String plain) {
        final String template = JsonFields.find(object, "template", JsonCodecs.STRING);
        if (template == null) {
            return Message.text(truncate(plain));
        }
        final List<JsonValue> rawArgs = JsonFields.require(object, "args", RAW_LIST);
        final List<Arg> args = new ArrayList<>(rawArgs.size());
        for (int index = 0; index < rawArgs.size(); index++) {
            try {
                args.add(decodeArg(rawArgs.get(index)));
            } catch (final JsonDecodeException failure) {
                throw failure.within(Integer.toString(index)).within("args");
            } catch (final IllegalArgumentException | NullPointerException failure) {
                throw new JsonDecodeException(stableReason(failure))
                        .within(Integer.toString(index))
                        .within("args");
            }
        }
        try {
            return MessageTemplate.of(template).bind(args);
        } catch (final IllegalArgumentException | NullPointerException failure) {
            throw new JsonDecodeException(stableReason(failure)).within("template");
        }
    }

    /**
     * Decodes one formatted-message argument.
     *
     * @param json candidate argument object
     * @return decoded argument
     */
    @NotNull
    private static Arg decodeArg(@NotNull final JsonValue json) {
        final JsonObject object = JsonFields.requireObject(json);
        final String name = JsonFields.require(object, "name", JsonCodecs.STRING);
        final String value = truncate(JsonFields.require(object, "value", JsonCodecs.STRING));
        final ArgKind kind = decodeArgKindField(object, "kind");
        return new Arg(name, value, kind);
    }

    /**
     * Decodes an optional or required label array.
     *
     * @param object containing object
     * @param member member name
     * @param required whether absence is an error
     * @return decoded labels
     */
    @NotNull
    private List<Label> decodeLabels(@NotNull final JsonObject object,
            @NotNull final String member,
            final boolean required) {
        final List<JsonValue> raw = required
                ? JsonFields.require(object, member, RAW_LIST)
                : JsonFields.find(object, member, RAW_LIST);
        if (raw == null) {
            return List.of();
        }
        final List<Label> labels = new ArrayList<>(raw.size());
        for (int index = 0; index < raw.size(); index++) {
            try {
                labels.add(this.decodeLabel(raw.get(index)));
            } catch (final JsonDecodeException failure) {
                throw failure.within(Integer.toString(index)).within(member);
            } catch (final IllegalArgumentException | NullPointerException failure) {
                throw new JsonDecodeException(stableReason(failure))
                        .within(Integer.toString(index))
                        .within(member);
            }
        }
        return List.copyOf(labels);
    }

    /**
     * Decodes one source label.
     *
     * @param json candidate label object
     * @return decoded label
     */
    @NotNull
    private Label decodeLabel(@NotNull final JsonValue json) {
        final JsonObject object = JsonFields.requireObject(json);
        final LabelStyle style = decodeLabelStyleField(object, "style");
        final Message message = this.decodeNullableMessage(object);
        final Span span;
        try {
            span = this.decodeLocation(object.require("location"));
        } catch (final JsonDecodeException failure) {
            throw failure.within("location");
        }
        return new Label(span, message, style);
    }

    /**
     * Decodes all optional flat note children.
     *
     * @param object diagnostic object
     * @return decoded notes
     */
    @NotNull
    private List<Note> decodeNotes(@NotNull final JsonObject object) {
        final List<JsonValue> raw = JsonFields.find(object, "notes", RAW_LIST);
        if (raw == null) {
            return List.of();
        }
        final List<Note> notes = new ArrayList<>(raw.size());
        for (int index = 0; index < raw.size(); index++) {
            try {
                final JsonObject note = JsonFields.requireObject(raw.get(index));
                notes.add(Note.of(
                        decodeNoteKindField(note, "kind"),
                        this.decodeRequiredMessage(note),
                        this.decodeLabels(note, "labels", true)));
            } catch (final JsonDecodeException failure) {
                throw failure.within(Integer.toString(index)).within("notes");
            } catch (final IllegalArgumentException | NullPointerException failure) {
                throw new JsonDecodeException(stableReason(failure))
                        .within(Integer.toString(index))
                        .within("notes");
            }
        }
        return List.copyOf(notes);
    }

    /**
     * Decodes all optional suggestions.
     *
     * @param object diagnostic object
     * @return decoded suggestions
     */
    @NotNull
    private List<Suggestion> decodeSuggestions(@NotNull final JsonObject object) {
        final List<JsonValue> raw = JsonFields.find(object, "suggestions", RAW_LIST);
        if (raw == null) {
            return List.of();
        }
        final List<Suggestion> suggestions = new ArrayList<>(raw.size());
        for (int index = 0; index < raw.size(); index++) {
            try {
                suggestions.add(this.decodeSuggestion(raw.get(index)));
            } catch (final JsonDecodeException failure) {
                throw failure.within(Integer.toString(index)).within("suggestions");
            } catch (final IllegalArgumentException | NullPointerException failure) {
                throw new JsonDecodeException(stableReason(failure))
                        .within(Integer.toString(index))
                        .within("suggestions");
            }
        }
        return List.copyOf(suggestions);
    }

    /**
     * Decodes one suggestion and its non-empty edit list.
     *
     * @param json candidate suggestion object
     * @return decoded suggestion
     */
    @NotNull
    private Suggestion decodeSuggestion(@NotNull final JsonValue json) {
        final JsonObject object = JsonFields.requireObject(json);
        final Message message = this.decodeRequiredMessage(object);
        final Applicability applicability = decodeApplicabilityField(object, "applicability");
        final SuggestionStyle style = decodeSuggestionStyleField(object, "style");
        final List<JsonValue> rawEdits = JsonFields.require(object, "edits", RAW_LIST);
        final List<TextEdit> edits = new ArrayList<>(rawEdits.size());
        for (int index = 0; index < rawEdits.size(); index++) {
            try {
                final JsonObject edit = JsonFields.requireObject(rawEdits.get(index));
                final Span location;
                try {
                    location = this.decodeLocation(edit.require("location"));
                } catch (final JsonDecodeException failure) {
                    throw failure.within("location");
                }
                edits.add(new TextEdit(
                        location,
                        JsonFields.require(edit, "replacement", JsonCodecs.STRING)));
            } catch (final JsonDecodeException failure) {
                throw failure.within(Integer.toString(index)).within("edits");
            }
        }
        try {
            return Suggestion.of(message, applicability, edits).withStyle(style);
        } catch (final IllegalArgumentException | NullPointerException failure) {
            throw new JsonDecodeException(stableReason(failure)).within("edits");
        }
    }

    /**
     * Decodes all optional trace frames.
     *
     * @param object diagnostic object
     * @return decoded frames
     */
    @NotNull
    private List<TraceFrame> decodeTrace(@NotNull final JsonObject object) {
        final List<JsonValue> raw = JsonFields.find(object, "trace", RAW_LIST);
        if (raw == null) {
            return List.of();
        }
        final List<TraceFrame> frames = new ArrayList<>(raw.size());
        for (int index = 0; index < raw.size(); index++) {
            try {
                final JsonObject frame = JsonFields.requireObject(raw.get(index));
                final JsonValue rawLocation = frame.find("location");
                final Span location;
                if (rawLocation == null) {
                    location = null;
                } else {
                    try {
                        location = this.decodeLocation(rawLocation);
                    } catch (final JsonDecodeException failure) {
                        throw failure.within("location");
                    }
                }
                frames.add(new TraceFrame(this.decodeRequiredMessage(frame), location));
            } catch (final JsonDecodeException failure) {
                throw failure.within(Integer.toString(index)).within("trace");
            } catch (final IllegalArgumentException | NullPointerException failure) {
                throw new JsonDecodeException(stableReason(failure))
                        .within(Integer.toString(index))
                        .within("trace");
            }
        }
        return List.copyOf(frames);
    }

    /**
     * Decodes optional diagnostic tags.
     *
     * @param object diagnostic object
     * @return decoded tags in wire order
     */
    @NotNull
    private static List<DiagnosticTag> decodeTags(@NotNull final JsonObject object) {
        final List<JsonValue> raw = JsonFields.find(object, "tags", RAW_LIST);
        if (raw == null) {
            return List.of();
        }
        final List<DiagnosticTag> tags = new ArrayList<>(raw.size());
        for (int index = 0; index < raw.size(); index++) {
            try {
                final String name = JsonCodecs.STRING.decode(raw.get(index));
                tags.add(decodeTag(name));
            } catch (final JsonDecodeException failure) {
                throw failure.within(Integer.toString(index)).within("tags");
            }
        }
        return List.copyOf(tags);
    }

    /**
     * Decodes and bounds-checks one wire location.
     *
     * @param json candidate location object
     * @return source span in the registered worker unit
     */
    @NotNull
    private Span decodeLocation(@NotNull final JsonValue json) {
        final JsonObject object = JsonFields.requireObject(json);
        final String key = JsonFields.require(object, "source", JsonCodecs.STRING);
        final SourceUnit unit = this.sourcesByKey.get(key);
        if (unit == null) {
            throw new JsonDecodeException("unknown source key " + key).within("source");
        }
        final int start = JsonFields.require(object, "start", JsonCodecs.INT);
        if (start < 0) {
            throw new JsonDecodeException("source offset must not be negative").within("start");
        }
        final int end = JsonFields.require(object, "end", JsonCodecs.INT);
        if (end < start) {
            throw new JsonDecodeException("source end precedes start").within("end");
        }
        if (end > unit.length()) {
            throw new JsonDecodeException("source end exceeds text length " + unit.length()).within("end");
        }
        return unit.span(start, end);
    }

    /**
     * Truncates one message text without splitting a surrogate pair.
     *
     * @param value source text
     * @return unchanged text or a bounded prefix of at most 4,096 UTF-16 units
     */
    @NotNull
    private static String truncate(@NotNull final String value) {
        if (value.length() <= IsolationProtocol.MAX_MESSAGE_CHARS) {
            return value;
        }
        int end = IsolationProtocol.MAX_MESSAGE_CHARS;
        if (Character.isHighSurrogate(value.charAt(end - 1))
                && Character.isLowSurrogate(value.charAt(end))) {
            end--;
        }
        return value.substring(0, end);
    }

    /**
     * Returns stable non-null failure text for a model-construction exception.
     *
     * @param failure model-construction failure
     * @return its message or exception type
     */
    @NotNull
    private static String stableReason(@NotNull final RuntimeException failure) {
        return failure.getMessage() == null ? failure.getClass().getName() : failure.getMessage();
    }

    /**
     * Decodes one exact severity object member.
     *
     * @param object source object
     * @param member member name
     * @return decoded severity
     * @throws JsonDecodeException if the member is not a known severity
     */
    @NotNull
    private static Severity decodeSeverityField(@NotNull final JsonObject object, @NotNull final String member) {
        final String value = JsonFields.require(object, member, JsonCodecs.STRING);
        try {
            return switch (value) {
                case "hint" -> Severity.HINT;
                case "info" -> Severity.INFO;
                case "warning" -> Severity.WARNING;
                case "error" -> Severity.ERROR;
                case "bug" -> Severity.BUG;
                default -> throw new JsonDecodeException("unknown severity " + value);
            };
        } catch (final JsonDecodeException failure) {
            throw failure.within(member);
        }
    }

    /**
     * Decodes one exact label-style object member.
     *
     * @param object source object
     * @param member member name
     * @return decoded style
     */
    @NotNull
    private static LabelStyle decodeLabelStyleField(@NotNull final JsonObject object,
            @NotNull final String member) {
        final String value = JsonFields.require(object, member, JsonCodecs.STRING);
        return switch (value) {
            case "primary" -> LabelStyle.PRIMARY;
            case "secondary" -> LabelStyle.SECONDARY;
            default -> throw new JsonDecodeException("unknown label style " + value).within(member);
        };
    }

    /**
     * Decodes one exact note-kind object member.
     *
     * @param object source object
     * @param member member name
     * @return decoded kind
     */
    @NotNull
    private static NoteKind decodeNoteKindField(@NotNull final JsonObject object, @NotNull final String member) {
        final String value = JsonFields.require(object, member, JsonCodecs.STRING);
        return switch (value) {
            case "note" -> NoteKind.NOTE;
            case "help" -> NoteKind.HELP;
            default -> throw new JsonDecodeException("unknown note kind " + value).within(member);
        };
    }

    /**
     * Decodes one exact argument-kind object member.
     *
     * @param object source object
     * @param member member name
     * @return decoded kind
     */
    @NotNull
    private static ArgKind decodeArgKindField(@NotNull final JsonObject object, @NotNull final String member) {
        final String value = JsonFields.require(object, member, JsonCodecs.STRING);
        return switch (value) {
            case "text" -> ArgKind.TEXT;
            case "code" -> ArgKind.CODE;
            case "symbol" -> ArgKind.SYMBOL;
            case "type" -> ArgKind.TYPE;
            case "keyword" -> ArgKind.KEYWORD;
            case "path" -> ArgKind.PATH;
            case "number" -> ArgKind.NUMBER;
            default -> throw new JsonDecodeException("unknown argument kind " + value).within(member);
        };
    }

    /**
     * Decodes one exact applicability object member.
     *
     * @param object source object
     * @param member member name
     * @return decoded applicability
     */
    @NotNull
    private static Applicability decodeApplicabilityField(@NotNull final JsonObject object,
            @NotNull final String member) {
        final String value = JsonFields.require(object, member, JsonCodecs.STRING);
        return switch (value) {
            case "machine-applicable" -> Applicability.MACHINE_APPLICABLE;
            case "maybe-incorrect" -> Applicability.MAYBE_INCORRECT;
            case "has-placeholders" -> Applicability.HAS_PLACEHOLDERS;
            case "unspecified" -> Applicability.UNSPECIFIED;
            default -> throw new JsonDecodeException("unknown applicability " + value).within(member);
        };
    }

    /**
     * Decodes one exact suggestion-style object member.
     *
     * @param object source object
     * @param member member name
     * @return decoded style
     */
    @NotNull
    private static SuggestionStyle decodeSuggestionStyleField(@NotNull final JsonObject object,
            @NotNull final String member) {
        final String value = JsonFields.require(object, member, JsonCodecs.STRING);
        return switch (value) {
            case "auto" -> SuggestionStyle.AUTO;
            case "inline" -> SuggestionStyle.INLINE;
            case "diff" -> SuggestionStyle.DIFF;
            case "message-only" -> SuggestionStyle.MESSAGE_ONLY;
            case "tool-only" -> SuggestionStyle.TOOL_ONLY;
            default -> throw new JsonDecodeException("unknown suggestion style " + value).within(member);
        };
    }

    /**
     * Decodes one exact diagnostic tag spelling.
     *
     * @param value wire spelling
     * @return decoded tag
     * @throws JsonDecodeException if the spelling is not a known diagnostic tag
     */
    @NotNull
    private static DiagnosticTag decodeTag(@NotNull final String value) {
        return switch (value) {
            case "unnecessary" -> DiagnosticTag.UNNECESSARY;
            case "deprecated" -> DiagnosticTag.DEPRECATED;
            default -> throw new JsonDecodeException("unknown diagnostic tag " + value);
        };
    }

    /**
     * Returns the wire spelling of a severity.
     *
     * @param severity severity value
     * @return wire spelling
     */
    @NotNull
    private static String severityName(@NotNull final Severity severity) {
        return switch (severity) {
            case HINT -> "hint";
            case INFO -> "info";
            case WARNING -> "warning";
            case ERROR -> "error";
            case BUG -> "bug";
        };
    }

    /**
     * Returns the wire spelling of a label style.
     *
     * @param style label style
     * @return wire spelling
     */
    @NotNull
    private static String labelStyleName(@NotNull final LabelStyle style) {
        return switch (style) {
            case PRIMARY -> "primary";
            case SECONDARY -> "secondary";
        };
    }

    /**
     * Returns the wire spelling of a note kind.
     *
     * @param kind note kind
     * @return wire spelling
     */
    @NotNull
    private static String noteKindName(@NotNull final NoteKind kind) {
        return switch (kind) {
            case NOTE -> "note";
            case HELP -> "help";
        };
    }

    /**
     * Returns the wire spelling of an argument kind.
     *
     * @param kind argument kind
     * @return wire spelling
     */
    @NotNull
    private static String argKindName(@NotNull final ArgKind kind) {
        return switch (kind) {
            case TEXT -> "text";
            case CODE -> "code";
            case SYMBOL -> "symbol";
            case TYPE -> "type";
            case KEYWORD -> "keyword";
            case PATH -> "path";
            case NUMBER -> "number";
        };
    }

    /**
     * Returns the wire spelling of suggestion applicability.
     *
     * @param applicability applicability value
     * @return wire spelling
     */
    @NotNull
    private static String applicabilityName(@NotNull final Applicability applicability) {
        return switch (applicability) {
            case MACHINE_APPLICABLE -> "machine-applicable";
            case MAYBE_INCORRECT -> "maybe-incorrect";
            case HAS_PLACEHOLDERS -> "has-placeholders";
            case UNSPECIFIED -> "unspecified";
        };
    }

    /**
     * Returns the wire spelling of a suggestion style.
     *
     * @param style suggestion style
     * @return wire spelling
     */
    @NotNull
    private static String suggestionStyleName(@NotNull final SuggestionStyle style) {
        return switch (style) {
            case AUTO -> "auto";
            case INLINE -> "inline";
            case DIFF -> "diff";
            case MESSAGE_ONLY -> "message-only";
            case TOOL_ONLY -> "tool-only";
        };
    }

    /**
     * Returns the wire spelling of a diagnostic tag.
     *
     * @param tag diagnostic tag
     * @return wire spelling
     */
    @NotNull
    private static String tagName(@NotNull final DiagnosticTag tag) {
        return switch (tag) {
            case UNNECESSARY -> "unnecessary";
            case DEPRECATED -> "deprecated";
        };
    }

    /**
     * Couples one host source key with a span already validated against that source.
     *
     * @param key host source key
     * @param span bounded source span
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record KeyedSpan(@NotNull String key, @NotNull Span span) {

        /**
         * Rejects missing components.
         *
         * @throws NullPointerException if a component is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        private KeyedSpan {
            Objects.requireNonNull(key, "key");
            Objects.requireNonNull(span, "span");
        }

        /**
         * Encodes source key and UTF-16 offsets in protocol order.
         *
         * @return location object
         */
        @NotNull
        private JsonObject toJson() {
            return JsonObject.builder()
                    .put("source", this.key)
                    .put("start", this.span.start())
                    .put("end", this.span.end())
                    .build();
        }
    }
}
