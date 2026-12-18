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
import de.splatgames.aether.nodes.source.Span;
import de.splatgames.aether.nodes.source.text.LineMap;
import de.splatgames.aether.nodes.source.text.SourceText;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.SortedMap;

/**
 * Writes deterministic JSR-45 SourceDebugExtension (SMAP) text.
 *
 * <p>An output source map chooses one origin per generated line. The first non-space, non-tab character selects its
 * innermost mapping. If that character is absent or unmapped, the first non-empty mapping beginning on the line is
 * used.
 * Explicit line maps use their one-based output keys directly and are sorted numerically regardless of the map's
 * comparator. Files appear in first mapped output-line order. File fields replace CR and LF with spaces and leading
 * spaces or tabs with an underscore because the JDI reader discards leading whitespace.
 *
 * <!-- @formatter:off -->
 * {@snippet lang=java id=smapForJava :
 * final SourceMap sources = SourceMap.create();
 * final SourceUnit unit = sources.addRoot(SourceText.of("guest.pk", "return 42\n"));
 * final CodeWriter out = CodeWriter.create();
 * try (final MappedRegion _ = out.mapped(unit.span(0, 9))) {
 *     out.line("return 42;");
 * }
 * return SmapWriter.write("Guest.java", out.sourceMap(), sources, SmapOptions.defaults());
 * }
 * <!-- @formatter:on -->
 *
 * <h2>Compression</h2>
 * Consecutive output lines of one file are greedily compressed as ascending input runs or repeated-input runs. File ids
 * are printed only for the first run and when the file changes, relying on JSR-45's persistent current file id.
 *
 * <h2>Errors and bounds</h2>
 * Unresolvable selected spans leave a line unmapped and are counted. Output-map export is linear in generated text,
 * mappings and lines; explicit-line export sorts copied entries in {@code O(e log e)} time. SMAP lines above 65535 are
 * written, although Java class-file line-number entries are unsigned 16-bit values and a debugger cannot look them up.
 *
 * <h2>Thread safety</h2>
 * Every method is stateless and thread-safe when the supplied path formatter is thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see SmapOptions
 * @see SmapResult
 */
public final class SmapWriter {

    /**
     * Prevents construction of the stateless writer.
     */
    private SmapWriter() {
        throw new AssertionError("no instances");
    }

    /**
     * Writes an output source map and discards its omission count.
     *
     * @param outputFileName the generated file name; CR and LF are forbidden
     * @param map the generated text and mappings
     * @param sources the source-map lineage owning mapping spans
     * @param options export options
     * @return complete SMAP text with LF line endings
     * @throws NullPointerException if an argument is {@code null}
     * @throws IllegalArgumentException if {@code outputFileName} contains CR or LF
     */
    @NotNull
    public static String write(@NotNull final String outputFileName, @NotNull final OutputSourceMap map,
                               @NotNull final SourceMap sources, @NotNull final SmapOptions options) {
        return writeWithReport(outputFileName, map, sources, options).smap();
    }

    /**
     * Writes explicit one-based output lines and discards their omission count.
     *
     * @param outputFileName the generated file name; CR and LF are forbidden
     * @param lines output-line keys and source spans
     * @param sources the source-map lineage owning spans
     * @param options export options
     * @return complete SMAP text with LF line endings
     * @throws NullPointerException if an argument, key or value is {@code null}
     * @throws IllegalArgumentException if the output name contains CR or LF, or a line key is less than one
     */
    @NotNull
    public static String write(@NotNull final String outputFileName, @NotNull final SortedMap<Integer, Span> lines,
                               @NotNull final SourceMap sources, @NotNull final SmapOptions options) {
        return writeWithReport(outputFileName, lines, sources, options).smap();
    }

