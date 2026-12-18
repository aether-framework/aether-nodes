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
package de.splatgames.aether.nodes.lsp.convert;

import de.splatgames.aether.nodes.diagnostic.Diagnostic;
import de.splatgames.aether.nodes.diagnostic.DiagnosticTag;
import de.splatgames.aether.nodes.diagnostic.Note;
import de.splatgames.aether.nodes.diagnostic.NoteKind;
import de.splatgames.aether.nodes.diagnostic.Severity;
import de.splatgames.aether.nodes.diagnostic.code.CodeSpace;
import de.splatgames.aether.nodes.diagnostic.code.DiagnosticCode;
import de.splatgames.aether.nodes.diagnostic.message.Arg;
import de.splatgames.aether.nodes.ide.FileId;
import de.splatgames.aether.nodes.ide.FileRange;
import de.splatgames.aether.nodes.ide.diagnostics.FileDiagnostic;
import de.splatgames.aether.nodes.ide.diagnostics.RelatedLocation;
import de.splatgames.aether.nodes.json.JsonArray;
import de.splatgames.aether.nodes.json.JsonNumber;
import de.splatgames.aether.nodes.json.JsonObject;
import de.splatgames.aether.nodes.json.JsonValue;
import de.splatgames.aether.nodes.lsp.ClientCapabilities;
import de.splatgames.aether.nodes.lsp.ProtocolFeature;
import de.splatgames.aether.nodes.lsp.protocol.diagnostic.LspDiagnostic;
import de.splatgames.aether.nodes.lsp.protocol.LspLocation;
import de.splatgames.aether.nodes.lsp.protocol.LspPosition;
import de.splatgames.aether.nodes.lsp.protocol.LspRange;
import de.splatgames.aether.nodes.lsp.protocol.diagnostic.LspRelatedInformation;
import de.splatgames.aether.nodes.source.text.ColumnUnit;
import de.splatgames.aether.nodes.source.text.TextRange;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Range;
import org.jetbrains.annotations.Unmodifiable;

import java.net.URI;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.function.Function;

/**
 * Maps host-local diagnostics to Language Server Protocol diagnostics.
 *
 * <p>Mapping always uses physical UTF-16 file positions. Primary and related ranges are clamped to the current target
 * text when positions are available. A missing primary text maps to zero range; a missing related text drops only that
 * related entry. Client capabilities captured by {@link #of(ClientCapabilities, String)} decide whether code links,
 * related information and individual diagnostic tags are emitted. Without related-information support, each mappable
 * secondary location is appended to the plain message with a one-based line and code-point column.
 *
 * <p>{@link #mapAll(List, long, boolean, Function, Function)} also mirrors errors reached through include chains as
 * {@code AN0991}. {@link #forPublication(List, int)} deduplicates a target union, retains higher severities under the
 * configured limit, adds {@code AN0990} when values are omitted, and produces deterministic source order.
 *
 * <h2>Example</h2>
 * <!-- @formatter:off -->
 * {@snippet lang=java id=diagnosticMapping :
 * final FileId file = new FileId(0);
 * final SourceText text = SourceText.of("example", "let x\n");
 * final Diagnostic warning = Diagnostic.builder(
 *         SourceCodes.MALFORMED_INPUT_REPLACED, Message.text("invalid bytes replaced")).build();
 * final FileDiagnostic located = new FileDiagnostic(
 *         file, TextRange.of(0, 3), warning, List.of());
 * final DiagnosticMapper mapper = DiagnosticMapper.of(ClientCapabilities.empty(), "tiny");
 * final LspDiagnostic mapped = mapper.map(
 *         located, ignored -> "file:///example.tiny", ignored -> PositionConverter.of(text));
 * return Json.write(LspDiagnostic.CODEC.encode(mapped));
 * }
 * <!-- @formatter:on -->
 *
 * <h2>Thread safety and performance</h2>
 * Instances are immutable and thread-safe. Mapping a list is linear in its diagnostics and provenance locations.
 * Publication preparation uses stable sorting and costs {@code O(n log n)}. Input lists are already bounded analysis
 * results, so these methods do not accept cancellation tokens.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see LspDiagnostic
 */
