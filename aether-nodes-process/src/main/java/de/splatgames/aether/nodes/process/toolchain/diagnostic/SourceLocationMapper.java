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

package de.splatgames.aether.nodes.process.toolchain.diagnostic;

import de.splatgames.aether.nodes.source.SourceId;
import de.splatgames.aether.nodes.source.SourceMap;
import de.splatgames.aether.nodes.source.SourceUnit;
import de.splatgames.aether.nodes.source.Span;
import de.splatgames.aether.nodes.source.text.ColumnUnit;
import de.splatgames.aether.nodes.source.text.LineMap;
import de.splatgames.aether.nodes.source.text.SourceText;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.List;
import java.util.Objects;

/**
 * Implements presumed-name and generated-file source attribution over immutable indexes.
 *
 * <p>Ambiguous presumed positions fall back to the complete guest line. Physical generated-file positions have no such
 * fallback because no guest line is known independently of the generated source map.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class SourceLocationMapper implements LocationMapper {

    /**
     * Maximum generated candidates refined for one presumed position.
     */
    private static final int MAX_CANDIDATES = 64;

    /**
     * Shared mapper that never attributes a position.
     */
    @NotNull
    static final LocationMapper NONE = location -> {
        Objects.requireNonNull(location, "location");
        return null;
    };

    /**
     * Opaque presumed-name associations.
     */
    @NotNull
    private final PresumedNames names;

    /**
     * Source-map lineage used to validate every result.
     */
    @NotNull
    private final SourceMap sources;

    /**
     * Generated file spelling used for direct positions.
     */
    @Nullable
    private final String generatedFileName;

    /**
     * Generated text and line map, when supplied.
     */
    @Nullable
    private final SourceText generatedText;

    /**
     * Generated-to-guest origin lookup, when supplied.
     */
    @Nullable
    private final GeneratedSourceMap generatedMap;

    /**
     * Inverse {@code #line} index, when generated text was supplied.
     */
    @Nullable
    private final LineDirectives directives;

    /**
     * Creates eager immutable generated-text indexes.
     *
     * @param names presumed-name associations
     * @param sources source-map lineage
     * @param generatedFileName optional generated file spelling
     * @param generatedText optional generated source text
     * @param generatedMap optional origin lookup
     */
    SourceLocationMapper(@NotNull final PresumedNames names,
            @NotNull final SourceMap sources,
            @Nullable final String generatedFileName,
            @Nullable final String generatedText,
            @Nullable final GeneratedSourceMap generatedMap) {
        this.names = names;
        this.sources = sources;
        this.generatedFileName = generatedFileName;
        this.generatedText = generatedText == null ? null : SourceText.of("generated", generatedText);
        this.generatedMap = generatedMap;
        this.directives = generatedText == null ? null : new LineDirectives(generatedText);
    }

    /**
     * Maps a presumed guest location or a physical generated-file location.
     *
     * @param location validated tool position
     * @return validated guest span, a whole-line fallback, or {@code null}
     * @throws NullPointerException if {@code location} is {@code null}
     * @throws IllegalStateException if a matched source unit's text origin was swept
     */
    @Nullable
    @Override
    public Span map(@NotNull final ToolLocation location) {
        Objects.requireNonNull(location, "location");
        if (location.line() == 0) {
            return null;
        }
        final SourceId presumedId = this.names.unitOf(location.file());
        if (presumedId != null) {
            return this.mapPresumed(location, presumedId);
        }
        if (this.generatedFileName != null && this.generatedText != null && this.generatedMap != null
                && fileNamesMatch(location.file(), this.generatedFileName)) {
            return this.mapGenerated(location);
        }
        return null;
    }

    /**
     * Maps one opaque presumed name and refines it when generated mapping is unambiguous.
     *
     * @param location tool position
     * @param id associated guest unit id
     * @return whole guest line, refined span, or {@code null} for a stale or out-of-range unit
     */
    @Nullable
    private Span mapPresumed(@NotNull final ToolLocation location, @NotNull final SourceId id) {
        final SourceUnit unit = this.sources.findUnit(id);
        if (unit == null) {
            return null;
        }
        final LineMap guestLines = unit.text().lines();
        if (location.line() > guestLines.lineCount()) {
            return null;
        }
        final int guestLine = location.line() - 1;
        final Span wholeLine = unit.span(guestLines.lineStart(guestLine), guestLines.lineContentEnd(guestLine));
        if (location.column() == 0 || this.generatedText == null || this.generatedMap == null
                || this.directives == null) {
            return wholeLine;
        }
        final List<Integer> candidates = this.directives.candidates(location.file(), location.line());
        if (candidates.isEmpty() || candidates.size() > MAX_CANDIDATES) {
            return wholeLine;
        }
        Span unique = null;
        for (final int candidate : candidates) {
            final Integer column = this.convertColumn(candidate, location.column(), location.columnKind());
            if (column == null) {
                continue;
            }
            final Span mapped = this.valid(this.generatedMap.originAt(candidate, column));
            if (mapped == null) {
                continue;
            }
            if (unique == null) {
                unique = mapped;
            } else if (!unique.equals(mapped)) {
                return wholeLine;
            }
        }
        return unique == null ? wholeLine : unique;
    }

    /**
     * Maps a physical position in the generated file without a whole-line fallback.
     *
     * @param location generated-file location
     * @return validated guest origin, or {@code null}
     */
    @Nullable
    private Span mapGenerated(@NotNull final ToolLocation location) {
        final LineMap lines = Objects.requireNonNull(this.generatedText, "generatedText").lines();
        if (location.line() > lines.lineCount() || location.column() == 0) {
            return null;
        }
        final int line = location.line() - 1;
        final Integer column = this.convertColumn(line, location.column(), location.columnKind());
        if (column == null) {
            return null;
        }
        return this.valid(Objects.requireNonNull(this.generatedMap, "generatedMap").originAt(line, column));
    }

    /**
     * Converts a one-based tool column to a zero-based generated UTF-16 column.
     *
     * @param line zero-based generated line
     * @param column one-based external column
     * @param kind external column unit
     * @return UTF-16 column, or {@code null} when display semantics are not safely convertible
     */
    @Nullable
    private Integer convertColumn(final int line,
            final int column,
            @NotNull final ToolLocation.ColumnKind kind) {
        final SourceText text = Objects.requireNonNull(this.generatedText, "generatedText");
        final LineMap lines = text.lines();
        if (line < 0 || line >= lines.lineCount() || column < 1) {
            return null;
        }
        final int start = lines.lineStart(line);
        final int end = lines.lineContentEnd(line);
        final int requested = column - 1;
        return switch (kind) {
            case BYTE -> lines.offsetOf(line, requested, ColumnUnit.UTF8) - start;
            case CODE_POINT -> lines.offsetOf(line, requested, ColumnUnit.CODE_POINT) - start;
            case UTF16 -> requested;
            case DISPLAY, UNKNOWN -> lines.isAsciiLine(line) && !containsTab(text.asString(), start, end)
                    ? requested
                    : null;
            default -> null;
        };
    }

    /**
     * Reports whether a generated line contains a tab that makes display columns ambiguous.
     *
     * @param text complete generated text
     * @param start inclusive line-content start
     * @param end exclusive line-content end
     * @return {@code true} when a tab occurs in the selected range
     */
    private static boolean containsTab(@NotNull final String text, final int start, final int end) {
        return text.indexOf('\t', start, end) >= 0;
    }

    /**
     * Rejects a generated span whose source unit is absent or shorter than the span.
     *
     * @param span candidate origin
     * @return the unchanged valid span, or {@code null}
     */
    @Nullable
    private Span valid(@Nullable final Span span) {
        if (span == null) {
            return null;
        }
        final SourceUnit unit = this.sources.findUnit(span.unit());
        return unit != null && span.end() <= unit.length() ? span : null;
    }

    /**
     * Compares exact generated names or path suffixes at a separator boundary.
     *
     * @param first tool-reported name
     * @param second configured generated name
     * @return {@code true} when either is the other's complete path suffix
     */
    private static boolean fileNamesMatch(@NotNull final String first, @NotNull final String second) {
        return !second.isEmpty()
                && (first.equals(second) || suffixAtSeparator(first, second) || suffixAtSeparator(second, first));
    }

    /**
     * Reports whether {@code suffix} is a complete path suffix of {@code path}.
     *
     * @param path possible longer path
     * @param suffix possible shorter file spelling
     * @return {@code true} when the suffix starts after slash or backslash
     */
    private static boolean suffixAtSeparator(@NotNull final String path, @NotNull final String suffix) {
        if (path.length() <= suffix.length() || !path.endsWith(suffix)) {
            return false;
        }
        final char separator = path.charAt(path.length() - suffix.length() - 1);
        return separator == '/' || separator == '\\';
    }
}
