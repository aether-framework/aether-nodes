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

package de.splatgames.aether.nodes.diagnostic.render.internal;

import de.splatgames.aether.nodes.diagnostic.render.GlyphSet;
import java.util.Arrays;
import java.util.Objects;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;

/**
 * Applies the cluster, escape and display-width rules shared by diagnostic renderers.
 *
 * <p>The immutable {@code \X} pattern matches the source layer's grapheme segmentation. A fresh matcher is confined to
 * each call. Printable ASCII ranges avoid matcher creation because each code unit is one complete display cell.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@ApiStatus.Internal
public final class TextSanitizer {

    /**
     * Shared extended-grapheme-cluster pattern; matchers remain call-local.
     */
    @NotNull
    private static final Pattern CLUSTER = Pattern.compile("\\X");

    /**
     * Locale-independent upper-case hexadecimal digits.
     */
    @NotNull
    private static final String HEX = "0123456789ABCDEF";

    /**
     * Unicode dotted circle used to make an orphan combining mark visible.
     */
    private static final int DOTTED_CIRCLE = 0x25CC;

    /**
     * Unicode zero-width joiner retained only inside an emoji cluster.
     */
    private static final int ZERO_WIDTH_JOINER = 0x200D;

    /**
     * First emoji tag character retained only inside an emoji cluster.
     */
    private static final int EMOJI_TAG_START = 0xE0020;

    /**
     * Last emoji tag character retained only inside an emoji cluster.
     */
    private static final int EMOJI_TAG_END = 0xE007F;

    /**
     * Unicode text-presentation override that makes the preceding emoji character pictographic.
     */
    private static final int VARIATION_SELECTOR_16 = 0xFE0F;

    /**
     * Prevents construction of the stateless character-rules holder.
     */
    private TextSanitizer() {
        throw new AssertionError("no instances");
    }

    /**
     * Returns grapheme-cluster starts in a half-open range followed by an end sentinel.
     *
     * <p>A range beginning between a surrogate pair is legal; the unmatched surrogate becomes its own cluster. The
     * operation is linear in the range length and allocates one matcher and one exact-sized result array.
     *
     * @param text the UTF-16 text to segment
     * @param start the inclusive range start
     * @param end the exclusive range end
     * @return cluster starts followed by {@code end}; an empty range returns only {@code end}
     * @throws NullPointerException if {@code text} is {@code null}
     * @throws IndexOutOfBoundsException if the endpoints do not satisfy
     *         {@code 0 <= start <= end <= text.length()}
     */
    @NotNull
    @Contract(pure = true)
    public static int[] clusterStarts(@NotNull final CharSequence text, final int start, final int end) {
        Objects.requireNonNull(text, "text");
        Objects.checkFromToIndex(start, end, text.length());
        if (start == end) {
            return new int[]{end};
        }
        int[] starts = new int[Math.min(16, end - start + 1)];
        int size = 0;
        final int matcherEnd = graphemeMatcherEnd(text, end);
        final Matcher matcher = CLUSTER.matcher(text).region(start, matcherEnd);
        while (matcher.find()) {
            if (size == starts.length) {
                starts = Arrays.copyOf(starts, Math.min(end - start + 1, starts.length * 2));
            }
            starts[size++] = matcher.start();
        }
        if (matcherEnd < end) {
            if (size == starts.length) {
                starts = Arrays.copyOf(starts, size + 1);
            }
            starts[size++] = matcherEnd;
        }
        if (size == starts.length) {
            starts = Arrays.copyOf(starts, size + 1);
        }
        starts[size++] = end;
        return Arrays.copyOf(starts, size);
    }

    /**
     * Measures one caller-delimited grapheme cluster in terminal display columns.
     *
     * @param text the text containing the cluster
     * @param start the inclusive cluster start
     * @param end the exclusive cluster end
     * @param column the zero-based starting display column; negative values mean zero
     * @param tabWidth the tab stop width in {@code [1, 16]}
     * @param glyphs the renderer-owned glyph repertoire
     * @return the prepared cluster width, saturated at {@link Integer#MAX_VALUE}
     * @throws NullPointerException if {@code text} or {@code glyphs} is {@code null}
     * @throws IndexOutOfBoundsException if the endpoints do not identify a range in {@code text}
     * @throws IllegalArgumentException if {@code tabWidth} is outside {@code [1, 16]}
     */
    @Contract(pure = true)
    public static int clusterWidth(@NotNull final CharSequence text, final int start, final int end,
                                   final int column, final int tabWidth, @NotNull final GlyphSet glyphs) {
        validate(text, start, end, tabWidth, glyphs);
        if (start == end) {
            return 0;
        }
        final int safeColumn = Math.max(0, column);
        if (isSingle(text, start, end, '\t')) {
            return tabWidth - safeColumn % tabWidth;
        }
        if (escapesBecauseUnsafe(text, start, end)) {
            return escapedRangeWidth(text, start, end);
        }
        final int first = codePointAt(text, start, end);
        if (containsControl(text, start, end)) {
            return glyphs == GlyphSet.UNICODE
                    ? Character.codePointCount(text, start, end)
                    : escapedRangeWidth(text, start, end);
        }
        if (isOrphanMark(first)) {
            return glyphs == GlyphSet.UNICODE ? 1 : escapedRangeWidth(text, start, end);
        }
        if (isEmojiCluster(text, start, end) || EastAsianWidth.isWide(first)) {
            return 2;
        }
        return 1;
    }

    /**
     * Appends one cluster in its safe printable form and returns its display width.
     *
     * @param out the destination builder
     * @param text the text containing the cluster
     * @param start the inclusive cluster start
     * @param end the exclusive cluster end
     * @param column the zero-based starting display column; negative values mean zero
     * @param tabWidth the tab stop width in {@code [1, 16]}
     * @param glyphs the renderer-owned glyph repertoire
     * @return the appended display width, saturated at {@link Integer#MAX_VALUE}
     * @throws NullPointerException if {@code out}, {@code text} or {@code glyphs} is {@code null}
     * @throws IndexOutOfBoundsException if the endpoints do not identify a range in {@code text}
     * @throws IllegalArgumentException if {@code tabWidth} is outside {@code [1, 16]}
     */
    public static int appendCluster(@NotNull final StringBuilder out, @NotNull final CharSequence text,
                                    final int start, final int end, final int column, final int tabWidth,
                                    @NotNull final GlyphSet glyphs) {
        Objects.requireNonNull(out, "out");
        validate(text, start, end, tabWidth, glyphs);
        if (start == end) {
            return 0;
        }
        final int width = clusterWidth(text, start, end, column, tabWidth, glyphs);
        if (isSingle(text, start, end, '\t')) {
            out.append(" ".repeat(width));
            return width;
        }
        if (escapesBecauseUnsafe(text, start, end)) {
            appendEscapedRange(out, text, start, end);
            return width;
        }
        final int first = codePointAt(text, start, end);
        if (containsControl(text, start, end)) {
            if (glyphs == GlyphSet.UNICODE) {
                appendControlPictures(out, text, start, end);
            } else {
                appendEscapedRange(out, text, start, end);
            }
            return width;
        }
        if (isOrphanMark(first)) {
            if (glyphs == GlyphSet.UNICODE) {
                out.appendCodePoint(DOTTED_CIRCLE).append(text, start, end);
            } else {
                appendEscapedRange(out, text, start, end);
            }
            return width;
        }
        out.append(text, start, end);
        return width;
    }

    /**
     * Reports whether one cluster is represented by one or more explicit Unicode escapes.
     *
     * @param text the text containing the cluster
     * @param start the inclusive cluster start
     * @param end the exclusive cluster end
     * @param glyphs the renderer-owned glyph repertoire
     * @return {@code true} for unsafe clusters and for ASCII control or orphan-mark fallbacks
     * @throws NullPointerException if {@code text} or {@code glyphs} is {@code null}
     * @throws IndexOutOfBoundsException if the endpoints do not identify a range in {@code text}
     */
    @Contract(pure = true)
    public static boolean escapes(@NotNull final CharSequence text, final int start, final int end,
                                  @NotNull final GlyphSet glyphs) {
        Objects.requireNonNull(text, "text");
        Objects.requireNonNull(glyphs, "glyphs");
        Objects.checkFromToIndex(start, end, text.length());
        if (start == end || isSingle(text, start, end, '\t')) {
            return false;
        }
        if (escapesBecauseUnsafe(text, start, end)) {
            return true;
        }
        if (glyphs == GlyphSet.UNICODE) {
            return false;
        }
        final int first = codePointAt(text, start, end);
        return containsControl(text, start, end) || isOrphanMark(first);
    }

    /**
     * Reports whether a code point is wide or full-width in the generated Unicode table.
     *
     * @param codePoint the integer to classify
     * @return the generated-table result
     */
    @Contract(pure = true)
    public static boolean isWide(final int codePoint) {
        return EastAsianWidth.isWide(codePoint);
    }

    /**
     * Returns the Unicode release represented by display-width data.
     *
     * @return the generated-table version
     */
    @NotNull
    @Contract(pure = true)
    public static String unicodeVersion() {
        return EastAsianWidth.unicodeVersion();
    }

    /**
     * Reports whether a code point is always rendered as an explicit Unicode escape.
     *
     * @param codePoint the integer to classify
     * @return {@code true} for C1 controls, surrogates, format characters, noncharacters and Unicode line separators
     */
    @Contract(pure = true)
    public static boolean requiresEscape(final int codePoint) {
        if (codePoint < 0x80 || codePoint > Character.MAX_CODE_POINT) {
            return false;
        }
        return codePoint <= 0x9F
                || (codePoint >= Character.MIN_SURROGATE && codePoint <= Character.MAX_SURROGATE)
                || Character.getType(codePoint) == Character.FORMAT
                || (codePoint >= 0xFDD0 && codePoint <= 0xFDEF)
                || (codePoint & 0xFFFE) == 0xFFFE
                || codePoint == 0x2028
                || codePoint == 0x2029;
    }

    /**
     * Returns the number of ASCII columns in an explicit {@code <U+XXXX>} escape.
     *
     * @param codePoint the non-negative code point written in upper-case hexadecimal
     * @return eight columns for BMP values and one additional column for each hexadecimal digit beyond four
     * @throws IllegalArgumentException if {@code codePoint} is negative
     */
    @Contract(pure = true)
    public static int escapeWidth(final int codePoint) {
        if (codePoint < 0) {
            throw new IllegalArgumentException("codePoint must not be negative: " + codePoint);
        }
        final int digits = Math.max(4, (32 - Integer.numberOfLeadingZeros(codePoint) + 3) >> 2);
        return 4 + digits;
    }

    /**
     * Appends an upper-case, at-least-four-digit explicit Unicode escape.
     *
     * @param out the destination builder
     * @param codePoint the non-negative code point to name
     * @throws NullPointerException if {@code out} is {@code null}
     * @throws IllegalArgumentException if {@code codePoint} is negative
     */
    public static void appendEscape(@NotNull final StringBuilder out, final int codePoint) {
        Objects.requireNonNull(out, "out");
        if (codePoint < 0) {
            throw new IllegalArgumentException("codePoint must not be negative: " + codePoint);
        }
        final int digits = Math.max(4, (32 - Integer.numberOfLeadingZeros(codePoint) + 3) >> 2);
        out.append("<U+");
        for (int shift = (digits - 1) * 4; shift >= 0; shift -= 4) {
            out.append(HEX.charAt(codePoint >>> shift & 0xF));
        }
        out.append('>');
    }

    /**
     * Converts an arbitrary message into one safe printable line.
     *
     * <p>Tab, LF, CR, CRLF, vertical tab and form feed each become one space. Every other grapheme cluster follows the
     * same rules as source text, so controls, noncharacters and bidi formatting cannot introduce terminal structure.
     * Work is linear in the message length.
     *
     * @param message the unsanitized user-facing message
     * @param glyphs the renderer-owned glyph repertoire
     * @return a safe printable message with no line terminator
     * @throws NullPointerException if {@code message} or {@code glyphs} is {@code null}
     */
    @NotNull
    public static String sanitizeMessage(@NotNull final String message, @NotNull final GlyphSet glyphs) {
        Objects.requireNonNull(message, "message");
        Objects.requireNonNull(glyphs, "glyphs");
        if (isPrintableAscii(message, 0, message.length())) {
            return message;
        }
        final int[] starts = clusterStarts(message, 0, message.length());
        final StringBuilder result = new StringBuilder(message.length());
        int column = 0;
        for (int index = 0; index + 1 < starts.length; index++) {
            final int start = starts[index];
            final int end = starts[index + 1];
            if (isMessageWhitespace(message, start, end)) {
                result.append(' ');
                column = saturatedAdd(column, 1);
            } else {
                column = saturatedAdd(column, appendCluster(result, message, start, end, column, 4, glyphs));
            }
        }
        return result.toString();
    }

    /**
     * Elides the middle of already sanitized text without splitting a grapheme cluster.
     *
     * <p>When elision is necessary, each side receives {@code (limitColumns - 3) / 2} columns. The separator is three
     * dots for {@link GlyphSet#ASCII} and one ellipsis glyph for {@link GlyphSet#UNICODE}. The conservative
     * three-column reservation keeps either form within the requested budget; an ASCII budget below three returns the
     * corresponding leading prefix of the three-dot separator.
     *
     * @param sanitized the safe printable text to shorten
     * @param limitColumns the non-negative display-column budget
     * @param glyphs the renderer-owned glyph repertoire
     * @return the unchanged input or a cluster-safe middle-elided value
     * @throws NullPointerException if {@code sanitized} or {@code glyphs} is {@code null}
     * @throws IllegalArgumentException if {@code limitColumns} is negative
     */
    @NotNull
    public static String middleElide(@NotNull final String sanitized, final int limitColumns,
                                     @NotNull final GlyphSet glyphs) {
        Objects.requireNonNull(sanitized, "sanitized");
        Objects.requireNonNull(glyphs, "glyphs");
        if (limitColumns < 0) {
            throw new IllegalArgumentException("limitColumns must not be negative: " + limitColumns);
        }
        if (displayWidth(sanitized, 0, sanitized.length(), 4, glyphs) <= limitColumns) {
            return sanitized;
        }
        final String separator = glyphs == GlyphSet.ASCII ? "..." : "…";
        if (limitColumns < separator.length()) {
            return separator.substring(0, limitColumns);
        }
        final int[] starts = clusterStarts(sanitized, 0, sanitized.length());
        final int sideBudget = Math.max(0, (limitColumns - 3) / 2);
        int prefixEnd = 0;
        int prefixWidth = 0;
        for (int index = 0; index + 1 < starts.length; index++) {
            final int width = clusterWidth(sanitized, starts[index], starts[index + 1], prefixWidth, 4, glyphs);
            if (saturatedAdd(prefixWidth, width) > sideBudget) {
                break;
            }
            prefixWidth += width;
            prefixEnd = starts[index + 1];
        }
        int suffixStart = sanitized.length();
        int suffixWidth = 0;
        for (int index = starts.length - 2; index >= 0; index--) {
            final int width = clusterWidth(sanitized, starts[index], starts[index + 1], 0, 4, glyphs);
            if (saturatedAdd(suffixWidth, width) > sideBudget || starts[index] < prefixEnd) {
                break;
            }
            suffixWidth += width;
            suffixStart = starts[index];
        }
        return sanitized.substring(0, prefixEnd) + separator + sanitized.substring(suffixStart);
    }

    /**
     * Measures a range by grapheme clusters, using the printable-ASCII fast path where possible.
     *
     * @param text the text containing the range
     * @param start the inclusive range start
     * @param end the exclusive range end
     * @param tabWidth the tab stop width in {@code [1, 16]}
     * @param glyphs the renderer-owned glyph repertoire
     * @return the display width, saturated at {@link Integer#MAX_VALUE}
     * @throws NullPointerException if {@code text} or {@code glyphs} is {@code null}
     * @throws IndexOutOfBoundsException if the endpoints do not identify a range in {@code text}
     * @throws IllegalArgumentException if {@code tabWidth} is outside {@code [1, 16]}
     */
    @Contract(pure = true)
    public static int displayWidth(@NotNull final CharSequence text, final int start, final int end,
                                   final int tabWidth, @NotNull final GlyphSet glyphs) {
        validate(text, start, end, tabWidth, glyphs);
        if (isPrintableAscii(text, start, end)) {
            return end - start;
        }
        int column = 0;
        final int matcherEnd = graphemeMatcherEnd(text, end);
        final Matcher matcher = CLUSTER.matcher(text).region(start, matcherEnd);
        while (matcher.find()) {
            column = saturatedAdd(column,
                    clusterWidth(text, matcher.start(), matcher.end(), column, tabWidth, glyphs));
        }
        if (matcherEnd < end) {
            column = saturatedAdd(column, clusterWidth(text, matcherEnd, end, column, tabWidth, glyphs));
        }
        return column;
    }

    /**
     * Validates a common range and tab-width contract.
     *
     * @param text the text containing the range
     * @param start the inclusive range start
     * @param end the exclusive range end
     * @param tabWidth the requested tab width
     * @param glyphs the renderer-owned glyph repertoire
     * @throws NullPointerException if {@code text} or {@code glyphs} is {@code null}
     * @throws IndexOutOfBoundsException if the endpoints do not identify a range in {@code text}
     * @throws IllegalArgumentException if {@code tabWidth} is outside {@code [1, 16]}
     */
    private static void validate(@NotNull final CharSequence text, final int start, final int end,
                                 final int tabWidth, @NotNull final GlyphSet glyphs) {
        Objects.requireNonNull(text, "text");
        Objects.requireNonNull(glyphs, "glyphs");
        Objects.checkFromToIndex(start, end, text.length());
        if (tabWidth < 1 || tabWidth > 16) {
            throw new IllegalArgumentException("tabWidth must be in [1, 16]: " + tabWidth);
        }
    }

    /**
     * Reports whether a range consists only of single-column printable ASCII without tabs.
     *
     * @param text the text containing the validated range
     * @param start the inclusive range start
     * @param end the exclusive range end
     * @return {@code true} when every code unit lies in U+0020 through U+007E
     */
    @Contract(pure = true)
    private static boolean isPrintableAscii(@NotNull final CharSequence text, final int start, final int end) {
        for (int index = start; index < end; index++) {
            final char value = text.charAt(index);
            if (value < 0x20 || value > 0x7E) {
                return false;
            }
        }
        return true;
    }

    /**
     * Reports whether a cluster must be escaped because it contains an unsafe character.
     *
     * <p>A zero-width joiner and emoji tag characters are retained only when the cluster forms an emoji sequence.
     * Those format characters in ordinary text remain visible as escapes.
     *
     * @param text the text containing the non-empty cluster
     * @param start the inclusive cluster start
     * @param end the exclusive cluster end
     * @return {@code true} when the whole cluster must be named by escapes
     */
    @Contract(pure = true)
    private static boolean escapesBecauseUnsafe(@NotNull final CharSequence text, final int start, final int end) {
        final boolean emoji = isEmojiCluster(text, start, end);
        for (int index = start; index < end;) {
            final int codePoint = codePointAt(text, index, end);
            if (requiresEscape(codePoint) && !(emoji && isEmojiFormattingCharacter(codePoint))) {
                return true;
            }
            index += Character.charCount(codePoint);
        }
        return false;
    }

    /**
     * Reports whether a format character is structurally valid inside an emoji cluster.
     *
     * @param codePoint the candidate Unicode code point
     * @return {@code true} for a zero-width joiner or an emoji tag character
     */
    @Contract(pure = true)
    private static boolean isEmojiFormattingCharacter(final int codePoint) {
        return codePoint == ZERO_WIDTH_JOINER
                || (codePoint >= EMOJI_TAG_START && codePoint <= EMOJI_TAG_END);
    }

    /**
     * Reports whether one cluster receives the fixed two-column emoji width.
     *
     * @param text the text containing the non-empty cluster
     * @param start the inclusive cluster start
     * @param end the exclusive cluster end
     * @return {@code true} for default emoji presentation or an emoji followed by U+FE0F
     */
    @Contract(pure = true)
    private static boolean isEmojiCluster(@NotNull final CharSequence text, final int start, final int end) {
        final int first = codePointAt(text, start, end);
        if (Character.isEmojiPresentation(first)) {
            return true;
        }
        int previous = first;
        for (int index = start + Character.charCount(first); index < end;) {
            final int codePoint = codePointAt(text, index, end);
            if (codePoint == VARIATION_SELECTOR_16 && Character.isEmoji(previous)) {
                return true;
            }
            previous = codePoint;
            index += Character.charCount(codePoint);
        }
        return false;
    }

    /**
     * Reports whether the first code point needs a dotted-circle fallback.
     *
     * @param codePoint the cluster's first code point
     * @return {@code true} for non-spacing and enclosing marks
     */
    @Contract(pure = true)
    private static boolean isOrphanMark(final int codePoint) {
        final int type = Character.getType(codePoint);
        return type == Character.NON_SPACING_MARK || type == Character.ENCLOSING_MARK;
    }

    /**
     * Reports whether a cluster contains a C0 or DEL control.
     *
     * @param text the text containing the cluster
     * @param start the inclusive cluster start
     * @param end the exclusive cluster end
     * @return {@code true} when at least one code point needs control-glyph fallback
     */
    @Contract(pure = true)
    private static boolean containsControl(@NotNull final CharSequence text, final int start, final int end) {
        for (int index = start; index < end;) {
            final int codePoint = codePointAt(text, index, end);
            if (isControl(codePoint)) {
                return true;
            }
            index += Character.charCount(codePoint);
        }
        return false;
    }

    /**
     * Reports whether a code point is a C0 or DEL control handled by glyph-set fallback.
     *
     * @param codePoint the code point to classify
     * @return {@code true} for U+0000 through U+001F and U+007F
     */
    @Contract(pure = true)
    private static boolean isControl(final int codePoint) {
        return codePoint < 0x20 || codePoint == 0x7F;
    }

    /**
     * Excludes a terminal high surrogate when the regex matcher could pair it beyond the requested range.
     *
     * <p>The excluded code unit is appended as one manual cluster after matching. A low surrogate at {@code end} must
     * remain invisible to all range-local grapheme and width operations.
     *
     * @param text the text containing the validated range
     * @param end the exclusive requested range end
     * @return {@code end} or {@code end - 1} when the boundary splits a surrogate pair
     */
    @Contract(pure = true)
    private static int graphemeMatcherEnd(@NotNull final CharSequence text, final int end) {
        if (end > 0 && end < text.length()
                && Character.isHighSurrogate(text.charAt(end - 1))
                && Character.isLowSurrogate(text.charAt(end))) {
            return end - 1;
        }
        return end;
    }

    /**
     * Reads one code point without combining a surrogate beyond the measured range.
     *
     * <p>{@link Character#codePointAt(CharSequence, int)} can consume a low surrogate after {@code end}; explicit
     * boundary checks keep a range ending between a surrogate pair total and make the high surrogate visible.
     *
     * @param text the text containing the validated range
     * @param index the code-unit index to read
     * @param end the exclusive range end
     * @return the paired code point or the unpaired code unit value
     */
    @Contract(pure = true)
    private static int codePointAt(@NotNull final CharSequence text, final int index, final int end) {
        final char first = text.charAt(index);
        if (Character.isHighSurrogate(first) && index + 1 < end) {
            final char second = text.charAt(index + 1);
            if (Character.isLowSurrogate(second)) {
                return Character.toCodePoint(first, second);
            }
        }
        return first;
    }

    /**
     * Reports whether the range is one requested UTF-16 code unit.
     *
     * @param text the text containing the range
     * @param start the inclusive range start
     * @param end the exclusive range end
     * @param expected the expected code unit
     * @return {@code true} when the range consists only of {@code expected}
     */
    @Contract(pure = true)
    private static boolean isSingle(@NotNull final CharSequence text, final int start, final int end,
                                    final char expected) {
        return end == start + 1 && text.charAt(start) == expected;
    }

    /**
     * Reports whether a cluster becomes one message-separating space.
     *
     * @param text the text containing the cluster
     * @param start the inclusive cluster start
     * @param end the exclusive cluster end
     * @return {@code true} for tab, LF, CR, CRLF, vertical tab or form feed
     */
    @Contract(pure = true)
    private static boolean isMessageWhitespace(@NotNull final CharSequence text, final int start, final int end) {
        if (end == start + 2 && text.charAt(start) == '\r' && text.charAt(start + 1) == '\n') {
            return true;
        }
        if (end != start + 1) {
            return false;
        }
        final char value = text.charAt(start);
        return value == '\t' || value == '\n' || value == '\r' || value == '\u000B' || value == '\f';
    }

    /**
     * Measures a range when every code point is written as an escape.
     *
     * @param text the text containing the range
     * @param start the inclusive range start
     * @param end the exclusive range end
     * @return the saturated sum of escape widths
     */
    @Contract(pure = true)
    private static int escapedRangeWidth(@NotNull final CharSequence text, final int start, final int end) {
        int result = 0;
        for (int index = start; index < end;) {
            final int codePoint = codePointAt(text, index, end);
            result = saturatedAdd(result, escapeWidth(codePoint));
            index += Character.charCount(codePoint);
        }
        return result;
    }

    /**
     * Appends each control code point as its Unicode picture.
     *
     * @param out the destination builder
     * @param text the text containing the control cluster
     * @param start the inclusive cluster start
     * @param end the exclusive cluster end
     */
    private static void appendControlPictures(@NotNull final StringBuilder out,
                                              @NotNull final CharSequence text,
                                              final int start, final int end) {
        for (int index = start; index < end;) {
            final int codePoint = codePointAt(text, index, end);
            if (isControl(codePoint)) {
                out.appendCodePoint(codePoint == 0x7F ? 0x2421 : 0x2400 + codePoint);
            } else {
                out.appendCodePoint(codePoint);
            }
            index += Character.charCount(codePoint);
        }
    }

    /**
     * Appends every code point in a range as an explicit escape.
     *
     * @param out the destination builder
     * @param text the text containing the range
     * @param start the inclusive range start
     * @param end the exclusive range end
     */
    private static void appendEscapedRange(@NotNull final StringBuilder out, @NotNull final CharSequence text,
                                           final int start, final int end) {
        for (int index = start; index < end;) {
            final int codePoint = codePointAt(text, index, end);
            appendEscape(out, codePoint);
            index += Character.charCount(codePoint);
        }
    }

    /**
     * Adds two non-negative widths without wrapping.
     *
     * @param left the first width
     * @param right the second width
     * @return the exact sum or {@link Integer#MAX_VALUE}
     */
    @Contract(pure = true)
    private static int saturatedAdd(final int left, final int right) {
        final long sum = (long) left + right;
        return sum >= Integer.MAX_VALUE ? Integer.MAX_VALUE : (int) sum;
    }
}
