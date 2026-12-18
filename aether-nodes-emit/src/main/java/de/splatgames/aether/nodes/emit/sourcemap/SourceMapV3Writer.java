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

package de.splatgames.aether.nodes.emit.sourcemap;

import de.splatgames.aether.nodes.emit.Mapping;
import de.splatgames.aether.nodes.emit.OutputSourceMap;
import de.splatgames.aether.nodes.emit.internal.RegionSegments;
import de.splatgames.aether.nodes.source.SourceId;
import de.splatgames.aether.nodes.source.SourceMap;
import de.splatgames.aether.nodes.source.SourceUnit;
import de.splatgames.aether.nodes.source.text.LineMap;
import de.splatgames.aether.nodes.source.text.SourceText;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * Writes deterministic ECMA-426 Source Map v3 JSON.
 *
 * <p>An {@link OutputSourceMap} is flattened to its innermost non-empty mappings. A mapped segment is emitted at each
 * run start and each generated line start inside a run; explicit one-field segments stop a preceding mapping when text
 * becomes unmapped or its span cannot be resolved. Sources and names are indexed in first-segment appearance order.
 * A mapping name is emitted only when its first flattened run begins at that mapping's generated start; an outer
 * mapping hidden there by an inner mapping therefore contributes no name.
 * The overload accepting {@link GeneratedMapping} writes exactly one segment per supplied entry and supports a one-line
 * binary map whose columns are byte offsets.
 *
 * <!-- @formatter:off -->
 * {@snippet lang=java id=generatedMappingsForBinary :
 * final SourceMap sources = SourceMap.create();
 * final SourceUnit unit = sources.addRoot(SourceText.of("module.pk", "a\nb"));
 * final List<GeneratedMapping> positions = List.of(
 *         new GeneratedMapping(0, 0, unit.span(0, 1), "header"),
 *         new GeneratedMapping(0, 17, null, null),
 *         new GeneratedMapping(0, 40, unit.span(2, 3), null));
 * return SourceMapV3Writer.write("module.wasm", positions, sources, SourceMapV3Options.defaults());
 * }
 * <!-- @formatter:on -->
 *
 * <h2>Output</h2>
 * The compact JSON fields are ordered as {@code version}, {@code file}, optional {@code sourceRoot}, {@code sources},
 * optional {@code sourcesContent}, {@code names}, then {@code mappings}. Source paths are formatter results written
 * verbatim after JSON quoting; URL formation remains the formatter's responsibility.
 *
 * <h2>Errors and bounds</h2>
 * Unresolvable spans become unmapped segments and are counted in the report. Map export counts each distinct mapping
 * that owns at least one flattened run; explicit-position export counts each failed entry. Work is linear in runs,
 * generated lines, mappings and output size. A sparse mapping at a large generated line writes one semicolon per line.
 * If output exceeds the JVM's reliable builder capacity, {@link OutOfMemoryError} is propagated.
 *
 * <h2>Thread safety</h2>
 * Every method is stateless and thread-safe when the supplied path formatter is thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see SourceMapV3Options
 * @see SourceMapV3Result
 */
public final class SourceMapV3Writer {

    /**
     * Prevents construction of the stateless writer.
     */
    private SourceMapV3Writer() {
        throw new AssertionError("no instances");
    }

    /**
     * Writes a generated text map and discards its omission count.
     *
     * @param file the generated file name stored in the JSON
     * @param map the generated text and nested source mappings
     * @param sources the source-map lineage owning mapping spans
     * @param options export options
     * @return compact deterministic Source Map v3 JSON
     * @throws NullPointerException if an argument is {@code null}
     */
    @NotNull
    public static String write(@NotNull final String file, @NotNull final OutputSourceMap map,
                               @NotNull final SourceMap sources, @NotNull final SourceMapV3Options options) {
        return writeWithReport(file, map, sources, options).json();
    }

    /**
     * Writes explicit generated positions and discards their omission count.
     *
     * @param file the generated file name stored in the JSON
     * @param positions non-decreasing generated positions, with equal positions allowed
     * @param sources the source-map lineage owning original spans
     * @param options export options
     * @return compact deterministic Source Map v3 JSON
     * @throws NullPointerException if an argument or list element is {@code null}
     * @throws IllegalArgumentException if generated positions decrease by line or column
     */
    @NotNull
    public static String write(@NotNull final String file, @NotNull final List<GeneratedMapping> positions,
                               @NotNull final SourceMap sources, @NotNull final SourceMapV3Options options) {
        return writeWithReport(file, positions, sources, options).json();
    }

