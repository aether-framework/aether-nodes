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

package de.splatgames.aether.nodes.diagnostic.render;

import de.splatgames.aether.nodes.diagnostic.render.internal.TextSanitizer;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Range;

/**
 * Measures grapheme clusters in deterministic terminal display columns.
 *
 * <p>Offsets are UTF-16 indices, while returned widths count terminal cells. Tabs advance to the next configured tab
 * stop. Emoji-presentation and Unicode East_Asian_Width wide or full-width clusters occupy two cells. Unsafe controls,
 * format characters, noncharacters and lone surrogates occupy the cells needed by their visible escape spelling, except
 * zero-width joiners and emoji tag characters that are structurally part of an emoji cluster.
 *
 * <h2>Usage</h2>
 * The caller may measure a complete range or one cluster whose boundaries it already established. The overloads
 * without a glyph-set argument use {@link GlyphSet#UNICODE}.
 *
 * <!-- @formatter:off -->
 * <p>{@snippet lang=java id=measureWidth :
 * final String text = "key = 中文";
 * final int columns = TextWidth.displayWidth(text, 0, text.length(), 4);
 * return Integer.toString(columns);
 * }
 * <!-- @formatter:on -->
 *
 * <h2>Thread safety</h2>
 * Every method is pure, stateless and thread-safe. Printable ASCII is scanned directly; other ranges are traversed
 * iteratively by grapheme cluster. Work is linear in the measured UTF-16 range, except each wide-code-point lookup is
 * a binary search across 122 ranges.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see GlyphSet
 */
public final class TextWidth {

    /**
     * Prevents construction of the stateless width facade.
     */
    private TextWidth() {
        throw new AssertionError("no instances");
    }

    /**
     * Measures one caller-delimited grapheme cluster using Unicode renderer glyphs.
     *
     * <p>The caller establishes cluster boundaries. A negative starting column is treated as zero and otherwise only
     * affects tab expansion. Arbitrary text, including lone surrogates and unassigned code points, is accepted.
     *
     * @param text the UTF-16 text containing the cluster
     * @param start the inclusive cluster start
     * @param end the exclusive cluster end
     * @param column the zero-based display column at which the cluster begins
     * @param tabWidth the tab stop width in {@code [1, 16]}
     * @return the prepared display width, or zero for an empty range
     * @throws NullPointerException if {@code text} is {@code null}
     * @throws IndexOutOfBoundsException if the endpoints do not satisfy
     *         {@code 0 <= start <= end <= text.length()}
     * @throws IllegalArgumentException if {@code tabWidth} is outside {@code [1, 16]}
     */
    @Contract(pure = true)
    public static int clusterWidth(@NotNull final CharSequence text, final int start, final int end,
                                   final int column, @Range(from = 1, to = 16) final int tabWidth) {
        return clusterWidth(text, start, end, column, tabWidth, GlyphSet.UNICODE);
    }

    /**
     * Measures one caller-delimited grapheme cluster using a selected renderer glyph repertoire.
     *
     * <p>The caller establishes cluster boundaries. A negative starting column is treated as zero and otherwise only
     * affects tab expansion. Arbitrary text, including lone surrogates and unassigned code points, is accepted.
     *
     * @param text the UTF-16 text containing the cluster
     * @param start the inclusive cluster start
     * @param end the exclusive cluster end
     * @param column the zero-based display column at which the cluster begins
     * @param tabWidth the tab stop width in {@code [1, 16]}
     * @param glyphs the renderer-owned glyph repertoire
     * @return the prepared display width, or zero for an empty range
     * @throws NullPointerException if {@code text} or {@code glyphs} is {@code null}
     * @throws IndexOutOfBoundsException if the endpoints do not satisfy
     *         {@code 0 <= start <= end <= text.length()}
     * @throws IllegalArgumentException if {@code tabWidth} is outside {@code [1, 16]}
     */
    @Contract(pure = true)
    public static int clusterWidth(@NotNull final CharSequence text, final int start, final int end,
                                   final int column, @Range(from = 1, to = 16) final int tabWidth,
                                   @NotNull final GlyphSet glyphs) {
        return TextSanitizer.clusterWidth(text, start, end, column, tabWidth, glyphs);
    }

