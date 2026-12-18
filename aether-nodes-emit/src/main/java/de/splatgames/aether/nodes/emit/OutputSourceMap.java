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

package de.splatgames.aether.nodes.emit;

import de.splatgames.aether.nodes.emit.internal.RegionSegments;
import de.splatgames.aether.nodes.source.Span;
import de.splatgames.aether.nodes.source.text.LineMap;
import de.splatgames.aether.nodes.source.text.SourceText;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/**
 * Stores generated text and its immutable source mappings.
 *
 * <p>Mappings are ordered by generated start ascending, generated end descending and nesting ascending. A mapping at a
 * greater nesting level is contained in its enclosing mapping, including when either mapping is empty. Lookup chooses
 * the innermost non-empty mapping that covers the queried offset. Empty mappings remain visible through
 * {@link #mappings()} and {@link #generatedFor(Span)} but never claim generated text. Invalid lookup coordinates return
 * {@code null}; they do not throw.
 *
 * <!-- @formatter:off -->
 * {@snippet lang=java id=outputSourceMapQueries :
 * final SourceMap sources = SourceMap.create();
 * final SourceUnit unit = sources.addRoot(SourceText.of("answer.pk", "answer = 42"));
 * final CodeWriter out = CodeWriter.create();
 * try (final MappedRegion _ = out.mapped(unit.span(0, 6), "answer")) {
 *     out.write("answer");
 * }
 * final OutputSourceMap map = out.sourceMap();
 * return unit.span(0, 6).equals(map.originAt(3))
 *         && map.generatedFor(unit.span(0, 6)).equals(map.mappings());
 * }
 * <!-- @formatter:on -->
 *
 * <h2>Value and snapshot semantics</h2>
 * A map snapshots both text and mappings when it is created. It deliberately retains identity equality because
 * comparing complete generated texts would be linear and would make the object unsuitable as an accidental value key.
 *
 * <h2>Thread safety and performance</h2>
 * Instances are immutable and thread-safe. Offset lookup is logarithmic in the flattened region count. The first line
 * lookup builds a line index in linear time; subsequent line lookup is logarithmic in the line and region counts.
 * {@link #generatedFor(Span)} scans all mappings. {@link #shifted(int, String)} is linear in text plus mappings.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see CodeWriter#sourceMap()
 */
public final class OutputSourceMap {

    /**
     * Shared empty text and mapping snapshot.
     */
    @NotNull
    private static final OutputSourceMap EMPTY = new OutputSourceMap("", List.of());

    /**
     * Complete generated text.
     */
    @NotNull
    private final String text;

    /**
     * Immutable mappings in generated-range order.
     */
    @NotNull
    private final List<Mapping> mappings;

    /**
     * Lazily line-indexed wrapper around the generated text.
     */
    @NotNull
    private final SourceText sourceText;

    /**
     * Flattened innermost mapping runs used for offset lookup.
     */
    @NotNull
    private final RegionSegments segments;

    /**
     * Creates a snapshot from text and sorted, properly nested mappings.
     *
     * @param text the complete generated text
     * @param sortedMappings mappings sorted by start, reverse end and nesting
     * @throws NullPointerException if either argument or a mapping is {@code null}
     * @throws IllegalArgumentException if a mapping exceeds the generated text or the list order is invalid
     */
    OutputSourceMap(@NotNull final String text, @NotNull final List<Mapping> sortedMappings) {
        this.text = Objects.requireNonNull(text, "text");
        this.mappings = List.copyOf(Objects.requireNonNull(sortedMappings, "sortedMappings"));
        this.sourceText = SourceText.of("", this.text);
        this.segments = RegionSegments.of(this.mappings, this.text.length());
    }

    /**
     * Returns the shared empty generated map.
     *
     * @return a map with empty text and no mappings
     */
    @NotNull
    @Contract(pure = true)
    public static OutputSourceMap empty() {
        return EMPTY;
    }

    /**
     * Returns every mapping in deterministic generated-range order.
     *
     * @return the unmodifiable mapping snapshot
     */
    @NotNull
    @Contract(pure = true)
    public @Unmodifiable List<Mapping> mappings() {
        return this.mappings;
    }

    /**
     * Returns the complete generated text.
     *
     * @return the immutable text snapshot
     */
    @NotNull
    @Contract(pure = true)
    public String text() {
        return this.text;
    }

    /**
     * Finds the innermost source span covering a generated offset.
     *
     * @param offset the zero-based UTF-16 offset; any {@code int} is accepted
     * @return the covering span, or {@code null} outside the text or in unmapped text
     */
    @Nullable
    @Contract(pure = true)
    public Span originAt(final int offset) {
        final int run = this.segments.find(offset);
        if (run < 0) {
            return null;
        }
        final int mapping = this.segments.mapping(run);
        return mapping < 0 ? null : this.mappings.get(mapping).span();
    }

