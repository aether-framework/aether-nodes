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

import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;
import java.text.BreakIterator;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.SplittableRandom;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Checks line-map conversions against independent seeded scanners and JDK reference APIs.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class LineMapPropertyTest {

    private static final char[] ALPHABET = {
            'a', ' ', '\t', '\n', '\r', '\u00E9', '\u20AC', '\u0301', '\u200D',
            '\uD83D', '\uDE00', '\uD800', '\uDC00', '\u2028', '\u0085', '\u0600',
            '\u1100', '\u1161', '\u0915', '\u094D', '\uD83C', '\uDDE9'
    };

    @Test
    @DisplayName("line starts match an independent character scanner")
    void lineStartsMatchNaiveScanner() {
        for (final String value : randomTexts()) {
            final LineMap lines = SourceText.of("property", value).lines();
            final int[] expected = naiveLineStarts(value);
            final int[] actual = new int[lines.lineCount()];
            for (int line = 0; line < actual.length; line++) {
                actual[line] = lines.lineStart(line);
            }

            assertThat(actual).as("line starts for %s", escaped(value)).containsExactly(expected);
        }
    }

    @Test
    @DisplayName("lineOf brackets every valid offset between its line boundaries")
    void lineOfBracketsOffset() {
        for (final String value : randomTexts()) {
            final LineMap lines = SourceText.of("property", value).lines();
            for (int offset = 0; offset <= value.length(); offset++) {
                final int line = lines.lineOf(offset);
                assertThat(lines.lineStart(line)).as("start at offset %s in %s", offset, escaped(value))
                        .isLessThanOrEqualTo(offset);
                if (line + 1 < lines.lineCount()) {
                    assertThat(offset).as("end at offset %s in %s", offset, escaped(value))
                            .isLessThan(lines.lineEnd(line));
                }
            }
        }
    }

    @Test
    @DisplayName("code-point columns match String code-point counting after clamping and snapping")
    void codePointColumnMatchesStreamCount() {
        for (final String value : randomTexts()) {
            final LineMap lines = SourceText.of("property", value).lines();
            for (int offset = 0; offset <= value.length(); offset++) {
                final int line = lines.lineOf(offset);
                final int start = lines.lineStart(line);
                final int end = snappedContentOffset(lines, value, line, offset);
                final int expected = (int) value.substring(start, end).codePoints().count();

                assertThat(lines.column(offset, ColumnUnit.CODE_POINT))
                        .as("code-point column at %s in %s", offset, escaped(value))
                        .isEqualTo(expected);
            }
        }
    }

    @Test
    @DisplayName("UTF-8 columns match the JDK encoder adjusted for lone surrogates")
    void utf8ColumnMatchesEncoder() {
        for (final String value : randomTexts()) {
            final LineMap lines = SourceText.of("property", value).lines();
            for (int offset = 0; offset <= value.length(); offset++) {
                final int line = lines.lineOf(offset);
                final int start = lines.lineStart(line);
                final int end = snappedContentOffset(lines, value, line, offset);
                final String prefix = value.substring(start, end);
                final int expected = prefix.getBytes(StandardCharsets.UTF_8).length
                        + 2 * loneSurrogateCount(prefix);

                assertThat(lines.column(offset, ColumnUnit.UTF8))
                        .as("UTF-8 column at %s in %s", offset, escaped(value))
                        .isEqualTo(expected);
            }
        }
    }

    @Test
    @DisplayName("grapheme columns match a Locale.ROOT BreakIterator oracle")
    void graphemeColumnMatchesBreakIterator() {
        for (final String value : randomTexts()) {
            final LineMap lines = SourceText.of("property", value).lines();
            for (int offset = 0; offset <= value.length(); offset++) {
                final int line = lines.lineOf(offset);
                final int start = lines.lineStart(line);
                final int contentEnd = lines.lineContentEnd(line);
                final int end = snappedContentOffset(lines, value, line, offset);
                final String content = value.substring(start, contentEnd);
                final BreakIterator iterator = BreakIterator.getCharacterInstance(Locale.ROOT);
                iterator.setText(content);
                int expected = 0;
                for (int boundary = iterator.first(); boundary != BreakIterator.DONE;
                     boundary = iterator.next()) {
                    if (boundary > 0 && boundary <= end - start) {
                        expected++;
                    }
                }

                assertThat(lines.column(offset, ColumnUnit.GRAPHEME))
                        .as("grapheme column at %s in %s", offset, escaped(value))
                        .isEqualTo(expected);
            }
        }
    }

    @Test
    @DisplayName("columns never decrease while offsets remain on one line")
    void columnsNeverDecreaseWithinALine() {
        for (final String value : randomTexts()) {
            final LineMap lines = SourceText.of("property", value).lines();
            for (final ColumnUnit unit : ColumnUnit.values()) {
                int previousLine = -1;
                int previousColumn = -1;
                for (int offset = 0; offset <= value.length(); offset++) {
                    final int line = lines.lineOf(offset);
                    final int column = lines.column(offset, unit);
                    if (line == previousLine) {
                        assertThat(column)
                                .as("monotone %s column at %s in %s", unit, offset, escaped(value))
                                .isGreaterThanOrEqualTo(previousColumn);
                    }
                    assertThat(lines.lineColumn(offset, unit)).isEqualTo(new LineColumn(line, column));
                    previousLine = line;
                    previousColumn = column;
                }
            }
        }
    }

    @Test
    @DisplayName("unit-boundary offsets round-trip through line-column values")
    void roundTripAtUnitBoundaries() {
        for (final String value : randomTexts()) {
            final LineMap lines = SourceText.of("property", value).lines();
            for (int offset = 0; offset <= value.length(); offset++) {
                final int line = lines.lineOf(offset);
                if (offset > lines.lineContentEnd(line)) {
                    continue;
                }
                final boolean insidePair = offset > lines.lineStart(line)
                        && offset < lines.lineContentEnd(line)
                        && Character.isHighSurrogate(value.charAt(offset - 1))
                        && Character.isLowSurrogate(value.charAt(offset));
                for (final ColumnUnit unit : ColumnUnit.values()) {
                    if (insidePair) {
                        continue;
                    }
                    if (unit == ColumnUnit.GRAPHEME
                            && !isGraphemeBoundary(
                            value.substring(lines.lineStart(line), lines.lineContentEnd(line)),
                            offset - lines.lineStart(line))) {
                        continue;
                    }
                    final LineColumn position = lines.lineColumn(offset, unit);
                    assertThat(lines.offsetOf(position, unit))
                            .as("round trip for %s at %s in %s", unit, offset, escaped(value))
                            .isEqualTo(offset);
                }
            }
        }
    }

    @Test
    @DisplayName("offsetOf stays in the selected line and beyond-last lines map to text end")
    void offsetOfStaysOnItsLine() {
        final SplittableRandom random = new SplittableRandom(0x0FF5E7L);
        for (final String value : randomTexts()) {
            final LineMap lines = SourceText.of("property", value).lines();
            for (int sample = 0; sample < 12; sample++) {
                final int line = random.nextInt(lines.lineCount() + 3);
                final int column = sample == 11 ? Integer.MAX_VALUE : random.nextInt(81);
                for (final ColumnUnit unit : ColumnUnit.values()) {
                    final int offset = lines.offsetOf(line, column, unit);
                    if (line >= lines.lineCount()) {
                        assertThat(offset).isEqualTo(value.length());
                    } else {
                        assertThat(offset).isBetween(lines.lineStart(line), lines.lineContentEnd(line));
                    }
                }
            }
        }
    }

    @Test
    @DisplayName("LF, CRLF and CR terminators do not change content columns")
    void terminatorStyleDoesNotChangeColumns() {
        final SplittableRandom random = new SplittableRandom(0x5EED5EEDL);
        final char[] contentAlphabet = {
                'a', ' ', '\t', '\u00E9', '\u20AC', '\u0301', '\u200D',
                '\uD83D', '\uDE00', '\uD800', '\uDC00', '\u0600'
        };
        for (int sample = 0; sample < 10_000; sample++) {
            final int count = random.nextInt(1, 7);
            final List<String> contents = new ArrayList<>(count);
            for (int line = 0; line < count; line++) {
                final int length = random.nextInt(13);
                final StringBuilder content = new StringBuilder(length);
                for (int offset = 0; offset < length; offset++) {
                    content.append(contentAlphabet[random.nextInt(contentAlphabet.length)]);
                }
                contents.add(content.toString());
            }
            final LineMap lf = SourceText.of("lf", String.join("\n", contents)).lines();
            final LineMap crlf = SourceText.of("crlf", String.join("\r\n", contents)).lines();
            final LineMap cr = SourceText.of("cr", String.join("\r", contents)).lines();
            assertThat(lf.lineCount()).isEqualTo(count);
            assertThat(crlf.lineCount()).isEqualTo(count);
            assertThat(cr.lineCount()).isEqualTo(count);
            for (int line = 0; line < count; line++) {
                for (int relative = 0; relative <= contents.get(line).length(); relative++) {
                    for (final ColumnUnit unit : ColumnUnit.values()) {
                        final int expected = lf.column(lf.lineStart(line) + relative, unit);
                        assertThat(crlf.column(crlf.lineStart(line) + relative, unit)).isEqualTo(expected);
                        assertThat(cr.column(cr.lineStart(line) + relative, unit)).isEqualTo(expected);
                    }
                }
            }
        }
    }

    @Test
    @DisplayName("the lazy ASCII index matches direct content scans")
    void asciiIndexMatchesScan() {
        for (final String value : randomTexts()) {
            final LineMap lines = SourceText.of("property", value).lines();
            boolean allAscii = true;
            for (int line = 0; line < lines.lineCount(); line++) {
                boolean ascii = true;
                for (int offset = lines.lineStart(line); offset < lines.lineContentEnd(line); offset++) {
                    if (value.charAt(offset) >= 0x80) {
                        ascii = false;
                    }
                }
                assertThat(lines.isAsciiLine(line))
                        .as("ASCII line %s in %s", line, escaped(value))
                        .isEqualTo(ascii);
                allAscii &= ascii;
            }
            assertThat(lines.isAscii()).as("ASCII text %s", escaped(value)).isEqualTo(allAscii);
        }
    }

    @NotNull
    private static List<String> randomTexts() {
        final SplittableRandom random = new SplittableRandom(0x5EED5EEDL);
        final List<String> values = new ArrayList<>(10_000);
        for (int sample = 0; sample < 10_000; sample++) {
            final int length = random.nextInt(65);
            final StringBuilder value = new StringBuilder(length);
            for (int offset = 0; offset < length; offset++) {
                value.append(ALPHABET[random.nextInt(ALPHABET.length)]);
            }
            values.add(value.toString());
        }
        return List.copyOf(values);
    }

    @NotNull
    private static int[] naiveLineStarts(@NotNull final String value) {
        final List<Integer> starts = new ArrayList<>();
        starts.add(0);
        int offset = 0;
        while (offset < value.length()) {
            final char current = value.charAt(offset);
            if (current == '\r') {
                offset += offset + 1 < value.length() && value.charAt(offset + 1) == '\n' ? 2 : 1;
                starts.add(offset);
            } else if (current == '\n') {
                offset++;
                starts.add(offset);
            } else {
                offset++;
            }
        }
        final int[] result = new int[starts.size()];
        for (int index = 0; index < starts.size(); index++) {
            result[index] = starts.get(index);
        }
        return result;
    }

    private static int snappedContentOffset(@NotNull final LineMap lines, @NotNull final String value,
                                            final int line, final int offset) {
        final int start = lines.lineStart(line);
        final int contentEnd = lines.lineContentEnd(line);
        final int end = Math.min(offset, contentEnd);
        return start < end
                && end < contentEnd
                && Character.isHighSurrogate(value.charAt(end - 1))
                && Character.isLowSurrogate(value.charAt(end))
                ? end - 1
                : end;
    }

    private static int loneSurrogateCount(@NotNull final String value) {
        int count = 0;
        int offset = 0;
        while (offset < value.length()) {
            final char current = value.charAt(offset);
            if (Character.isHighSurrogate(current)
                    && offset + 1 < value.length()
                    && Character.isLowSurrogate(value.charAt(offset + 1))) {
                offset += 2;
            } else {
                if (Character.isSurrogate(current)) {
                    count++;
                }
                offset++;
            }
        }
        return count;
    }

    private static boolean isGraphemeBoundary(@NotNull final String content, final int offset) {
        final BreakIterator iterator = BreakIterator.getCharacterInstance(Locale.ROOT);
        iterator.setText(content);
        return iterator.isBoundary(offset);
    }

    @NotNull
    private static String escaped(@NotNull final String value) {
        return value.replace("\r", "\\r").replace("\n", "\\n").replace("\t", "\\t");
    }
}