public final class DiagnosticMapper {

    /**
     * Largest accepted per-document limit.
     */
    public static final int MAX_LIMIT = 1_000_000;

    /**
     * Shared zero range for missing positions and omitted-count diagnostics.
     */
    @NotNull
    private static final LspRange ZERO_RANGE = new LspRange(new LspPosition(0, 0), new LspPosition(0, 0));

    /**
     * Maximum number of contributing errors attached to one include mirror.
     */
    private static final int MAX_MIRRORED_RELATED = 10;

    /**
     * Maximum source spelling retained by {@link #toString()}.
     */
    private static final int TO_STRING_SOURCE_LIMIT = 128;

    /**
     * Source used for uncoded diagnostics.
     */
    @NotNull
    private final String source;

    /**
     * Whether the client accepts related-information objects.
     */
    private final boolean relatedInformation;

    /**
     * Supported closed diagnostic tag integers in ascending order.
     */
    @NotNull
    private final List<Integer> tagValues;

    /**
     * Whether the client accepts code-description links.
     */
    private final boolean codeDescription;

    /**
     * Captures immutable mapping options.
     *
     * @param source source for uncoded diagnostics
     * @param relatedInformation whether related information is supported
     * @param tagValues supported tag integers
     * @param codeDescription whether code descriptions are supported
     */
    private DiagnosticMapper(@NotNull final String source, final boolean relatedInformation,
                             @NotNull final List<Integer> tagValues, final boolean codeDescription) {
        this.source = source;
        this.relatedInformation = relatedInformation;
        this.tagValues = tagValues;
        this.codeDescription = codeDescription;
    }

    /**
     * Creates a mapper by capturing the relevant client capabilities once.
     *
     * @param client client capability view
     * @param source non-blank source for uncoded diagnostics
     * @return a new immutable mapper
     * @throws NullPointerException if an argument is {@code null}
     * @throws IllegalArgumentException if {@code source} is blank
     */
    @NotNull
    @Contract("_, _ -> new")
    public static DiagnosticMapper of(@NotNull final ClientCapabilities client, @NotNull final String source) {
        Objects.requireNonNull(client, "client");
        Objects.requireNonNull(source, "source");
        if (source.isBlank()) {
            throw new IllegalArgumentException("source must not be blank");
        }
        return new DiagnosticMapper(source,
                client.supports(ProtocolFeature.RELATED_INFORMATION),
                supportedTags(client),
                client.supports(ProtocolFeature.CODE_DESCRIPTION));
    }

    /**
     * Maps one diagnostic without assigning a generation key.
     *
     * @param diagnostic host-local diagnostic
     * @param uris function returning the URI for a file
     * @param positions function returning current physical positions, or {@code null} when text is unavailable
     * @return a new LSP diagnostic
     * @throws NullPointerException if an argument, a mapped URI or a diagnostic location is {@code null}
     */
    @NotNull
    public LspDiagnostic map(@NotNull final FileDiagnostic diagnostic,
            @NotNull final Function<? super FileId, String> uris,
            @NotNull final Function<? super FileId, ? extends @Nullable PositionConverter> positions) {
        return this.mapInternal(diagnostic, -1, -1, uris, positions);
    }

    /**
     * Maps one diagnostic and attaches a stable job-generation key.
     *
     * @param diagnostic host-local diagnostic
     * @param generation non-negative diagnostics-job generation
     * @param index non-negative index in that job's diagnostic list
     * @param uris function returning the URI for a file
     * @param positions function returning current physical positions, or {@code null} when text is unavailable
     * @return a new LSP diagnostic
     * @throws NullPointerException if an argument, a mapped URI or a diagnostic location is {@code null}
     * @throws IllegalArgumentException if {@code generation} or {@code index} is negative
     */
    @NotNull
    public LspDiagnostic map(@NotNull final FileDiagnostic diagnostic,
            @Range(from = 0, to = Long.MAX_VALUE) final long generation,
            @Range(from = 0, to = Integer.MAX_VALUE) final int index,
            @NotNull final Function<? super FileId, String> uris,
            @NotNull final Function<? super FileId, ? extends @Nullable PositionConverter> positions) {
        if (generation < 0) {
            throw new IllegalArgumentException("generation must not be negative: " + generation);
        }
        if (index < 0) {
            throw new IllegalArgumentException("index must not be negative: " + index);
        }
        return this.mapInternal(diagnostic, generation, index, uris, positions);
    }

