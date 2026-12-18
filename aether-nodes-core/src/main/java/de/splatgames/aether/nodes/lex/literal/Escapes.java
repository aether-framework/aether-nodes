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

package de.splatgames.aether.nodes.lex.literal;

import org.jetbrains.annotations.CheckReturnValue;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Range;

import java.util.Objects;

/**
 * Decodes escape sequences in a delimited string or character literal range.
 *
 * <p>Malformed sequences are reported through an {@link EscapeProblemSink}, copied verbatim to the output and skipped
 * as a unit. Decoding then continues, so one bad escape neither loses source text nor hides later problems. Reports are
 * synchronous, ascending and non-overlapping. Their offsets are absolute UTF-16 indices into the complete input string.
 * An exception thrown by the sink propagates immediately and aborts decoding.
 *
 * <h2>Usage</h2>
 * <!-- @formatter:off -->
 * {@snippet lang=java id=escapes :
 * final String source = "greeting = \"Hello,\\tworld\\q\\u0021\";";
 * final List<String> problems = new ArrayList<>();
 * final String decoded = Escapes.decode(source, 12, 33, EscapeSyntax.javaLike(),
 *         (start, end, problem) -> problems.add(problem + " at " + start + ".." + end));
 * if (!problems.equals(List.of("UNKNOWN_ESCAPE at 25..27"))) {
 *     throw new IllegalStateException("unexpected escape reports: " + problems);
 * }
 * // decoded is "Hello,<TAB>world\q!"; the malformed escape is preserved.
 * return decoded;
 * }
 * <!-- @formatter:on -->
 *
 * <h2>Thread safety</h2>
 * The decoder is stateless and thread-safe. The supplied sink is called only on the calling thread; concurrent calls
 * using the same stateful sink require synchronization by the caller.
 *
 * <h2>Performance</h2>
 * Decoding scans the selected range once, uses bounded searches between escape characters and allocates at most one
 * output builder whose initial capacity is the input range length. The output never exceeds that length.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see EscapeSyntax
 * @see EscapeProblemSink
 */
public final class Escapes {

    /**
     * Prevents construction of the stateless decoder.
     */
    private Escapes() {
    }