    /**
     * Measures a range by grapheme cluster using Unicode renderer glyphs.
     *
     * <p>The range begins at display column zero and {@code start} is treated as a cluster boundary. A start between
     * surrogate code units is legal and makes the unmatched code unit visible as an escape.
     *
     * @param text the UTF-16 text containing the range
     * @param start the inclusive range start
     * @param end the exclusive range end
     * @param tabWidth the tab stop width in {@code [1, 16]}
     * @return the display width, or zero for an empty range
     * @throws NullPointerException if {@code text} is {@code null}
     * @throws IndexOutOfBoundsException if the endpoints do not satisfy
     *         {@code 0 <= start <= end <= text.length()}
     * @throws IllegalArgumentException if {@code tabWidth} is outside {@code [1, 16]}
     */
    @Contract(pure = true)
    public static int displayWidth(@NotNull final CharSequence text, final int start, final int end,
                                   @Range(from = 1, to = 16) final int tabWidth) {
        return displayWidth(text, start, end, tabWidth, GlyphSet.UNICODE);
    }

    /**
     * Measures a range by grapheme cluster using a selected renderer glyph repertoire.
     *
     * <p>The range begins at display column zero and {@code start} is treated as a cluster boundary. Printable ASCII
     * without tabs uses an allocation-free fast path. Other input is traversed iteratively and never rejected for its
     * character contents.
     *
     * @param text the UTF-16 text containing the range
     * @param start the inclusive range start
     * @param end the exclusive range end
     * @param tabWidth the tab stop width in {@code [1, 16]}
     * @param glyphs the renderer-owned glyph repertoire
     * @return the display width, saturated at {@link Integer#MAX_VALUE}
     * @throws NullPointerException if {@code text} or {@code glyphs} is {@code null}
     * @throws IndexOutOfBoundsException if the endpoints do not satisfy
     *         {@code 0 <= start <= end <= text.length()}
     * @throws IllegalArgumentException if {@code tabWidth} is outside {@code [1, 16]}
     */
    @Contract(pure = true)
    public static int displayWidth(@NotNull final CharSequence text, final int start, final int end,
                                   @Range(from = 1, to = 16) final int tabWidth,
                                   @NotNull final GlyphSet glyphs) {
        return TextSanitizer.displayWidth(text, start, end, tabWidth, glyphs);
    }

    /**
     * Reports whether a code point is always written as an explicit Unicode escape.
     *
     * <p>The set contains C1 controls, surrogate values, Unicode format characters, all Unicode noncharacters and
     * U+2028/U+2029. C0 controls and U+007F are glyph-set dependent and therefore return {@code false}. Integers
     * outside the Unicode code-point range return {@code false}.
     *
     * @param codePoint the integer to classify
     * @return {@code true} when every glyph set uses {@code <U+XXXX>}
     */
    @Contract(pure = true)
    public static boolean requiresEscape(final int codePoint) {
        return TextSanitizer.requiresEscape(codePoint);
    }

    /**
     * Reports whether a code point is wide or full-width in Unicode 16.0 East_Asian_Width data.
     *
     * @param codePoint the integer to classify
     * @return {@code true} for table properties {@code W} and {@code F}; {@code false} outside the table
     */
    @Contract(pure = true)
    public static boolean isWide(final int codePoint) {
        return TextSanitizer.isWide(codePoint);
    }

    /**
     * Returns the Unicode release used by width classification.
     *
     * @return {@code "16.0"}
     */
    @NotNull
    @Contract(pure = true)
    public static String unicodeVersion() {
        return TextSanitizer.unicodeVersion();
    }

}