    /**
     * Maps a diagnostics job, groups results by target file in first-appearance order and optionally mirrors include
     * errors at each directive in their include chains.
     *
     * <p>Mirrored diagnostics aggregate by directive value. Their count includes nested errors, while at most ten
     * contributing errors become related information or appended locations. Directives without current positions are
     * omitted. The returned map and every value list are unmodifiable.
     *
     * @param diagnostics job diagnostics in accumulation order
     * @param generation non-negative diagnostics-job generation
     * @param mirrorIncludeErrors whether to emit {@code AN0991} at include directives
     * @param uris function returning the URI for a file
     * @param positions function returning current physical positions, or {@code null} when text is unavailable
     * @return first-appearance-ordered target groups
     * @throws NullPointerException if an argument, diagnostic element, URI or diagnostic location is {@code null}
     * @throws IllegalArgumentException if {@code generation} is negative
     */
    @NotNull
    @Unmodifiable
    public Map<FileId, List<LspDiagnostic>> mapAll(@NotNull final List<FileDiagnostic> diagnostics,
            @Range(from = 0, to = Long.MAX_VALUE) final long generation,
            final boolean mirrorIncludeErrors,
            @NotNull final Function<? super FileId, String> uris,
            @NotNull final Function<? super FileId, ? extends @Nullable PositionConverter> positions) {
        Objects.requireNonNull(diagnostics, "diagnostics");
        Objects.requireNonNull(uris, "uris");
        Objects.requireNonNull(positions, "positions");
        if (generation < 0) {
            throw new IllegalArgumentException("generation must not be negative: " + generation);
        }
        final LinkedHashMap<FileId, List<LspDiagnostic>> grouped = new LinkedHashMap<>();
        final LinkedHashMap<FileRange, IncludeAggregate> aggregates = new LinkedHashMap<>();
        int index = 0;
        for (final FileDiagnostic candidate : diagnostics) {
            final int diagnosticIndex = index++;
            final FileDiagnostic diagnostic = Objects.requireNonNull(
                    candidate, "diagnostics[" + diagnosticIndex + "]");
            grouped.computeIfAbsent(diagnostic.file(), ignored -> new ArrayList<>())
                    .add(this.map(diagnostic, generation, diagnosticIndex, uris, positions));
            if (mirrorIncludeErrors && isError(diagnostic.diagnostic())) {
                this.accumulateIncludes(diagnostic, aggregates);
            }
        }
        if (mirrorIncludeErrors) {
            for (final IncludeAggregate aggregate : aggregates.values()) {
                final PositionConverter converter = positions.apply(aggregate.directive().file());
                if (converter == null) {
                    continue;
                }
                final String includedUri = uriOf(aggregate.includedFile(), uris);
                final StringBuilder message = new StringBuilder(
                        LspDiagnosticCodes.INCLUDED_FILE_ERRORS.template().bind(
                                Arg.path("path", includedUri),
                                Arg.count("count", aggregate.count(), "error", "errors")).toPlainString());
                final ArrayList<LspRelatedInformation> related = new ArrayList<>();
                for (final FileDiagnostic contributing : aggregate.contributing()) {
                    this.appendRelated(message, related, contributing.file(), contributing.range(),
                            headline(contributing.diagnostic()), uris, positions);
                }
                final LspDiagnostic mirrored = new LspDiagnostic(
                        clampedRange(aggregate.directive().range(), converter),
                        1,
                        LspDiagnosticCodes.INCLUDED_FILE_ERRORS.id(),
                        this.documentationFor(LspDiagnosticCodes.INCLUDED_FILE_ERRORS),
                        CodeSpace.FRAMEWORK.displayName(),
                        message.toString(),
                        List.of(),
                        List.copyOf(related),
                        null);
                grouped.computeIfAbsent(aggregate.directive().file(), ignored -> new ArrayList<>()).add(mirrored);
            }
        }
        final LinkedHashMap<FileId, List<LspDiagnostic>> result = new LinkedHashMap<>();
        for (final Map.Entry<FileId, List<LspDiagnostic>> entry : grouped.entrySet()) {
            result.put(entry.getKey(), List.copyOf(entry.getValue()));
        }
        return Collections.unmodifiableMap(result);
    }