    /**
     * Writes a generated text map and reports distinct used mappings whose source location was unavailable.
     *
     * @param file the generated file name stored in the JSON
     * @param map the generated text and nested source mappings
     * @param sources the source-map lineage owning mapping spans
     * @param options export options
     * @return JSON and omission count
     * @throws NullPointerException if an argument is {@code null}
     */
    @NotNull
    public static SourceMapV3Result writeWithReport(@NotNull final String file,
            @NotNull final OutputSourceMap map,
            @NotNull final SourceMap sources,
            @NotNull final SourceMapV3Options options) {
        Objects.requireNonNull(file, "file");
        Objects.requireNonNull(map, "map");
        Objects.requireNonNull(sources, "sources");
        Objects.requireNonNull(options, "options");

        final Encoder encoder = new Encoder(options.names());
        final List<Mapping> mappings = map.mappings();
        final RegionSegments runs = RegionSegments.of(mappings, map.text().length());
        final LineMap lines = SourceText.of("", map.text()).lines();
        final ResolutionCache cache = new ResolutionCache(mappings.size(), sources, options.resolution());
        boolean previousMapped = false;
        int line = 0;
        for (int run = 0; run < runs.size(); run++) {
            final int offset = runs.offset(run);
            final int end = runs.end(run);
            while (line + 1 < lines.lineCount() && lines.lineStart(line + 1) <= offset) {
                line++;
            }
            final int mappingIndex = runs.mapping(run);
            final SpanResolver.Origin origin = mappingIndex < 0
                    ? null
                    : cache.resolve(mappingIndex, mappings.get(mappingIndex));
            final int column = offset - lines.lineStart(line);
            if (origin == null) {
                if (previousMapped) {
                    encoder.unmapped(line, column);
                    previousMapped = false;
                }
                continue;
            }

            final Mapping mapping = mappings.get(mappingIndex);
            final String name = options.names() && offset == mapping.start() ? mapping.name() : null;
            encoder.mapped(line, column, origin, name);
            previousMapped = true;
            int continuation = line + 1;
            while (continuation < lines.lineCount() && lines.lineStart(continuation) < end) {
                encoder.mapped(continuation, 0, origin, null);
                continuation++;
            }
            line = continuation - 1;
        }
        return new SourceMapV3Result(buildJson(file, encoder, options), cache.omitted());
    }

    /**
     * Writes explicit generated positions and reports entries whose source location was unavailable.
     *
     * <p>The input list is copied before validation and export. Every entry produces exactly one segment; an absent or
     * unresolvable original produces a one-field unmapped segment.
     *
     * @param file the generated file name stored in the JSON
     * @param positions non-decreasing generated positions, with equal positions allowed
     * @param sources the source-map lineage owning original spans
     * @param options export options
     * @return JSON and omission count
     * @throws NullPointerException if an argument or list element is {@code null}
     * @throws IllegalArgumentException if generated positions decrease by line or column
     */
    @NotNull
    public static SourceMapV3Result writeWithReport(@NotNull final String file,
            @NotNull final List<GeneratedMapping> positions,
            @NotNull final SourceMap sources,
            @NotNull final SourceMapV3Options options) {
        Objects.requireNonNull(file, "file");
        final List<GeneratedMapping> snapshot = List.copyOf(Objects.requireNonNull(positions, "positions"));
        Objects.requireNonNull(sources, "sources");
        Objects.requireNonNull(options, "options");
        validateOrder(snapshot);

        final Encoder encoder = new Encoder(options.names());
        final SpanResolver resolver = new SpanResolver(sources, options.resolution());
        int omitted = 0;
        for (final GeneratedMapping position : snapshot) {
            if (position.original() == null) {
                encoder.unmapped(position.line(), position.column());
                continue;
            }
            final SpanResolver.Origin origin = resolver.resolve(position.original());
            if (origin == null) {
                encoder.unmapped(position.line(), position.column());
                omitted++;
            } else {
                encoder.mapped(
                        position.line(),
                        position.column(),
                        origin,
                        options.names() ? position.name() : null);
            }
        }
        return new SourceMapV3Result(buildJson(file, encoder, options), omitted);
    }

    /**
     * Validates non-decreasing generated position order.
     *
     * @param positions the copied, null-free position list
     * @throws IllegalArgumentException if an entry decreases relative to its predecessor
     */
    private static void validateOrder(@NotNull final List<GeneratedMapping> positions) {
        for (int index = 1; index < positions.size(); index++) {
            final GeneratedMapping previous = positions.get(index - 1);
            final GeneratedMapping current = positions.get(index);
            if (current.line() < previous.line()
                    || (current.line() == previous.line() && current.column() < previous.column())) {
                throw new IllegalArgumentException("generated mapping at index " + index + " is out of order");
            }
        }
    }