    /**
     * Writes an output source map and reports distinct selected mappings whose source location was unavailable.
     *
     * @param outputFileName the generated file name; CR and LF are forbidden
     * @param map the generated text and mappings
     * @param sources the source-map lineage owning mapping spans
     * @param options export options
     * @return SMAP text and omission count
     * @throws NullPointerException if an argument is {@code null}
     * @throws IllegalArgumentException if {@code outputFileName} contains CR or LF
     */
    @NotNull
    public static SmapResult writeWithReport(@NotNull final String outputFileName,
            @NotNull final OutputSourceMap map,
            @NotNull final SourceMap sources,
            @NotNull final SmapOptions options) {
        validate(outputFileName, sources, options);
        Objects.requireNonNull(map, "map");

        final List<Mapping> mappings = map.mappings();
        final RegionSegments runs = RegionSegments.of(mappings, map.text().length());
        final LineMap lineMap = SourceText.of("", map.text()).lines();
        final ResolutionCache cache = new ResolutionCache(mappings.size(), sources, options.resolution());
        final ArrayList<SelectedLine> selected = new ArrayList<>();
        int runCursor = 0;
        int mappingCursor = 0;
        for (int line = 0; line < lineMap.lineCount(); line++) {
            final int lineStart = lineMap.lineStart(line);
            final int contentEnd = lineMap.lineContentEnd(line);
            final int lineEnd = lineMap.lineEnd(line);
            int chosen = -1;
            for (int offset = lineStart; offset < contentEnd; offset++) {
                final char character = map.text().charAt(offset);
                if (character == ' ' || character == '\t') {
                    continue;
                }
                while (runCursor < runs.size() && runs.end(runCursor) <= offset) {
                    runCursor++;
                }
                if (runCursor < runs.size()) {
                    chosen = runs.mapping(runCursor);
                }
                break;
            }
            while (mappingCursor < mappings.size() && mappings.get(mappingCursor).start() < lineStart) {
                mappingCursor++;
            }
            if (chosen < 0) {
                for (int candidate = mappingCursor;
                     candidate < mappings.size() && mappings.get(candidate).start() < lineEnd;
                     candidate++) {
                    if (!mappings.get(candidate).isEmpty()) {
                        chosen = candidate;
                        break;
                    }
                }
            }
            if (chosen >= 0) {
                final SpanResolver.Origin origin = cache.resolve(chosen, mappings.get(chosen));
                if (origin != null) {
                    selected.add(new SelectedLine(line + 1, origin));
                }
            }
        }
        return new SmapResult(build(outputFileName, selected, options), cache.omitted());
    }

    /**
     * Writes copied explicit line entries and reports entries whose source location was unavailable.
     *
     * @param outputFileName the generated file name; CR and LF are forbidden
     * @param lines output-line keys and source spans
     * @param sources the source-map lineage owning spans
     * @param options export options
     * @return SMAP text and omission count
     * @throws NullPointerException if an argument, key or value is {@code null}
     * @throws IllegalArgumentException if the output name contains CR or LF, or a line key is less than one
     */
    @NotNull
    public static SmapResult writeWithReport(@NotNull final String outputFileName,
            @NotNull final SortedMap<Integer, Span> lines,
            @NotNull final SourceMap sources,
            @NotNull final SmapOptions options) {
        validate(outputFileName, sources, options);
        Objects.requireNonNull(lines, "lines");
        final ArrayList<RequestedLine> requests = new ArrayList<>(lines.size());
        for (final Map.Entry<Integer, Span> entry : lines.entrySet()) {
            final Integer outputLine = Objects.requireNonNull(entry.getKey(), "lines key");
            final Span span = Objects.requireNonNull(entry.getValue(), "lines value");
            if (outputLine < 1) {
                throw new IllegalArgumentException("output line must be at least 1: " + outputLine);
            }
            requests.add(new RequestedLine(outputLine, span));
        }
        requests.sort(Comparator.comparingInt(RequestedLine::outputLine));

        final SpanResolver resolver = new SpanResolver(sources, options.resolution());
        final ArrayList<SelectedLine> selected = new ArrayList<>(requests.size());
        int omitted = 0;
        for (final RequestedLine request : requests) {
            final SpanResolver.Origin origin = resolver.resolve(request.span());
            if (origin == null) {
                omitted++;
            } else {
                selected.add(new SelectedLine(request.outputLine(), origin));
            }
        }
        return new SmapResult(build(outputFileName, selected, options), omitted);
    }