    /**
     * Prepares one target document's union for deterministic push publication.
     *
     * <p>The first diagnostic for each {@code (range, severity, code, message)} key wins. When the deduplicated union
     * exceeds {@code limit}, errors are retained before warnings, information and hints. Order within each severity is
     * stable. A final {@code AN0990} reports the omitted count. The resulting list is sorted by position, severity,
     * code and message and is unmodifiable.
     *
     * @param diagnostics union in deterministic source order
     * @param limit maximum ordinary diagnostics retained before adding a possible {@code AN0990}
     * @return an unmodifiable sorted publication list
     * @throws NullPointerException if {@code diagnostics} or an element is {@code null}
     * @throws IllegalArgumentException if {@code limit} is outside {@code [1, 1000000]}
     */
    @NotNull
    @Unmodifiable
    public List<LspDiagnostic> forPublication(@NotNull final List<LspDiagnostic> diagnostics,
            @Range(from = 1, to = MAX_LIMIT) final int limit) {
        Objects.requireNonNull(diagnostics, "diagnostics");
        if (limit < 1 || limit > MAX_LIMIT) {
            throw new IllegalArgumentException("limit must be in [1, " + MAX_LIMIT + "]: " + limit);
        }
        final Set<PublicationKey> seen = new LinkedHashSet<>();
        final ArrayList<LspDiagnostic> unique = new ArrayList<>(diagnostics.size());
        int index = 0;
        for (final LspDiagnostic candidate : diagnostics) {
            final int diagnosticIndex = index++;
            final LspDiagnostic diagnostic = Objects.requireNonNull(
                    candidate, "diagnostics[" + diagnosticIndex + "]");
            if (seen.add(PublicationKey.of(diagnostic))) {
                unique.add(diagnostic);
            }
        }
        final int dropped = Math.max(0, unique.size() - limit);
        if (dropped > 0) {
            unique.sort(Comparator.comparingInt(DiagnosticMapper::severityRank));
            unique.subList(limit, unique.size()).clear();
            unique.add(new LspDiagnostic(
                    ZERO_RANGE,
                    3,
                    LspDiagnosticCodes.DIAGNOSTICS_OMITTED.id(),
                    this.documentationFor(LspDiagnosticCodes.DIAGNOSTICS_OMITTED),
                    CodeSpace.FRAMEWORK.displayName(),
                    LspDiagnosticCodes.DIAGNOSTICS_OMITTED.template().bind(
                            Arg.count("count", dropped, "more diagnostic", "more diagnostics"),
                            Arg.number("limit", limit)).toPlainString(),
                    List.of(),
                    List.of(),
                    null));
        }
        unique.sort(publicationOrder());
        return List.copyOf(unique);
    }

    /**
     * Returns a bounded description of captured options without retaining document-sized source text.
     *
     * @return bounded source, related-information flag, tag values and code-description flag
     */
    @NotNull
    @Override
    public String toString() {
        return "DiagnosticMapper[source=" + bounded(this.source)
                + ", relatedInformation=" + this.relatedInformation
                + ", tags=" + this.tagValues
                + ", codeDescription=" + this.codeDescription + ']';
    }

