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

package de.splatgames.aether.nodes.source.text;

import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.Debug;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Range;

import java.util.Objects;

/**
 * Holds the immutable decoded text and display name of one source.
 *
 * <h2>Usage</h2>
 * Offsets are zero-based UTF-16 code-unit indices. {@link #length()} is a valid end-of-text position but not a valid
 * argument to {@link #charAt(int)}. A line map converts an offset to a line and a requested column unit.
 *
 * <!-- @formatter:off -->
 * {@snippet lang=java id=positions :
 * final SourceText text = SourceText.of("input.calc", "1 +\n  * 2");
 * final int offset = text.asString().indexOf('*');
 * final LineColumn position = text.lines().lineColumn(offset, ColumnUnit.CODE_POINT);
 * final String location = text.name() + ":" + (position.line() + 1) + ":" + (position.column() + 1);
 * // "input.calc:2:3"
 * return location;
 * }
 * <!-- @formatter:on -->
 *
 * <h2>Contract</h2>
 * Text is retained exactly as supplied, including line endings, NULs, lone surrogates and U+FEFF characters. No
 * normalization or copy is performed because {@link String} is immutable. The byte-order-mark length records bytes
 * removed before decoding; it does not contribute to any text offset and does not cause the text to be inspected.
 * Equality is structural over the name, decoded text and byte-order-mark length. Whether the line map has been built is
 * not observable through equality.
 *
 * <h2>Thread safety</h2>
 * Instances are immutable and thread-safe. Concurrent first calls to {@link #lines()} publish and return one fully
 * constructed line map.
 *
 * <h2>Performance</h2>
 * {@link #asString()} returns the retained {@link String} instance. Hot loops read it into a local variable, then scan
 * the string directly rather than through {@link CharSequence}. {@link #regionEquals(int, String)} compares without
 * making a substring. The line map is created lazily; its first construction performs one linear pass over the text.
 * Equality can inspect the full text when equal-length strings differ late, while repeated string hashes benefit from
 * {@link String}'s own hash caching.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see LineMap
 * @see TextRange
 */
@Debug.Renderer(text = "toString()")
public final class SourceText {

    /**
     * Carries the caller-supplied path, URI or label used for display.
     */
    @NotNull
    private final String name;

    /**
     * Retains the exact decoded UTF-16 contents without normalization.
     */
    @NotNull
    private final String text;

    /**
     * Records how many byte-order-mark bytes were removed before decoding.
     */
    private final int bomLength;

    /**
     * Serializes only the first line-map construction without locking subsequent reads.
     */
    @NotNull
    private final Object linesLock = new Object();

    /**
     * Caches the fully constructed line map after its first request.
     */
    @Nullable
    private volatile LineMap lines;

    /**
     * Stores fields already validated by the public factories.
     *
     * @param name the display name
     * @param text the exact decoded text
     * @param bomLength the removed byte-order-mark length in bytes
     */
    private SourceText(@NotNull final String name, @NotNull final String text, final int bomLength) {
        this.name = name;
        this.text = text;
        this.bomLength = bomLength;
    }

    /**
     * Creates source text with no removed byte-order mark.
     *
     * @param name the display name; an empty name is allowed
     * @param text the exact decoded text; every {@link String} value is allowed
     * @return a new source-text value with a byte-order-mark length of zero
     * @throws NullPointerException if {@code name} or {@code text} is {@code null}
     */
    @NotNull
    @Contract(value = "_, _ -> new", pure = true)
    public static SourceText of(@NotNull final String name, @NotNull final String text) {
        return of(name, text, 0);
    }

    /**
     * Creates source text and records a byte-order mark removed before decoding.
     *
     * <p>The allowed lengths represent no mark, UTF-16, UTF-8 and UTF-32 respectively. The supplied text is never
     * inspected for a mark, and all offsets begin at the first code unit of {@code text}.
     *
     * @param name the display name; an empty name is allowed
     * @param text the exact decoded text; every {@link String} value is allowed
     * @param bomLength removed byte-order-mark bytes; one of {@code 0}, {@code 2}, {@code 3} or {@code 4}
     * @return a new source-text value
     * @throws NullPointerException if {@code name} or {@code text} is {@code null}
     * @throws IllegalArgumentException if {@code bomLength} is not {@code 0}, {@code 2}, {@code 3} or {@code 4}
     */
    @NotNull
    @Contract(value = "_, _, _ -> new", pure = true)
    public static SourceText of(@NotNull final String name, @NotNull final String text,
                                @Range(from = 0, to = 4) final int bomLength) {
        Objects.requireNonNull(name, "name");
        Objects.requireNonNull(text, "text");
        if (bomLength != 0 && bomLength != 2 && bomLength != 3 && bomLength != 4) {
            throw new IllegalArgumentException("bomLength must be 0, 2, 3 or 4: " + bomLength);
        }
        return new SourceText(name, text, bomLength);
    }

    /**
     * Returns the caller-supplied display name.
     *
     * @return the exact path, URI or label supplied at construction
     */
    @NotNull
    @Contract(pure = true)
    public String name() {
        return this.name;
    }

    /**
     * Returns the retained decoded text without copying it.
     *
     * <p>Every call returns the identical {@link String} instance. Hot loops read the result into a local variable and
     * scan that string directly; source operations never need a {@link CharSequence} abstraction.
     *
     * @return the exact string supplied at construction
     */
    @NotNull
    @Contract(pure = true)
    public String asString() {
        return this.text;
    }