    /**
     * Finds the innermost source span at a generated line and UTF-16 column.
     *
     * <p>Line terminator code units belong to the preceding line and may be mapped. A column at or beyond that line's
     * exclusive end is invalid. U+0085, U+2028 and U+2029 are content, not line terminators. JavaScript source-map
     * consumers treat U+2028 and U+2029 as line breaks, so JavaScript text must escape those characters before
     * source-map export.
     *
     * @param line the zero-based generated line; any {@code int} is accepted
     * @param column the zero-based UTF-16 column; any {@code int} is accepted
     * @return the covering span, or {@code null} for invalid or unmapped coordinates
     */
    @Nullable
    @Contract(pure = true)
    public Span originAt(final int line, final int column) {
        if (line < 0 || column < 0) {
            return null;
        }
        final LineMap lines = this.sourceText.lines();
        if (line >= lines.lineCount()) {
            return null;
        }
        final int start = lines.lineStart(line);
        final int width = lines.lineEnd(line) - start;
        if (column >= width) {
            return null;
        }
        return this.originAt(start + column);
    }

    /**
     * Finds mappings whose source span overlaps a requested span in the same source unit.
     *
     * <p>For two non-empty spans the overlap is half-open. When either span is empty, touching endpoints count as an
     * overlap. Empty generated mappings are included. Results retain {@link #mappings()} order. The operation scans all
     * mappings and performs no source-map lookup.
     *
     * @param span the source range to query
     * @return an unmodifiable list of matching mappings in generated order
     * @throws NullPointerException if {@code span} is {@code null}
     */
    @NotNull
    @Contract(pure = true)
    public @Unmodifiable List<Mapping> generatedFor(@NotNull final Span span) {
        Objects.requireNonNull(span, "span");
        final ArrayList<Mapping> result = new ArrayList<>();
        for (final Mapping mapping : this.mappings) {
            final Span candidate = mapping.span();
            if (!candidate.unit().equals(span.unit())) {
                continue;
            }
            final boolean overlaps = (candidate.isEmpty() || span.isEmpty())
                    ? (candidate.start() <= span.end() && span.start() <= candidate.end())
                    : (candidate.start() < span.end() && span.start() < candidate.end());
            if (overlaps) {
                result.add(mapping);
            }
        }
        return List.copyOf(result);
    }

    /**
     * Embeds the generated snapshot at an offset in enclosing text.
     *
     * <p>The original text must occur exactly at {@code delta}. Every generated mapping endpoint is increased by that
     * offset; source span, name and nesting are unchanged.
     *
     * @param delta the non-negative start of this text in {@code enclosingText}
     * @param enclosingText the complete text that contains this map's text at {@code delta}
     * @return a new map over the enclosing text
     * @throws NullPointerException if {@code enclosingText} is {@code null}
     * @throws IllegalArgumentException if {@code delta} is negative, the embedded range exceeds the enclosing text or
     *         the text at that range differs
     */
    @NotNull
    @Contract(value = "_, _ -> new", pure = true)
    public OutputSourceMap shifted(final int delta, @NotNull final String enclosingText) {
        Objects.requireNonNull(enclosingText, "enclosingText");
        if (delta < 0) {
            throw new IllegalArgumentException("delta must not be negative: " + delta);
        }
        final long end = (long) delta + this.text.length();
        if (end > enclosingText.length()) {
            throw new IllegalArgumentException(
                    "shifted text ends at " + end + " beyond enclosing length " + enclosingText.length());
        }
        if (!enclosingText.regionMatches(delta, this.text, 0, this.text.length())) {
            throw new IllegalArgumentException("enclosing text does not contain the generated text at offset " + delta);
        }
        final ArrayList<Mapping> shifted = new ArrayList<>(this.mappings.size());
        for (final Mapping mapping : this.mappings) {
            shifted.add(new Mapping(
                    mapping.start() + delta,
                    mapping.end() + delta,
                    mapping.span(),
                    mapping.name(),
                    mapping.nesting()));
        }
        return new OutputSourceMap(enclosingText, shifted);
    }

    /**
     * Returns a bounded summary without including generated text or individual mappings.
     *
     * @return the generated text length and mapping count
     */
    @NotNull
    @Override
    @Contract(pure = true)
    public String toString() {
        return "OutputSourceMap[length=" + this.text.length() + ", mappings=" + this.mappings.size() + "]";
    }
}