    /**
     * Maps one already validated diagnostic and optionally assigns a generation key.
     *
     * @param diagnostic host-local diagnostic
     * @param generation generation or {@code -1} for no key
     * @param index index or {@code -1} for no key
     * @param uris URI lookup
     * @param positions position lookup
     * @return mapped diagnostic
     * @throws NullPointerException if an argument or mapped URI is {@code null}
     */
    @NotNull
    private LspDiagnostic mapInternal(@NotNull final FileDiagnostic diagnostic,
            final long generation,
            final int index,
            @NotNull final Function<? super FileId, String> uris,
            @NotNull final Function<? super FileId, ? extends @Nullable PositionConverter> positions) {
        Objects.requireNonNull(diagnostic, "diagnostic");
        Objects.requireNonNull(uris, "uris");
        Objects.requireNonNull(positions, "positions");
        uriOf(diagnostic.file(), uris);
        final PositionConverter converter = positions.apply(diagnostic.file());
        final Diagnostic original = diagnostic.diagnostic();
        final DiagnosticCode code = original.code();
        final StringBuilder message = new StringBuilder(headline(original));
        for (final Note note : original.notes()) {
            if (!note.isLocated()) {
                message.append('\n').append(note.kind() == NoteKind.NOTE ? "note" : "help")
                        .append(": ").append(note.message().toPlainString());
            }
        }
        final ArrayList<LspRelatedInformation> related = new ArrayList<>();
        for (final RelatedLocation location : diagnostic.related()) {
            this.appendRelated(message, related, location.location().file(), location.location().range(),
                    location.message(), uris, positions);
        }
        for (final FileRange included : diagnostic.includedFrom()) {
            this.appendRelated(message, related, included.file(), included.range(),
                    "in file included from here", uris, positions);
        }
        return new LspDiagnostic(
                converter == null ? ZERO_RANGE : clampedRange(diagnostic.range(), converter),
                severityOf(original.severity()),
                code == null ? null : code.id(),
                code == null ? null : this.documentationFor(code),
                code == null ? this.source : code.space().displayName(),
                message.toString(),
                tagsOf(original.tags(), this.tagValues),
                List.copyOf(related),
                dataOf(original, generation, index));
    }

    /**
     * Appends one mappable related location in the representation supported by the client.
     *
     * @param message mutable diagnostic message
     * @param related mutable related-information list
     * @param file related file
     * @param range related source range
     * @param text related text
     * @param uris URI lookup
     * @param positions position lookup
     */
    private void appendRelated(@NotNull final StringBuilder message,
            @NotNull final List<LspRelatedInformation> related,
            @NotNull final FileId file,
            @NotNull final TextRange range,
            @NotNull final String text,
            @NotNull final Function<? super FileId, String> uris,
            @NotNull final Function<? super FileId, ? extends @Nullable PositionConverter> positions) {
        final PositionConverter converter = positions.apply(file);
        if (converter == null) {
            return;
        }
        final String uri = uriOf(file, uris);
        final LspRange mapped = clampedRange(range, converter);
        if (this.relatedInformation) {
            related.add(new LspRelatedInformation(new LspLocation(uri, mapped), text));
            return;
        }
        final int start = Math.min(range.start(), converter.text().length());
        final int line = converter.text().lines().lineOf(start);
        final int column = converter.text().lines().column(start, ColumnUnit.CODE_POINT);
        message.append('\n').append(uri).append(':').append(line + 1).append(':').append(column + 1);
        if (!text.isEmpty()) {
            message.append(": ").append(text);
        }
    }

    /**
     * Adds every include directive reached by one error to first-appearance aggregates.
     *
     * @param diagnostic contributing error
     * @param aggregates aggregate map keyed by directive value
     */
    private void accumulateIncludes(@NotNull final FileDiagnostic diagnostic,
                                    @NotNull final Map<FileRange, IncludeAggregate> aggregates) {
        final List<FileRange> chain = diagnostic.includedFrom();
        for (int index = 0; index < chain.size(); index++) {
            final FileRange directive = chain.get(index);
            final FileId includedFile = index == 0 ? diagnostic.file() : chain.get(index - 1).file();
            IncludeAggregate aggregate = aggregates.get(directive);
            if (aggregate == null) {
                aggregate = new IncludeAggregate(directive, includedFile);
                aggregates.put(directive, aggregate);
            }
            aggregate.add(diagnostic);
        }
    }