    /**
     * Returns the number of UTF-16 code units in the text.
     *
     * @return the text length; also the valid end-of-text offset
     */
    @Contract(pure = true)
    public @Range(from = 0, to = Integer.MAX_VALUE) int length() {
        return this.text.length();
    }

    /**
     * Returns the raw UTF-16 code unit at an offset.
     *
     * <p>No surrogate interpretation is performed; a low surrogate in a valid pair is returned when addressed directly.
     *
     * @param offset a code-unit offset in {@code [0, length())}
     * @return the code unit at {@code offset}
     * @throws IndexOutOfBoundsException if {@code offset} is negative or not less than {@link #length()}
     */
    @Contract(pure = true)
    public char charAt(@Range(from = 0, to = Integer.MAX_VALUE) final int offset) {
        Objects.checkIndex(offset, this.text.length());
        return this.text.charAt(offset);
    }

    /**
     * Returns the number of byte-order-mark bytes removed before decoding.
     *
     * @return {@code 0}, {@code 2}, {@code 3} or {@code 4}
     */
    @Contract(pure = true)
    public @Range(from = 0, to = 4) int bomLength() {
        return this.bomLength;
    }

    /**
     * Returns the lazily built line map of the retained text.
     *
     * <p>Every call returns the same instance. The first call performs one linear pass and may block concurrent first
     * callers; later calls perform no locking.
     *
     * @return the single line map belonging to this text
     * @throws OutOfMemoryError if the text's line count exceeds the JVM's reliable soft array-length limit
     */
    @NotNull
    @Contract(pure = true)
    public LineMap lines() {
        final LineMap cached = this.lines;
        if (cached != null) {
            return cached;
        }
        synchronized (this.linesLock) {
            final LineMap locked = this.lines;
            if (locked != null) {
                return locked;
            }
            final LineMap created = new LineMap(this.text);
            this.lines = created;
            return created;
        }
    }

    /**
     * Returns the substring in a half-open UTF-16 offset range.
     *
     * @param start the inclusive offset
     * @param end the exclusive offset
     * @return the selected text, or the empty string when both endpoints are equal
     * @throws IndexOutOfBoundsException if the endpoints do not satisfy {@code 0 <= start <= end <= length()}
     */
    @NotNull
    @Contract(pure = true)
    public String slice(@Range(from = 0, to = Integer.MAX_VALUE) final int start,
                        @Range(from = 0, to = Integer.MAX_VALUE) final int end) {
        Objects.checkFromToIndex(start, end, this.text.length());
        return this.text.substring(start, end);
    }

    /**
     * Returns the substring selected by a text range.
     *
     * @param range the half-open UTF-16 range to select
     * @return the selected text, or the empty string for an empty range
     * @throws NullPointerException if {@code range} is {@code null}
     * @throws IndexOutOfBoundsException if {@code range.end()} exceeds {@link #length()}
     */
    @NotNull
    @Contract(pure = true)
    public String slice(@NotNull final TextRange range) {
        Objects.requireNonNull(range, "range");
        return this.slice(range.start(), range.end());
    }

    /**
     * Reports whether text beginning at an offset equals an expected string.
     *
     * <p>The comparison allocates no substring. It returns {@code false}, rather than throwing, when the expected
     * string would extend beyond the text. An empty expected string matches every valid offset, including
     * {@link #length()}.
     *
     * @param offset a code-unit offset in {@code [0, length()]}
     * @param expected the exact string to compare case-sensitively
     * @return {@code true} if the complete expected string occurs at {@code offset}
     * @throws NullPointerException if {@code expected} is {@code null}
     * @throws IndexOutOfBoundsException if {@code offset} lies outside {@code [0, length()]}
     */
    @Contract(pure = true)
    public boolean regionEquals(@Range(from = 0, to = Integer.MAX_VALUE) final int offset,
                                @NotNull final String expected) {
        Objects.requireNonNull(expected, "expected");
        if (offset < 0 || offset > this.text.length()) {
            throw new IndexOutOfBoundsException(
                    "offset " + offset + " outside [0, " + this.text.length() + "]");
        }
        return this.text.regionMatches(offset, expected, 0, expected.length());
    }

    /**
     * Compares the display name, byte-order-mark length and exact decoded text.
     *
     * @param other the value to compare
     * @return {@code true} if {@code other} has the same three structural components
     */
    @Override
    @Contract(value = "null -> false", pure = true)
    public boolean equals(@Nullable final Object other) {
        if (this == other) {
            return true;
        }
        return other instanceof final SourceText that
                && this.bomLength == that.bomLength
                && this.name.equals(that.name)
                && this.text.equals(that.text);
    }

    /**
     * Returns the structural hash of the display name, byte-order-mark length and text.
     *
     * @return a hash consistent with {@link #equals(Object)}
     */
    @Override
    @Contract(pure = true)
    public int hashCode() {
        return 31 * (31 * this.name.hashCode() + this.bomLength) + this.text.hashCode();
    }

    /**
     * Returns a bounded summary containing the display name and UTF-16 length but not the source contents.
     *
     * @return a locale-independent summary in the form {@code SourceText[name, length=n]}
     */
    @NotNull
    @Override
    @Contract(pure = true)
    public String toString() {
        return "SourceText[" + this.name + ", length=" + this.text.length() + "]";
    }
}