    /**
     * Validates arguments shared by both input forms.
     *
     * @param outputFileName the output file name
     * @param sources the source lineage
     * @param options export options
     * @throws NullPointerException if an argument is {@code null}
     * @throws IllegalArgumentException if the output name contains CR or LF
     */
    private static void validate(@NotNull final String outputFileName, @NotNull final SourceMap sources,
                                 @NotNull final SmapOptions options) {
        Objects.requireNonNull(outputFileName, "outputFileName");
        Objects.requireNonNull(sources, "sources");
        Objects.requireNonNull(options, "options");
        if (outputFileName.indexOf('\r') >= 0 || outputFileName.indexOf('\n') >= 0) {
            throw new IllegalArgumentException("output file name must not contain CR or LF");
        }
    }

    /**
     * Builds file and compressed line sections from selected output lines.
     *
     * @param outputFileName the validated generated file name
     * @param selected mapped output lines in ascending order
     * @param options export options
     * @return complete SMAP text
     */
    @NotNull
    private static String build(@NotNull final String outputFileName, @NotNull final List<SelectedLine> selected,
                                @NotNull final SmapOptions options) {
        final ArrayList<SourceUnit> files = new ArrayList<>();
        final Map<SourceId, Integer> fileIndexes = new HashMap<>();
        final ArrayList<ResolvedLine> resolved = new ArrayList<>(selected.size());
        for (final SelectedLine line : selected) {
            final SourceUnit unit = line.origin().unit();
            final Integer existing = fileIndexes.get(unit.id());
            final int fileId;
            if (existing == null) {
                fileId = files.size() + 1;
                files.add(unit);
                fileIndexes.put(unit.id(), fileId);
            } else {
                fileId = existing;
            }
            resolved.add(new ResolvedLine(line.outputLine(), line.origin().line() + 1, fileId));
        }

        final StringBuilder out = new StringBuilder();
        out.append("SMAP\n")
                .append(outputFileName).append('\n')
                .append(options.stratum()).append('\n')
                .append("*S ").append(options.stratum()).append('\n')
                .append("*F\n");
        for (int index = 0; index < files.size(); index++) {
            appendFile(out, index + 1, files.get(index), options);
        }
        out.append("*L\n");
        appendLines(out, resolved);
        return out.append("*E\n").toString();
    }

    /**
     * Appends one sanitized SMAP file declaration.
     *
     * @param out the destination builder
     * @param fileId the one-based file id
     * @param unit the resolved source unit
     * @param options export options
     */
    private static void appendFile(@NotNull final StringBuilder out, final int fileId,
                                   @NotNull final SourceUnit unit, @NotNull final SmapOptions options) {
        final String raw = Objects.requireNonNull(
                options.paths().format(unit), "path formatter returned null for " + unit.id());
        final String formatted = sanitizeFileField(raw);
        final int slash = Math.max(formatted.lastIndexOf('/'), formatted.lastIndexOf('\\'));
        String name = sanitizeFileField(formatted.substring(slash + 1));
        if (name.isEmpty()) {
            name = formatted;
        }
        if (name.isEmpty()) {
            name = unit.id().toString();
        }
        if (formatted.isEmpty() || formatted.equals(name)) {
            out.append(fileId).append(' ').append(name).append('\n');
        } else {
            out.append("+ ").append(fileId).append(' ').append(name).append('\n')
                    .append(formatted).append('\n');
        }
    }

    /**
     * Makes one JDI file field safe for its line-based parser.
     *
     * <p>Line terminators become spaces. Replacing the first leading space or tab with an underscore preserves a
     * visible character where JDI would otherwise discard all leading whitespace. Further whitespace is no longer
     * leading.
     *
     * @param value the path or basename supplied by a formatter
     * @return a single-line value whose first character is not space or tab
     */
    @NotNull
    private static String sanitizeFileField(@NotNull final String value) {
        final String normalized = value.replace('\r', ' ').replace('\n', ' ');
        if (normalized.isEmpty() || (normalized.charAt(0) != ' ' && normalized.charAt(0) != '\t')) {
            return normalized;
        }
        return "_" + normalized.substring(1);
    }