    /**
     * Converts a physical source range after clamping stale endpoints to current text.
     *
     * @param range physical range
     * @param converter current target positions
     * @return clamped LSP range
     */
    @NotNull
    private static LspRange clampedRange(@NotNull final TextRange range,
                                         @NotNull final PositionConverter converter) {
        final int end = Math.min(range.end(), converter.text().length());
        final int start = Math.min(range.start(), end);
        return converter.toRange(TextRange.of(start, end));
    }

    /**
     * Returns a file URI and rejects lookup bugs with the file index in the message.
     *
     * @param file host-local file
     * @param uris URI lookup
     * @return non-null URI text
     * @throws NullPointerException if the lookup returns {@code null}
     */
    @NotNull
    private static String uriOf(@NotNull final FileId file,
                                @NotNull final Function<? super FileId, String> uris) {
        return Objects.requireNonNull(uris.apply(file), "uris returned null for file " + file.index());
    }

    /**
     * Maps framework severity to the LSP closed integer set.
     *
     * @param severity framework severity
     * @return LSP severity
     */
    private static int severityOf(@NotNull final Severity severity) {
        return switch (severity) {
            case ERROR, BUG -> 1;
            case WARNING -> 2;
            case INFO -> 3;
            case HINT -> 4;
        };
    }

    /**
     * Builds the headline, making framework bugs explicit to the client.
     *
     * @param diagnostic original diagnostic
     * @return plain headline text
     */
    @NotNull
    private static String headline(@NotNull final Diagnostic diagnostic) {
        final String plain = diagnostic.message().toPlainString();
        return diagnostic.severity() == Severity.BUG ? "internal error: " + plain : plain;
    }

    /**
     * Keeps only tags declared in the client value set and returns ascending integers.
     *
     * @param tags framework diagnostic tags
     * @param supported supported LSP tag values
     * @return immutable ascending tags
     */
    @NotNull
    private static List<Integer> tagsOf(@NotNull final Set<DiagnosticTag> tags,
                                        @NotNull final List<Integer> supported) {
        final ArrayList<Integer> mapped = new ArrayList<>(2);
        if (tags.contains(DiagnosticTag.UNNECESSARY) && supported.contains(1)) {
            mapped.add(1);
        }
        if (tags.contains(DiagnosticTag.DEPRECATED) && supported.contains(2)) {
            mapped.add(2);
        }
        return List.copyOf(mapped);
    }

    /**
     * Creates the private Aether Nodes data object in deterministic member order.
     *
     * @param diagnostic original diagnostic
     * @param generation generation or {@code -1} for no key
     * @param index index or {@code -1} for no key
     * @return data object
     */
    @NotNull
    private static JsonObject dataOf(@NotNull final Diagnostic diagnostic, final long generation, final int index) {
        final JsonObject.Builder builder = JsonObject.builder().put("an", 1);
        if (generation >= 0) {
            builder.put("key", generation + "/" + index);
        }
        if (diagnostic.payload() != null) {
            builder.put("payload", diagnostic.payload());
        }
        return builder.build();
    }

    /**
     * Returns a gated diagnostic-code documentation URI.
     *
     * @param code code whose space owns documentation
     * @return URI text, or {@code null} when unsupported or unavailable
     */
    @Nullable
    private String documentationFor(@NotNull final DiagnosticCode code) {
        if (!this.codeDescription) {
            return null;
        }
        final URI documentation = code.space().documentationFor(code);
        return documentation == null ? null : documentation.toString();
    }