    /**
     * Serializes collected mapping tables and the encoded field into compact JSON.
     *
     * @param file the generated file name
     * @param encoder the completed mapping encoder
     * @param options export options
     * @return one compact JSON object
     */
    @NotNull
    private static String buildJson(@NotNull final String file, @NotNull final Encoder encoder,
                                    @NotNull final SourceMapV3Options options) {
        final StringBuilder out = new StringBuilder();
        out.append("{\"version\":3,\"file\":");
        JsonText.quote(file, out);
        if (options.sourceRoot() != null) {
            out.append(",\"sourceRoot\":");
            JsonText.quote(options.sourceRoot(), out);
        }
        out.append(",\"sources\":[");
        for (int index = 0; index < encoder.sources().size(); index++) {
            if (index > 0) {
                out.append(',');
            }
            final SourceUnit unit = encoder.sources().get(index);
            final String formatted = Objects.requireNonNull(
                    options.paths().format(unit), "path formatter returned null for " + unit.id());
            JsonText.quote(formatted, out);
        }
        out.append(']');
        if (options.sourcesContent()) {
            out.append(",\"sourcesContent\":[");
            for (int index = 0; index < encoder.sources().size(); index++) {
                if (index > 0) {
                    out.append(',');
                }
                JsonText.quote(encoder.sources().get(index).text().asString(), out);
            }
            out.append(']');
        }
        out.append(",\"names\":[");
        for (int index = 0; index < encoder.names().size(); index++) {
            if (index > 0) {
                out.append(',');
            }
            JsonText.quote(encoder.names().get(index), out);
        }
        out.append("],\"mappings\":");
        JsonText.quote(encoder.encoded(), out);
        return out.append('}').toString();
    }

    /**
     * Caches resolution once per mapping index and counts distinct failed mappings.
     *
     * <p>This implementation mirrors {@link SmapWriter}'s resolution cache so both map formats count selected
     * unavailable mappings consistently.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class ResolutionCache {

        /**
         * Resolution has not yet been requested.
         */
        private static final byte UNKNOWN = 0;

        /**
         * Resolution was attempted and failed.
         */
        private static final byte FAILED = 1;

        /**
         * Resolution succeeded and an origin is cached.
         */
        private static final byte RESOLVED = 2;

        /**
         * Per-mapping resolution state.
         */
        @NotNull
        private final byte[] states;

        /**
         * Per-mapping successful origins.
         */
        @NotNull
        private final SpanResolver.Origin[] origins;

        /**
         * Shared resolver for this export call.
         */
        @NotNull
        private final SpanResolver resolver;

        /**
         * Number of mapping indices whose first resolution attempt failed.
         */
        private int omitted;

        /**
         * Creates empty fixed-size caches.
         *
         * @param mappings the mapping count
         * @param sources the source lineage
         * @param resolution the selected provenance mode
         */
        private ResolutionCache(final int mappings, @NotNull final SourceMap sources,
                                @NotNull final SpanResolution resolution) {
            this.states = new byte[mappings];
            this.origins = new SpanResolver.Origin[mappings];
            this.resolver = new SpanResolver(sources, resolution);
        }

        /**
         * Resolves a mapping once.
         *
         * @param index the mapping-list index
         * @param mapping the mapping at that index
         * @return its origin, or {@code null} after a failed resolution
         */
        @Nullable
        private SpanResolver.Origin resolve(final int index, @NotNull final Mapping mapping) {
            if (this.states[index] == UNKNOWN) {
                final SpanResolver.Origin origin = this.resolver.resolve(mapping.span());
                if (origin == null) {
                    this.states[index] = FAILED;
                    this.omitted++;
                } else {
                    this.states[index] = RESOLVED;
                    this.origins[index] = origin;
                }
            }
            return this.states[index] == RESOLVED ? this.origins[index] : null;
        }