    /**
     * Decodes escape sequences in one half-open input range.
     *
     * <p>No character outside {@code [start, end)} is inspected. If the range contains no configured escape character,
     * its substring is returned without calling {@code problems}. A malformed sequence remains code-unit-for-code-unit
     * identical in the output. Numeric forms introduce only Unicode scalar values or non-surrogate code units; decoding
     * never creates a lone surrogate that was not already present in the input.
     *
     * <p>Arguments are null-checked in {@code text}, {@code syntax}, {@code problems} order before range validation.
     *
     * @param text the complete text containing the literal content
     * @param start the inclusive absolute UTF-16 start offset
     * @param end the exclusive absolute UTF-16 end offset
     * @param syntax the immutable escape syntax to apply
     * @param problems the synchronous recipient of malformed escape ranges
     * @return the decoded text for exactly {@code [start, end)}
     * @throws NullPointerException if {@code text}, {@code syntax} or {@code problems} is {@code null}
     * @throws IndexOutOfBoundsException if {@code [start, end)} is not a range in {@code text}
     * @throws RuntimeException if {@code problems} throws an unchecked exception
     * @see EscapeSyntax
     */
    @NotNull
    @CheckReturnValue
    public static String decode(@NotNull final String text,
                                @Range(from = 0, to = Integer.MAX_VALUE) final int start,
                                @Range(from = 0, to = Integer.MAX_VALUE) final int end,
                                @NotNull final EscapeSyntax syntax,
                                @NotNull final EscapeProblemSink problems) {
        Objects.requireNonNull(text, "text");
        Objects.requireNonNull(syntax, "syntax");
        Objects.requireNonNull(problems, "problems");
        Objects.checkFromToIndex(start, end, text.length());

        final char escape = syntax.escapeCharacter();
        final int first = text.indexOf(escape, start, end);
        if (first < 0) {
            return text.substring(start, end);
        }

        final StringBuilder output = new StringBuilder(end - start);
        output.append(text, start, first);
        int index = first;
        while (index < end) {
            if (text.charAt(index) != escape) {
                final int found = text.indexOf(escape, index, end);
                final int next = found < 0 ? end : found;
                output.append(text, index, next);
                index = next;
                continue;
            }

            if (index + 1 == end) {
                index = preserveProblem(text, index, end, EscapeProblem.DANGLING_ESCAPE, problems, output);
                continue;
            }

            final char next = text.charAt(index + 1);
            if (syntax.hasLineContinuation() && next == '\n') {
                index += 2;
                continue;
            }
            if (syntax.hasLineContinuation() && next == '\r') {
                index += index + 2 < end && text.charAt(index + 2) == '\n' ? 3 : 2;
                continue;
            }

            if (next == 'u' && (syntax.hasUnicode4() || syntax.hasUnicodeBraced())) {
                if (syntax.hasUnicodeBraced() && index + 2 < end && text.charAt(index + 2) == '{') {
                    int position = index + 3;
                    while (position < end && AsciiDigits.hexDigit(text.charAt(position)) >= 0) {
                        position++;
                    }
                    final int digitCount = position - (index + 3);
                    if (position == end) {
                        index = preserveProblem(text, index, end, EscapeProblem.INCOMPLETE_ESCAPE, problems, output);
                        continue;
                    }
                    if (text.charAt(position) != '}') {
                        index = preserveProblem(text, index, position, EscapeProblem.INVALID_HEX, problems, output);
                        continue;
                    }
                    if (digitCount == 0) {
                        index = preserveProblem(text, index, position + 1, EscapeProblem.INCOMPLETE_ESCAPE,
                                problems, output);
                        continue;
                    }
                    if (digitCount > 6) {
                        index = preserveProblem(text, index, position + 1, EscapeProblem.INVALID_HEX, problems, output);
                        continue;
                    }

                    int value = 0;
                    for (int digitIndex = index + 3; digitIndex < position; digitIndex++) {
                        value = value * 16 + AsciiDigits.hexDigit(text.charAt(digitIndex));
                    }
                    if (value > Character.MAX_CODE_POINT) {
                        index = preserveProblem(text, index, position + 1, EscapeProblem.CODE_POINT_OUT_OF_RANGE,
                                problems, output);
                        continue;
                    }
                    if (value >= Character.MIN_SURROGATE && value <= Character.MAX_SURROGATE) {
                        index = preserveProblem(text, index, position + 1, EscapeProblem.LONE_SURROGATE,
                                problems, output);
                        continue;
                    }
                    output.appendCodePoint(value);
                    index = position + 1;
                    continue;
                }

                if (!syntax.hasUnicode4()) {
                    index = preserveProblem(text, index, index + 2, EscapeProblem.INCOMPLETE_ESCAPE,
                            problems, output);
                    continue;
                }

                int value = 0;
                boolean malformed = false;
                for (int relative = 2; relative < 6; relative++) {
                    if (relative >= end - index) {
                        index = preserveProblem(text, index, end, EscapeProblem.INCOMPLETE_ESCAPE, problems, output);
                        malformed = true;
                        break;
                    }
                    final int position = index + relative;
                    final int digit = AsciiDigits.hexDigit(text.charAt(position));
                    if (digit < 0) {
                        index = preserveProblem(text, index, position, EscapeProblem.INVALID_HEX, problems, output);
                        malformed = true;
                        break;
                    }
                    value = value * 16 + digit;
                }
                if (malformed) {
                    continue;
                }

                final char decoded = (char) value;
                if (Character.isHighSurrogate(decoded)) {
                    final int low = lowSurrogateAt(text, index + 6, end, escape);
                    if (low >= 0) {
                        output.append(decoded).append((char) low);
                        index += 12;
                        continue;
                    }
                }
                if (Character.isSurrogate(decoded)) {
                    index = preserveProblem(text, index, index + 6, EscapeProblem.LONE_SURROGATE,
                            problems, output);
                    continue;
                }
                output.append(decoded);
                index += 6;
                continue;
            }

            if (next == 'x' && syntax.hasHex2()) {
                int value = 0;
                boolean malformed = false;
                for (int relative = 2; relative < 4; relative++) {
                    if (relative >= end - index) {
                        index = preserveProblem(text, index, end, EscapeProblem.INCOMPLETE_ESCAPE, problems, output);
                        malformed = true;
                        break;
                    }
                    final int position = index + relative;
                    final int digit = AsciiDigits.hexDigit(text.charAt(position));
                    if (digit < 0) {
                        index = preserveProblem(text, index, position, EscapeProblem.INVALID_HEX, problems, output);
                        malformed = true;
                        break;
                    }
                    value = value * 16 + digit;
                }
                if (malformed) {
                    continue;
                }
                output.append((char) value);
                index += 4;
                continue;
            }

            if (next >= '0' && next <= '7' && syntax.hasOctal()) {
                final int maximumDigits = next <= '3' ? 3 : 2;
                int value = next - '0';
                int consumed = 1;
                while (consumed < maximumDigits && index + 1 + consumed < end) {
                    final char character = text.charAt(index + 1 + consumed);
                    if (character < '0' || character > '7') {
                        break;
                    }
                    value = value * 8 + character - '0';
                    consumed++;
                }
                output.append((char) value);
                index += consumed + 1;
                continue;
            }

            final int replacement = syntax.replacementOf(next);
            if (replacement >= 0) {
                output.append((char) replacement);
                index += 2;
                continue;
            }

            final int stop = Character.isHighSurrogate(next)
                    && index + 2 < end
                    && Character.isLowSurrogate(text.charAt(index + 2))
                    ? index + 3
                    : index + 2;
            index = preserveProblem(text, index, stop, EscapeProblem.UNKNOWN_ESCAPE, problems, output);
        }
        return output.toString();
    }

    /**
     * Reports a malformed escape, copies its source spelling and returns its exclusive end.
     *
     * @param text the complete input string
     * @param start the absolute start of the malformed sequence
     * @param end the absolute exclusive end of the malformed sequence
     * @param problem the problem classification
     * @param problems the synchronous report recipient
     * @param output the decoded-output builder
     * @return {@code end}, suitable as the next scan position
     */
    private static int preserveProblem(@NotNull final String text, final int start, final int end,
                                       @NotNull final EscapeProblem problem,
                                       @NotNull final EscapeProblemSink problems,
                                       @NotNull final StringBuilder output) {
        problems.report(start, end, problem);
        output.append(text, start, end);
        return end;
    }

    /**
     * Recognizes a complete four-digit low-surrogate escape at one position.
     *
     * @param text the complete input string
     * @param start the proposed absolute start of the second escape
     * @param end the exclusive end of the decode range
     * @param escape the configured sequence-introducing character
     * @return the low-surrogate code unit as an integer, or {@code -1} when the spelling does not match
     */
    private static int lowSurrogateAt(@NotNull final String text, final int start, final int end, final char escape) {
        if (end - start < 6 || text.charAt(start) != escape || text.charAt(start + 1) != 'u') {
            return -1;
        }
        int value = 0;
        for (int index = start + 2; index < start + 6; index++) {
            final int digit = AsciiDigits.hexDigit(text.charAt(index));
            if (digit < 0) {
                return -1;
            }
            value = value * 16 + digit;
        }
        return Character.isLowSurrogate((char) value) ? value : -1;
    }
}