    /**
     * Captures supported diagnostic tags from the client's exact value set.
     *
     * @param client client capabilities
     * @return zero, one or both closed tags in ascending order
     */
    @NotNull
    private static List<Integer> supportedTags(@NotNull final ClientCapabilities client) {
        if (!client.supports(ProtocolFeature.DIAGNOSTIC_TAGS)) {
            return List.of();
        }
        final JsonValue capability = client.find("textDocument.publishDiagnostics.tagSupport.valueSet");
        if (!(capability instanceof JsonArray array)) {
            return List.of();
        }
        boolean one = false;
        boolean two = false;
        for (final JsonValue value : array.elements()) {
            if (value instanceof JsonNumber number) {
                one |= number.lexeme().equals("1");
                two |= number.lexeme().equals("2");
            }
        }
        if (one && two) {
            return List.of(1, 2);
        }
        if (one) {
            return List.of(1);
        }
        return two ? List.of(2) : List.of();
    }

    /**
     * Tests whether a framework diagnostic contributes to include-error mirrors.
     *
     * @param diagnostic original diagnostic
     * @return whether severity is error or bug
     */
    private static boolean isError(@NotNull final Diagnostic diagnostic) {
        return diagnostic.severity() == Severity.ERROR || diagnostic.severity() == Severity.BUG;
    }

    /**
     * Ranks optional LSP severity for stable retention and final ordering.
     *
     * @param diagnostic LSP diagnostic
     * @return errors first through hints, with missing severity last
     */
    private static int severityRank(@NotNull final LspDiagnostic diagnostic) {
        return diagnostic.severity() == null ? 5 : diagnostic.severity();
    }

    /**
     * Creates the deterministic final publication comparator.
     *
     * @return comparator over location, severity, code and message
     */
    @NotNull
    private static Comparator<LspDiagnostic> publicationOrder() {
        return Comparator.comparingInt((final LspDiagnostic value) -> value.range().start().line())
                .thenComparingInt(value -> value.range().start().character())
                .thenComparingInt(value -> value.range().end().line())
                .thenComparingInt(value -> value.range().end().character())
                .thenComparingInt(DiagnosticMapper::severityRank)
                .thenComparing(LspDiagnostic::code, Comparator.nullsFirst(Comparator.naturalOrder()))
                .thenComparing(LspDiagnostic::message);
    }

    /**
     * Bounds a source spelling without splitting a surrogate pair.
     *
     * @param value source spelling
     * @return unchanged value or a bounded prefix ending in three dots
     */
    @NotNull
    private static String bounded(@NotNull final String value) {
        if (value.length() <= TO_STRING_SOURCE_LIMIT) {
            return value;
        }
        int end = TO_STRING_SOURCE_LIMIT - 3;
        if (Character.isHighSurrogate(value.charAt(end - 1)) && Character.isLowSurrogate(value.charAt(end))) {
            end--;
        }
        return value.substring(0, end) + "...";
    }

    /**
     * Collects one include directive's count and first contributing errors.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class IncludeAggregate {

        /**
         * Include directive receiving the mirror.
         */
        @NotNull
        private final FileRange directive;

        /**
         * Included file named by the first contribution.
         */
        @NotNull
        private final FileId includedFile;

        /**
         * First contributing errors retained for related output.
         */
        @NotNull
        private final List<FileDiagnostic> contributing = new ArrayList<>(MAX_MIRRORED_RELATED);

        /**
         * Total contributing error count.
         */
        private int count;

        /**
         * Creates an empty first-appearance aggregate.
         *
         * @param directive include directive
         * @param includedFile included file
         */
        private IncludeAggregate(@NotNull final FileRange directive, @NotNull final FileId includedFile) {
            this.directive = directive;
            this.includedFile = includedFile;
        }

        /**
         * Adds one error and retains it while the related-information cap has room.
         *
         * @param diagnostic contributing error
         */
        private void add(@NotNull final FileDiagnostic diagnostic) {
            this.count++;
            if (this.contributing.size() < MAX_MIRRORED_RELATED) {
                this.contributing.add(diagnostic);
            }
        }

        /**
         * Returns the directive key.
         *
         * @return include directive
         */
        @NotNull
        private FileRange directive() {
            return this.directive;
        }

        /**
         * Returns the included file fixed by first appearance.
         *
         * @return included file
         */
        @NotNull
        private FileId includedFile() {
            return this.includedFile;
        }

