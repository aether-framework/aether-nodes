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

package de.splatgames.aether.nodes.source;

import de.splatgames.aether.nodes.source.text.TextRange;
import java.util.Objects;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Range;

/**
 * Locates a half-open range of UTF-16 offsets inside one source unit.
 *
 * <p>A span contains offsets from {@link #start()} inclusive to {@link #end()} exclusive. Its source id is meaningful
 * only within one {@link SourceMap} lineage. Provenance is carried by the identified {@link SourceUnit}, never by the
 * span itself.
 *
 * <h2>Usage</h2>
 * <!-- @formatter:off -->
 * {@snippet lang=java id=spans :
 * final SourceUnit unit = SourceUnit.standalone(SourceText.of("input.calc", "1 + * 2"));
 * final Span star = unit.span(4, 5);
 * final String shown = star + " " + unit.map().text(star);
 * // "#0:4..5 *"
 * return shown;
 * }
 * <!-- @formatter:on -->
 *
 * <h2>Thread safety</h2>
 * The record is immutable and thread-safe.
 *
 * @param unit the source unit containing the range
 * @param start the inclusive UTF-16 offset
 * @param end the exclusive UTF-16 offset
 * @author Erik Pförtner
 * @since 0.1.0
 * @see SourceUnit#span(int, int)
 * @see TextRange
 */
public record Span(@NotNull SourceId unit,
                   @Range(from = 0, to = Integer.MAX_VALUE) int start,
                   @Range(from = 0, to = Integer.MAX_VALUE) int end) {

    /**
     * Validates and creates a source span.
     *
     * @throws NullPointerException if {@code unit} is {@code null}
     * @throws IllegalArgumentException if the endpoints do not satisfy {@code 0 <= start <= end}
     */
    @SuppressWarnings("RequireJavadocComplete")
    public Span {
        Objects.requireNonNull(unit, "unit");
        if (start < 0 || end < start) {
            throw new IllegalArgumentException(
                    "invalid span " + unit + ":[" + start + ", " + end + "): requires 0 <= start <= end");
        }
    }

    /**
     * Creates a span with the given unit and endpoints.
     *
     * @param unit the source unit containing the range
     * @param start the inclusive UTF-16 offset
     * @param end the exclusive UTF-16 offset
     * @return a new span with the supplied components
     * @throws NullPointerException if {@code unit} is {@code null}
     * @throws IllegalArgumentException if the endpoints do not satisfy {@code 0 <= start <= end}
     */
    @NotNull
    @Contract(value = "_, _, _ -> new", pure = true)
    public static Span of(@NotNull final SourceId unit,
                          @Range(from = 0, to = Integer.MAX_VALUE) final int start,
                          @Range(from = 0, to = Integer.MAX_VALUE) final int end) {
        return new Span(unit, start, end);
    }

    /**
     * Creates a span from a lineage-local unit index and endpoints.
     *
     * @param unitIndex the non-negative source-unit index
     * @param start the inclusive UTF-16 offset
     * @param end the exclusive UTF-16 offset
     * @return a new span with the supplied components
     * @throws IllegalArgumentException if {@code unitIndex} is negative or the endpoints do not satisfy
     *         {@code 0 <= start <= end}
     */
    @NotNull
    @Contract(value = "_, _, _ -> new", pure = true)
    public static Span of(@Range(from = 0, to = Integer.MAX_VALUE) final int unitIndex,
                          @Range(from = 0, to = Integer.MAX_VALUE) final int start,
                          @Range(from = 0, to = Integer.MAX_VALUE) final int end) {
        return new Span(SourceId.of(unitIndex), start, end);
    }

    /**
     * Creates a span by attaching a source unit to a text-local range.
     *
     * @param unit the source unit containing the range
     * @param range the half-open text-local range
     * @return a new span containing the range endpoints
     * @throws NullPointerException if {@code unit} or {@code range} is {@code null}
     */
    @NotNull
    @Contract(value = "_, _ -> new", pure = true)
    public static Span of(@NotNull final SourceId unit, @NotNull final TextRange range) {
        Objects.requireNonNull(unit, "unit");
        Objects.requireNonNull(range, "range");
        return new Span(unit, range.start(), range.end());
    }

    /**
     * Creates an empty span at an offset.
     *
     * @param unit the source unit containing the position
     * @param offset the non-negative start and end offset
     * @return a new span {@code [offset, offset)}
     * @throws NullPointerException if {@code unit} is {@code null}
     * @throws IllegalArgumentException if {@code offset} is negative
     */
    @NotNull
    @Contract(value = "_, _ -> new", pure = true)
    public static Span empty(@NotNull final SourceId unit,
                             @Range(from = 0, to = Integer.MAX_VALUE) final int offset) {
        return new Span(unit, offset, offset);
    }

    /**
     * Returns the number of UTF-16 code units covered by the span.
     *
     * @return {@code end - start}
     */
    @Contract(pure = true)
    public @Range(from = 0, to = Integer.MAX_VALUE) int length() {
        return this.end - this.start;
    }

    /**
     * Reports whether both endpoints are equal.
     *
     * @return {@code true} when the span contains no offset
     */
    @Contract(pure = true)
    public boolean isEmpty() {
        return this.start == this.end;
    }

    /**
     * Returns the text-local range without the source-unit identity.
     *
     * @return a new range containing the same endpoints
     */
    @NotNull
    @Contract(value = "-> new", pure = true)
    public TextRange range() {
        return TextRange.of(this.start, this.end);
    }

    /**
     * Reports whether an offset lies inside the half-open span.
     *
     * @param offset the offset to test; any {@code int} is accepted
     * @return {@code true} if {@code start <= offset < end}
     */
    @Contract(pure = true)
    public boolean contains(final int offset) {
        return this.start <= offset && offset < this.end;
    }

    /**
     * Reports whether another span from the same unit lies wholly within this span.
     *
     * <p>An empty span at the exclusive end is contained. A span from another unit is never contained, even when its
     * endpoints are equal.
     *
     * @param other the span to test
     * @return {@code true} if the unit is equal and both endpoints lie within this span's endpoint interval
     * @throws NullPointerException if {@code other} is {@code null}
     */
    @Contract(pure = true)
    public boolean contains(@NotNull final Span other) {
        Objects.requireNonNull(other, "other");
        return this.unit.equals(other.unit) && this.start <= other.start && other.end <= this.end;
    }

    /**
     * Returns the smallest span covering this span and another span in the same unit.
     *
     * <p>If the ranges are disjoint, the returned span includes the gap between them.
     *
     * @param other the span to cover together with this span
     * @return a span from the lesser start to the greater end in this unit
     * @throws NullPointerException if {@code other} is {@code null}
     * @throws IllegalArgumentException if {@code other} identifies a different unit
     */
    @NotNull
    @Contract(pure = true)
    public Span cover(@NotNull final Span other) {
        Objects.requireNonNull(other, "other");
        if (!this.unit.equals(other.unit)) {
            throw new IllegalArgumentException(
                    "cannot cover spans of different units: " + this + " and " + other);
        }
        return new Span(this.unit, Math.min(this.start, other.start), Math.max(this.end, other.end));
    }

    /**
     * Returns the lineage-local unit and half-open endpoint notation.
     *
     * @return a value such as {@code #3:5..6}
     */
    @NotNull
    @Override
    @Contract(pure = true)
    public String toString() {
        return this.unit + ":" + this.start + ".." + this.end;
    }
}
