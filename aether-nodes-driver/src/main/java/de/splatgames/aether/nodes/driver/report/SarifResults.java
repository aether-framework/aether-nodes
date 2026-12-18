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
import de.splatgames.aether.nodes.diagnostic.LabelStyle;
import de.splatgames.aether.nodes.diagnostic.Note;
import de.splatgames.aether.nodes.diagnostic.Severity;
import de.splatgames.aether.nodes.diagnostic.TraceFrame;
import de.splatgames.aether.nodes.diagnostic.code.DiagnosticCode;
import de.splatgames.aether.nodes.diagnostic.message.Arg;
import de.splatgames.aether.nodes.diagnostic.message.Message;
import de.splatgames.aether.nodes.diagnostic.render.OriginFrame;
import de.splatgames.aether.nodes.diagnostic.render.Provenance;
import de.splatgames.aether.nodes.diagnostic.suggest.Suggestion;
import de.splatgames.aether.nodes.diagnostic.suggest.TextEdit;
import de.splatgames.aether.nodes.json.JsonWriter;
import de.splatgames.aether.nodes.source.SourceMap;
import de.splatgames.aether.nodes.source.Span;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Freezes diagnostics into source-independent SARIF result descriptions and serializes them.
 *
 * <p>The helper is package-private because its records are an internal buffer representation for
 * {@link SarifLogWriter}. Every source-dependent string, region and relationship is captured during
 * {@link #freeze(Diagnostic, SourceMap, SarifOptions)}; writing a closed log never consults the source map.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class SarifResults {

    /**
     * SARIF fingerprint property name and algorithm version.
     */
    @NotNull
    private static final String FINGERPRINT_KEY = "aetherNodes/v1";

    /**
     * Prevents construction of the helper namespace.
     */
    private SarifResults() {
    }

    /**
     * Freezes one diagnostic and all source-dependent report data.
     *
     * @param diagnostic diagnostic model
     * @param sources live source map
     * @param options output options
     * @return immutable result description
     */
    @NotNull
    static Result freeze(@NotNull final Diagnostic diagnostic,
            @NotNull final SourceMap sources,
            @NotNull final SarifOptions options) {
        final MessageData message = message(diagnostic, options.markdownMessages());
        final Span anchorSpan = diagnostic.anchorSpan();
        final SarifLocations.ResolvedLocation resolved = anchorSpan == null
                ? null : SarifLocations.resolve(anchorSpan, sources, options);
        final SarifLocations.Location anchor = resolved == null ? null : resolved.location();
        final RelatedData related = relatedLocations(diagnostic, anchorSpan, resolved, sources, options);
        final List<StackFrame> stack = stack(diagnostic.trace(), sources, options);
        final List<Fix> fixes = fixes(diagnostic.suggestions(), sources, options);
        final String fingerprint = options.fingerprints()
                ? SarifFingerprint.compute(
                        diagnostic.code(),
                        diagnostic.message(),
                        anchor == null ? null : anchor.artifact().uri(),
                        anchor == null ? null : anchor.firstLine())
                : null;
        final List<String> tags = tags(diagnostic.tags());
        return new Result(
                diagnostic.code(),
                diagnostic.severity(),
                message,
                anchor,
                related.anchorRelationships(),
                related.locations(),
                stack,
                fixes,
                fingerprint,
                tags,
                diagnostic.payload());
    }

    /**
     * Writes one frozen result using its final sorted rule binding.
     *
     * @param json destination writer
     * @param result frozen result
     * @param binding sorted rule binding, or {@code null} for a codeless result
     * @throws NullPointerException if {@code json} or {@code result} is {@code null}, or if {@code binding} is
     *         {@code null} for a coded result
     */
    static void write(@NotNull final JsonWriter json,
            @NotNull final Result result,
            @Nullable final RuleBinding binding) {
        json.beginObject();
        if (result.code() != null) {
            json.name("ruleId").value(result.code().id());
            if (java.util.Objects.requireNonNull(binding, "rule binding").framework()) {
                json.name("rule").beginObject()
                        .name("id").value(result.code().id())
                        .name("index").value(binding.index())
                        .name("toolComponent").beginObject().name("index").value(0).endObject()
                        .endObject();
            } else {
                json.name("ruleIndex").value(binding.index());
            }
        }
        json.name("level").value(level(result.severity()))
                .name("message");
        writeMessage(json, result.message());
        if (result.anchor() != null) {
            json.name("locations").beginArray();
            writeLocation(json, 0, result.anchor(), null, result.anchorRelationships());
            json.endArray();
        }
        if (!result.relatedLocations().isEmpty()) {
            json.name("relatedLocations").beginArray();
            for (final RelatedLocation related : result.relatedLocations()) {
                writeLocation(json, related.id(), related.location(), related.message(), related.relationships());
            }
            json.endArray();
        }
        if (!result.stack().isEmpty()) {
            writeStack(json, result.stack());
        }
        if (!result.fixes().isEmpty()) {
            writeFixes(json, result.fixes());
        }
        if (result.fingerprint() != null) {
            json.name("partialFingerprints").beginObject()
                    .name(FINGERPRINT_KEY).value(result.fingerprint())
                    .endObject();
        }
        json.name("properties").beginObject()
                .name("aetherSeverity").value(WireNames.kebab(result.severity()));
        if (!result.tags().isEmpty()) {
            json.name("tags").beginArray();
            for (final String tag : result.tags()) {
                json.value(tag);
            }
            json.endArray();
        }
        if (result.payload() != null) {
            json.name("payload").value(result.payload());
        }
        json.endObject().endObject();
    }

    /**
     * Freezes plain and Markdown message forms plus canonical argument values.
     *
     * @param diagnostic source diagnostic
     * @param markdown whether Markdown is enabled
     * @return frozen message data
     */
    @NotNull
    private static MessageData message(@NotNull final Diagnostic diagnostic, final boolean markdown) {
        final StringBuilder text = new StringBuilder(diagnostic.message().toPlainString());
        final StringBuilder markdownText = markdown
                ? new StringBuilder(SarifMarkdown.render(diagnostic.message())) : null;
        for (final Note note : diagnostic.notes()) {
            if (note.labels().isEmpty()) {
                final String prefix = WireNames.kebab(note.kind()) + ": ";
                text.append('\n').append(prefix).append(note.message().toPlainString());
                if (markdownText != null) {
                    markdownText.append('\n').append(prefix).append(SarifMarkdown.render(note.message()));
                }
            }
        }
        return new MessageData(
                escapeMessageText(text.toString()),
                markdownText == null ? null : escapeMessageText(markdownText.toString()),
                arguments(diagnostic.message()));
    }

    /**
     * Orders formatted arguments by template parameter declaration.
     *
     * @param message structured headline
     * @return canonical argument values, or an empty list for plain text
     */
    @NotNull
    private static List<String> arguments(@NotNull final Message message) {
        if (!(message instanceof final Message.Formatted formatted)) {
            return List.of();
        }
        final Map<String, String> values = new LinkedHashMap<>();
        for (final Arg argument : formatted.args()) {
            values.put(argument.name(), argument.value());
        }
        final List<String> result = new ArrayList<>(formatted.template().parameterNames().size());
        for (final String name : formatted.template().parameterNames()) {
            result.add(java.util.Objects.requireNonNull(values.get(name), name));
        }
        return List.copyOf(result);
    }

    /**
     * Escapes literal braces required by SARIF message strings.
     *
     * <p>SARIF reserves {@code {n}} for argument substitution even when {@code arguments} is absent. Every literal
     * brace in rendered text and Markdown therefore becomes a doubled brace before serialization.
     *
     * @param text rendered message text
     * @return text with every opening and closing brace doubled
     * @throws NullPointerException if {@code text} is {@code null}
     */
    @NotNull
    static String escapeMessageText(@NotNull final String text) {
        return java.util.Objects.requireNonNull(text, "text")
                .replace("{", "{{")
                .replace("}", "}}");
    }

    /**
     * Freezes all related locations and include relationships in prescribed order.
     *
     * @param diagnostic source diagnostic
     * @param anchorSpan model anchor span
     * @param resolved resolved anchor and frames
     * @param sources live source map
     * @param options output options
     * @return related locations and anchor relationships
     */
    @NotNull
    private static RelatedData relatedLocations(@NotNull final Diagnostic diagnostic,
            @Nullable final Span anchorSpan,
            @Nullable final SarifLocations.ResolvedLocation resolved,
            @NotNull final SourceMap sources,
            @NotNull final SarifOptions options) {
        final List<RelatedLocation> locations = new ArrayList<>();
        boolean anchorLabelSkipped = false;
        for (final Label label : diagnostic.labels()) {
            if (!anchorLabelSkipped && anchorSpan != null && label.style() == LabelStyle.PRIMARY
                    && label.span().equals(anchorSpan)) {
                anchorLabelSkipped = true;
                continue;
            }
            addRelated(locations, resolvedLocation(label.span(), sources, options),
                    label.message() == null ? null : label.message().toPlainString(), List.of());
        }
        for (final Note note : diagnostic.notes()) {
            for (final Label label : note.labels()) {
                addRelated(locations, resolvedLocation(label.span(), sources, options),
                        note.message().toPlainString(), List.of());
            }
        }
        if (resolved != null) {
            for (final OriginFrame frame : resolved.resolved().expansionFrames()) {
                if (frame.site() != null && Provenance.isEditable(frame.site().unit(), sources)) {
                    addRelated(locations, SarifLocations.physical(frame.site(), sources, options, true),
                            "in this expansion of `" + frame.name() + '`', List.of());
                }
                if (frame.definition() != null && Provenance.isEditable(frame.definition().unit(), sources)) {
                    addRelated(locations, SarifLocations.physical(frame.definition(), sources, options, true),
                            "in the definition of `" + frame.name() + '`', List.of());
                }
            }
        }
        final List<Integer> includeIds = new ArrayList<>();
        if (resolved != null && resolved.location() != null) {
            for (final OriginFrame frame : resolved.resolved().includeFrames()) {
                if (frame.site() != null && Provenance.isEditable(frame.site().unit(), sources)) {
                    final SarifLocations.Location location = SarifLocations.physical(
                            frame.site(), sources, options, true);
                    if (location != null) {
                        includeIds.add(locations.size() + 1);
                        locations.add(new RelatedLocation(
                                locations.size() + 1, location, "included from here", List.of()));
                    }
                }
            }
        }
        if (includeIds.isEmpty()) {
            return new RelatedData(List.copyOf(locations), List.of());
        }
        final List<RelatedLocation> linked = new ArrayList<>(locations);
        for (int index = 0; index < includeIds.size(); index++) {
            final int id = includeIds.get(index);
            final int listIndex = id - 1;
            final RelatedLocation include = linked.get(listIndex);
            final List<Relationship> relationships = new ArrayList<>(2);
            relationships.add(new Relationship(index == 0 ? 0 : includeIds.get(index - 1), "includes"));
            if (index + 1 < includeIds.size()) {
                relationships.add(new Relationship(includeIds.get(index + 1), "isIncludedBy"));
            }
            linked.set(listIndex, new RelatedLocation(
                    include.id(), include.location(), include.message(), List.copyOf(relationships)));
        }
        return new RelatedData(
                List.copyOf(linked),
                List.of(new Relationship(includeIds.getFirst(), "isIncludedBy")));
    }

    /**
     * Resolves one secondary diagnostic span to a frozen display location.
     *
     * @param span model span
     * @param sources live source map
     * @param options output options
     * @return display location, or {@code null}
     */
    @Nullable
    private static SarifLocations.Location resolvedLocation(@NotNull final Span span,
            @NotNull final SourceMap sources,
            @NotNull final SarifOptions options) {
        return SarifLocations.resolve(span, sources, options).location();
    }

    /**
     * Adds one valid related location with the next one-based id.
     *
     * @param result mutable destination
     * @param location location candidate
     * @param message optional location message
     * @param relationships location relationships
     */
    private static void addRelated(@NotNull final List<RelatedLocation> result,
            @Nullable final SarifLocations.Location location,
            @Nullable final String message,
            @NotNull final List<Relationship> relationships) {
        if (location != null) {
            result.add(new RelatedLocation(result.size() + 1, location, message, relationships));
        }
    }

    /**
     * Freezes model-order trace frames.
     *
     * @param trace diagnostic trace
     * @param sources live source map
     * @param options output options
     * @return immutable frame descriptions
     */
    @NotNull
    private static List<StackFrame> stack(@NotNull final List<TraceFrame> trace,
            @NotNull final SourceMap sources,
            @NotNull final SarifOptions options) {
        final List<StackFrame> result = new ArrayList<>(trace.size());
        for (final TraceFrame frame : trace) {
            final SarifLocations.Location location = frame.span() == null
                    ? null : resolvedLocation(frame.span(), sources, options);
            result.add(new StackFrame(frame.description().toPlainString(), location));
        }
        return List.copyOf(result);
    }

    /**
     * Freezes every suggestion that maps wholly to editable source.
     *
     * @param suggestions model suggestions
     * @param sources live source map
     * @param options output options
     * @return immutable SARIF fixes
     */
    @NotNull
    private static List<Fix> fixes(@NotNull final List<Suggestion> suggestions,
            @NotNull final SourceMap sources,
            @NotNull final SarifOptions options) {
        final List<Fix> result = new ArrayList<>();
        for (final Suggestion suggestion : suggestions) {
            final Suggestion mapped = Provenance.mapToEditable(suggestion, sources);
            if (mapped == null) {
                continue;
            }
            final Map<SarifLocations.Artifact, List<Replacement>> changes = new LinkedHashMap<>();
            boolean valid = true;
            for (final TextEdit edit : mapped.edits()) {
                final SarifLocations.Location location = SarifLocations.physical(
                        edit.span(), sources, options, false);
                if (location == null) {
                    valid = false;
                    break;
                }
                changes.computeIfAbsent(location.artifact(), ignored -> new ArrayList<>())
                        .add(new Replacement(location.region(), edit.replacement()));
            }
            if (valid) {
                final List<ArtifactChange> frozenChanges = new ArrayList<>(changes.size());
                for (final Map.Entry<SarifLocations.Artifact, List<Replacement>> entry : changes.entrySet()) {
                    frozenChanges.add(new ArtifactChange(entry.getKey(), List.copyOf(entry.getValue())));
                }
                result.add(new Fix(
                        mapped.message().toPlainString(),
                        WireNames.kebab(mapped.applicability()),
                        List.copyOf(frozenChanges)));
            }
        }
        return List.copyOf(result);
    }

    /**
     * Freezes diagnostic tags in enum declaration order.
     *
     * @param tags model tag set
     * @return kebab tag spellings
     */
    @NotNull
    private static List<String> tags(@NotNull final Set<DiagnosticTag> tags) {
        final List<String> result = new ArrayList<>(tags.size());
        for (final DiagnosticTag tag : DiagnosticTag.values()) {
            if (tags.contains(tag)) {
                result.add(WireNames.kebab(tag));
            }
        }
        return List.copyOf(result);
    }

    /**
     * Maps framework severity to the SARIF level vocabulary.
     *
     * @param severity framework severity
     * @return SARIF level
     */
    @NotNull
    static String level(@NotNull final Severity severity) {
        return switch (severity) {
            case ERROR, BUG -> "error";
            case WARNING -> "warning";
            case INFO, HINT -> "note";
        };
    }

    /**
     * Writes one SARIF message object.
     *
     * @param json destination writer
     * @param message frozen message
     */
    private static void writeMessage(@NotNull final JsonWriter json,
            @NotNull final MessageData message) {
        json.beginObject().name("text").value(message.text());
        if (message.markdown() != null) {
            json.name("markdown").value(message.markdown());
        }
        if (!message.arguments().isEmpty()) {
            json.name("arguments").beginArray();
            for (final String argument : message.arguments()) {
                json.value(argument);
            }
            json.endArray();
        }
        json.endObject();
    }

    /**
     * Writes one location wrapper with optional message, relationships and virtual marker.
     *
     * @param json destination writer
     * @param id SARIF location id
     * @param location physical location
     * @param message optional location message
     * @param relationships location relationships
     */
    private static void writeLocation(@NotNull final JsonWriter json,
            final int id,
            @NotNull final SarifLocations.Location location,
            @Nullable final String message,
            @NotNull final List<Relationship> relationships) {
        json.beginObject().name("id").value(id).name("physicalLocation");
        SarifLocations.writePhysicalLocation(json, location, true);
        if (message != null) {
            json.name("message").beginObject().name("text").value(escapeMessageText(message)).endObject();
        }
        if (!relationships.isEmpty()) {
            json.name("relationships").beginArray();
            for (final Relationship relationship : relationships) {
                json.beginObject().name("target").value(relationship.target())
                        .name("kinds").beginArray().value(relationship.kind()).endArray()
                        .endObject();
            }
            json.endArray();
        }
        if (location.artifact().virtual()) {
            json.name("properties").beginObject().name("aetherVirtual").value(true).endObject();
        }
        json.endObject();
    }

    /**
     * Writes one evaluation backtrace stack.
     *
     * @param json destination writer
     * @param frames frozen model-order frames
     */
    private static void writeStack(@NotNull final JsonWriter json,
            @NotNull final List<StackFrame> frames) {
        json.name("stacks").beginArray().beginObject()
                .name("message").beginObject().name("text").value("evaluation backtrace").endObject()
                .name("frames").beginArray();
        for (final StackFrame frame : frames) {
            json.beginObject().name("location").beginObject();
            if (frame.location() != null) {
                json.name("physicalLocation");
                SarifLocations.writePhysicalLocation(json, frame.location(), true);
            }
            json.name("message").beginObject().name("text").value(escapeMessageText(frame.message())).endObject();
            if (frame.location() != null && frame.location().artifact().virtual()) {
                json.name("properties").beginObject().name("aetherVirtual").value(true).endObject();
            }
            json.endObject().endObject();
        }
        json.endArray().endObject().endArray();
    }

    /**
     * Writes mapped suggestions as SARIF fixes.
     *
     * @param json destination writer
     * @param fixes frozen fixes
     */
    private static void writeFixes(@NotNull final JsonWriter json,
            @NotNull final List<Fix> fixes) {
        json.name("fixes").beginArray();
        for (final Fix fix : fixes) {
            json.beginObject().name("description").beginObject()
                    .name("text").value(escapeMessageText(fix.description())).endObject()
                    .name("artifactChanges").beginArray();
            for (final ArtifactChange change : fix.changes()) {
                json.beginObject().name("artifactLocation");
                SarifLocations.writeArtifact(json, change.artifact());
                json.name("replacements").beginArray();
                for (final Replacement replacement : change.replacements()) {
                    json.beginObject().name("deletedRegion");
                    SarifLocations.writeRegion(json, replacement.region(), false);
                    if (!replacement.text().isEmpty()) {
                        json.name("insertedContent").beginObject()
                                .name("text").value(replacement.text()).endObject();
                    }
                    json.endObject();
                }
                json.endArray().endObject();
            }
            json.endArray().name("properties").beginObject()
                    .name("applicability").value(fix.applicability()).endObject()
                    .endObject();
        }
        json.endArray();
    }

    /**
     * Holds the final rule component and sorted index of one result.
     *
     * @param framework whether the rule belongs to the framework extension
     * @param index index within its sorted component
     * @author Erik Pförtner
     * @since 0.1.0
     */
    record RuleBinding(boolean framework, int index) {
    }

    /**
     * Holds frozen SARIF result state.
     *
     * @param code optional diagnostic code
     * @param severity effective severity
     * @param message result message
     * @param anchor optional display anchor
     * @param anchorRelationships anchor include relationships
     * @param relatedLocations related locations in id order
     * @param stack trace frames
     * @param fixes mapped fixes
     * @param fingerprint optional stable fingerprint
     * @param tags diagnostic tag spellings
     * @param payload optional payload
     * @author Erik Pförtner
     * @since 0.1.0
     */
    record Result(@Nullable DiagnosticCode code,
            @NotNull Severity severity,
            @NotNull MessageData message,
            @Nullable SarifLocations.Location anchor,
            @NotNull List<Relationship> anchorRelationships,
            @NotNull List<RelatedLocation> relatedLocations,
            @NotNull List<StackFrame> stack,
            @NotNull List<Fix> fixes,
            @Nullable String fingerprint,
            @NotNull List<String> tags,
            @Nullable String payload) {
    }

    /**
     * Holds result message representations and argument values.
     *
     * @param text plain message text
     * @param markdown optional Markdown message text
     * @param arguments template-order argument values
     * @author Erik Pförtner
     * @since 0.1.0
     */
    record MessageData(@NotNull String text,
            @Nullable String markdown,
            @NotNull List<String> arguments) {
    }

    /**
     * Holds one SARIF location relationship.
     *
     * @param target target location id
     * @param kind SARIF relationship kind
     * @author Erik Pförtner
     * @since 0.1.0
     */
    record Relationship(int target, @NotNull String kind) {
    }

    /**
     * Holds one one-based related location.
     *
     * @param id unique related id
     * @param location physical location
     * @param message optional explanatory message
     * @param relationships outgoing relationships
     * @author Erik Pförtner
     * @since 0.1.0
     */
    record RelatedLocation(int id,
            @NotNull SarifLocations.Location location,
            @Nullable String message,
            @NotNull List<Relationship> relationships) {
    }

    /**
     * Holds related locations plus relationships originating at location zero.
     *
     * @param locations related locations
     * @param anchorRelationships anchor relationships
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record RelatedData(@NotNull List<RelatedLocation> locations,
            @NotNull List<Relationship> anchorRelationships) {
    }

    /**
     * Holds one model-order stack frame.
     *
     * @param message frame description
     * @param location optional physical location
     * @author Erik Pförtner
     * @since 0.1.0
     */
    record StackFrame(@NotNull String message, @Nullable SarifLocations.Location location) {
    }

    /**
     * Holds one mapped suggestion.
     *
     * @param description suggestion description
     * @param applicability applicability spelling
     * @param changes artifact changes in first-edit order
     * @author Erik Pförtner
     * @since 0.1.0
     */
    record Fix(@NotNull String description,
            @NotNull String applicability,
            @NotNull List<ArtifactChange> changes) {
    }

    /**
     * Holds replacements grouped for one artifact.
     *
     * @param artifact target artifact
     * @param replacements sorted replacements
     * @author Erik Pförtner
     * @since 0.1.0
     */
    record ArtifactChange(@NotNull SarifLocations.Artifact artifact,
            @NotNull List<Replacement> replacements) {
    }

    /**
     * Holds one deleted region and replacement text.
     *
     * @param region deleted region
     * @param text inserted text, possibly empty
     * @author Erik Pförtner
     * @since 0.1.0
     */
    record Replacement(@NotNull SarifLocations.Region region, @NotNull String text) {
    }
}