        /**
         * Returns total contributing errors.
         *
         * @return positive error count
         */
        private int count() {
            return this.count;
        }

        /**
         * Returns retained contributing errors in input order.
         *
         * @return mutable internal list used only during mapping
         */
        @NotNull
        private List<FileDiagnostic> contributing() {
            return this.contributing;
        }
    }

    /**
     * Defines publication deduplication while intentionally ignoring source, related information and data.
     *
     * <p>Clients without related-information support receive include directives as appended message lines. Those lines
     * describe the path by which a source job reached a diagnostic rather than the diagnostic itself, so they are
     * excluded from this key. The first contributing diagnostic still supplies its complete message to the client.
     *
     * @param range diagnostic range
     * @param severity optional LSP severity
     * @param code optional code
     * @param message plain message excluding appended include directives
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record PublicationKey(@NotNull LspRange range, @Nullable Integer severity,
                                  @Nullable String code, @NotNull String message) {

        /**
         * Extracts the stable deduplication components.
         *
         * @param diagnostic source diagnostic
         * @return a new key
         */
        @NotNull
        private static PublicationKey of(@NotNull final LspDiagnostic diagnostic) {
            return new PublicationKey(diagnostic.range(), diagnostic.severity(), diagnostic.code(),
                    withoutIncludedFromLocations(diagnostic.message()));
        }

        /**
         * Removes only related-location lines produced for include directives from a fallback message.
         *
         * <p>Location lines for ordinary related information remain significant because they can describe different
         * diagnostics at the same primary range. The mapper always uses the fixed suffix checked here for include
         * directives, and validates the preceding one-based line and column before removing it.
         *
         * @param message mapped client message
         * @return message without appended include-directive location lines
         */
        @NotNull
        private static String withoutIncludedFromLocations(@NotNull final String message) {
            StringBuilder result = null;
            int copied = 0;
            int lineStart = message.indexOf('\n');
            while (lineStart >= 0) {
                final int contentStart = lineStart + 1;
                final int lineEnd = message.indexOf('\n', contentStart);
                final int end = lineEnd < 0 ? message.length() : lineEnd;
                if (isIncludedFromLocation(message, contentStart, end)) {
                    if (result == null) {
                        result = new StringBuilder(message.length());
                    }
                    result.append(message, copied, lineStart);
                    copied = end;
                }
                if (lineEnd < 0) {
                    break;
                }
                lineStart = lineEnd;
            }
            if (result == null) {
                return message;
            }
            result.append(message, copied, message.length());
            return result.toString();
        }

        /**
         * Recognizes one fallback include-directive location line.
         *
         * @param message complete mapped message
         * @param start first character after the line-feed
         * @param end exclusive end of the candidate line
         * @return whether the line is a mapper-appended include directive
         */
        private static boolean isIncludedFromLocation(@NotNull final String message, final int start, final int end) {
            final String suffix = ": in file included from here";
            if (!message.regionMatches(end - suffix.length(), suffix, 0, suffix.length())) {
                return false;
            }
            final int columnEnd = end - suffix.length();
            final int columnStart = message.lastIndexOf(':', columnEnd - 1) + 1;
            if (columnStart == 0 || !isDecimal(message, columnStart, columnEnd)) {
                return false;
            }
            final int lineEnd = columnStart - 1;
            final int lineStart = message.lastIndexOf(':', lineEnd - 1) + 1;
            return lineStart > start && isDecimal(message, lineStart, lineEnd);
        }

        /**
         * Tests whether a non-empty character interval contains only ASCII decimal digits.
         *
         * @param value inspected text
         * @param start inclusive interval start
         * @param end exclusive interval end
         * @return whether the interval is a decimal integer
         */
        private static boolean isDecimal(@NotNull final String value, final int start, final int end) {
            if (start >= end) {
                return false;
            }
            for (int index = start; index < end; index++) {
                if (!Character.isDigit(value.charAt(index))) {
                    return false;
                }
            }
            return true;
        }
    }
}