    /**
     * Greedily groups selected lines into ascending or repeated-input runs.
     *
     * @param out the destination builder
     * @param lines selected lines in ascending output order
     */
    private static void appendLines(@NotNull final StringBuilder out, @NotNull final List<ResolvedLine> lines) {
        if (lines.isEmpty()) {
            return;
        }
        int start = 0;
        int previousFile = -1;
        while (start < lines.size()) {
            final ResolvedLine first = lines.get(start);
            RunKind kind = RunKind.SINGLE;
            int count = 1;
            while (start + count < lines.size()) {
                final ResolvedLine next = lines.get(start + count);
                if (next.fileId() != first.fileId()
                        || (long) next.outputLine() != (long) first.outputLine() + count) {
                    break;
                }
                if (kind == RunKind.SINGLE) {
                    if (next.inputLine() == first.inputLine() + 1) {
                        kind = RunKind.ASCENDING;
                    } else if (next.inputLine() == first.inputLine()) {
                        kind = RunKind.REPEATED;
                    } else {
                        break;
                    }
                } else if (kind == RunKind.ASCENDING
                        && (long) next.inputLine() != (long) first.inputLine() + count) {
                    break;
                } else if (kind == RunKind.REPEATED && next.inputLine() != first.inputLine()) {
                    break;
                }
                count++;
            }
            out.append(first.inputLine());
            if (first.fileId() != previousFile) {
                out.append('#').append(first.fileId());
                previousFile = first.fileId();
            }
            if (kind == RunKind.ASCENDING) {
                out.append(',').append(count);
            }
            out.append(':').append(first.outputLine());
            if (kind == RunKind.REPEATED) {
                out.append(',').append(count);
            }
            out.append('\n');
            start += count;
        }
    }

    /**
     * Classifies the compression form of one pending line run.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private enum RunKind {

        /**
         * One line not yet paired with a successor.
         */
        SINGLE,

        /**
         * Consecutive output lines mapped to consecutive input lines.
         */
        ASCENDING,

        /**
         * Consecutive output lines mapped to one repeated input line.
         */
        REPEATED
    }

    /**
     * Holds one copied explicit line request.
     *
     * @param outputLine the positive one-based output line
     * @param span the requested source span
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record RequestedLine(int outputLine, @NotNull Span span) {
    }

    /**
     * Holds one selected generated output line and its resolved origin.
     *
     * @param outputLine the positive one-based output line
     * @param origin the resolved source coordinate
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record SelectedLine(int outputLine, @NotNull SpanResolver.Origin origin) {
    }

    /**
     * Holds primitive values ready for line-section compression.
     *
     * @param outputLine the positive one-based output line
     * @param inputLine the positive one-based source line
     * @param fileId the positive one-based file id
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record ResolvedLine(int outputLine, int inputLine, int fileId) {
    }

    /**
     * Caches resolution once per selected mapping and counts distinct failures.
     *
     * <p>This implementation mirrors {@link SourceMapV3Writer}'s resolution cache so both map formats count
     * selected unavailable mappings consistently.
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
         * Resolution succeeded.
         */
        private static final byte RESOLVED = 2;

        /**
         * Per-mapping resolution state.
         */
        @NotNull
        private final byte[] states;

        /**
         * Per-mapping successful origin.
         */
        @NotNull
        private final SpanResolver.Origin[] origins;

        /**
         * Shared resolver for this export call.
         */
        @NotNull
        private final SpanResolver resolver;

        /**
         * Number of selected mapping indices whose resolution failed.
         */
        private int omitted;

        /**
         * Creates empty fixed-size caches.
         *
         * @param mappings the mapping count
         * @param sources the source lineage
         * @param resolution the provenance mode
         */
        private ResolutionCache(final int mappings, @NotNull final SourceMap sources,
                                @NotNull final SpanResolution resolution) {
            this.states = new byte[mappings];
            this.origins = new SpanResolver.Origin[mappings];
            this.resolver = new SpanResolver(sources, resolution);
        }

        /**
         * Resolves one mapping once.
         *
         * @param index the mapping-list index
         * @param mapping the mapping at that index
         * @return a cached origin, or {@code null} after failure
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
         * @return number of selected mapping indices that failed resolution
         */
        private int omitted() {
            return this.omitted;
        }
    }
}