        /**
         * Returns the distinct failed-mapping count.
         *
         * @return the number of failed mapping indices
         */
        private int omitted() {
            return this.omitted;
        }
    }

    /**
     * Maintains Source Map v3 delta state and first-appearance tables.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class Encoder {

        /**
         * Whether name fields are allowed.
         */
        private final boolean includeNames;

        /**
         * Encoded mappings field.
         */
        @NotNull
        private final StringBuilder encoded = new StringBuilder();

        /**
         * Source index lookup, never iterated for output.
         */
        @NotNull
        private final Map<SourceId, Integer> sourceIndexes = new HashMap<>();

        /**
         * Source units in first-segment appearance order.
         */
        @NotNull
        private final List<SourceUnit> sources = new ArrayList<>();

        /**
         * Name index lookup, never iterated for output.
         */
        @NotNull
        private final Map<String, Integer> nameIndexes = new HashMap<>();

        /**
         * Names in first-segment appearance order.
         */
        @NotNull
        private final List<String> names = new ArrayList<>();

        /**
         * Generated line of the latest segment, or zero before the first segment.
         */
        private int generatedLine;

        /**
         * Generated column of the previous segment on the current line.
         */
        private int generatedColumn;

        /**
         * Whether a segment already exists on {@link #generatedLine}.
         */
        private boolean segmentOnLine;

        /**
         * Previous source index across the whole map.
         */
        private int previousSource;

        /**
         * Previous original line across the whole map.
         */
        private int previousOriginalLine;

        /**
         * Previous original column across the whole map.
         */
        private int previousOriginalColumn;

        /**
         * Previous name index across the whole map.
         */
        private int previousName;

        /**
         * Creates empty delta state.
         *
         * @param includeNames whether mapped segments may contain a name field
         */
        private Encoder(final boolean includeNames) {
            this.includeNames = includeNames;
        }

        /**
         * Emits one unmapped one-field segment.
         *
         * @param line the non-decreasing generated line
         * @param column the non-decreasing column within its line
         */
        private void unmapped(final int line, final int column) {
            this.beginSegment(line, column);
        }

        /**
         * Emits one mapped four- or five-field segment.
         *
         * @param line the non-decreasing generated line
         * @param column the non-decreasing column within its line
         * @param origin the resolved original coordinate
         * @param name the optional name for this segment
         */
        private void mapped(final int line, final int column, @NotNull final SpanResolver.Origin origin,
                            @Nullable final String name) {
            this.beginSegment(line, column);
            final int source = this.sourceIndex(origin.unit());
            Base64Vlq.encode(source - this.previousSource, this.encoded);
            Base64Vlq.encode(origin.line() - this.previousOriginalLine, this.encoded);
            Base64Vlq.encode(origin.column() - this.previousOriginalColumn, this.encoded);
            this.previousSource = source;
            this.previousOriginalLine = origin.line();
            this.previousOriginalColumn = origin.column();
            if (this.includeNames && name != null) {
                final int nameIndex = this.nameIndex(name);
                Base64Vlq.encode(nameIndex - this.previousName, this.encoded);
                this.previousName = nameIndex;
            }
        }

        /**
         * Emits line separators, comma separation and generated-column delta.
         *
         * @param line the non-decreasing generated line
         * @param column the non-decreasing generated column on that line
         */
        private void beginSegment(final int line, final int column) {
            if (line > this.generatedLine) {
                for (int skipped = this.generatedLine; skipped < line; skipped++) {
                    this.encoded.append(';');
                }
                this.generatedLine = line;
                this.generatedColumn = 0;
                this.segmentOnLine = false;
            }
            if (this.segmentOnLine) {
                this.encoded.append(',');
            }
            Base64Vlq.encode(column - this.generatedColumn, this.encoded);
            this.generatedColumn = column;
            this.segmentOnLine = true;
        }

        /**
         * Finds or assigns a source index by source id.
         *
         * @param unit the resolved source unit
         * @return its first-appearance index
         */
        private int sourceIndex(@NotNull final SourceUnit unit) {
            final Integer existing = this.sourceIndexes.get(unit.id());
            if (existing != null) {
                return existing;
            }
            final int index = this.sources.size();
            this.sourceIndexes.put(unit.id(), index);
            this.sources.add(unit);
            return index;
        }

        /**
         * Finds or assigns a name index by string equality.
         *
         * @param name the non-null symbol name
         * @return its first-appearance index
         */
        private int nameIndex(@NotNull final String name) {
            final Integer existing = this.nameIndexes.get(name);
            if (existing != null) {
                return existing;
            }
            final int index = this.names.size();
            this.nameIndexes.put(name, index);
            this.names.add(name);
            return index;
        }

        /**
         * Returns sources in first-segment appearance order.
         *
         * @return mutable private list used only during JSON assembly
         */
        @NotNull
        private List<SourceUnit> sources() {
            return this.sources;
        }

        /**
         * Returns names in first-segment appearance order.
         *
         * @return mutable private list used only during JSON assembly
         */
        @NotNull
        private List<String> names() {
            return this.names;
        }

        /**
         * Returns the completed mappings field.
         *
         * @return encoded segment text
         */
        @NotNull
        private CharSequence encoded() {
            return this.encoded;
        }
    }
}
