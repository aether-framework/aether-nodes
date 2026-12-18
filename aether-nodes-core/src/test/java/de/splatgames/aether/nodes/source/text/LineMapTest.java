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

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.SplittableRandom;
import java.util.concurrent.CountDownLatch;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIndexOutOfBoundsException;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies line discovery, boundaries, ASCII indexing, value semantics and concurrent lookup hints.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class LineMapTest {

    @Test
    @DisplayName("an empty text has one empty ASCII line")
    void mapsEmptyText() {
        final LineMap lines = SourceText.of("empty", "").lines();

        assertAll(
                () -> assertThat(lines.lineCount()).isEqualTo(1),
                () -> assertThat(lines.lineStart(0)).isZero(),
                () -> assertThat(lines.lineEnd(0)).isZero(),
                () -> assertThat(lines.lineContentEnd(0)).isZero(),
                () -> assertThat(lines.terminatorLength(0)).isZero(),
                () -> assertThat(lines.lineOf(0)).isZero(),
                () -> assertThat(lines.lineColumn(0, ColumnUnit.UTF16)).isEqualTo(new LineColumn(0, 0)),
                () -> assertThat(lines.isAscii()).isTrue(),
                () -> assertThat(lines.isAsciiLine(0)).isTrue(),
                () -> assertThatIndexOutOfBoundsException()
                        .isThrownBy(() -> lines.lineOf(1))
                        .withMessage("offset 1 outside [0, 0]"));
    }

    @Test
    @DisplayName("a trailing LF creates an empty final line")
    void mapsTrailingLf() {
        final LineMap lines = SourceText.of("lf", "a\n").lines();

        assertAll(
                () -> assertThat(lines.lineCount()).isEqualTo(2),
                () -> assertThat(lines.lineStart(0)).isZero(),
                () -> assertThat(lines.lineEnd(0)).isEqualTo(2),
                () -> assertThat(lines.lineContentEnd(0)).isEqualTo(1),
                () -> assertThat(lines.terminatorLength(0)).isEqualTo(1),
                () -> assertThat(lines.lineStart(1)).isEqualTo(2),
                () -> assertThat(lines.lineEnd(1)).isEqualTo(2),
                () -> assertThat(lines.lineContentEnd(1)).isEqualTo(2),
                () -> assertThat(lines.terminatorLength(1)).isZero(),
                () -> assertThat(lines.lineOf(2)).isEqualTo(1));
    }

    @Test
    @DisplayName("lone CR terminates a line and can create an empty final line")
    void mapsLoneCr() {
        final LineMap internal = SourceText.of("cr", "a\rb").lines();
        final LineMap trailing = SourceText.of("cr", "a\r").lines();

        assertAll(
                () -> assertThat(internal.lineCount()).isEqualTo(2),
                () -> assertThat(internal.lineOf(2)).isEqualTo(1),
                () -> assertThat(internal.lineContentEnd(0)).isEqualTo(1),
                () -> assertThat(internal.terminatorLength(0)).isEqualTo(1),
                () -> assertThat(trailing.lineCount()).isEqualTo(2),
                () -> assertThat(trailing.lineStart(1)).isEqualTo(2));
    }

    @Test
    @DisplayName("CRLF is one terminator and its interior offset stays on the preceding line")
    void mapsCrLfAsOneTerminator() {
        final LineMap lines = SourceText.of("crlf", "a\r\nb").lines();

        assertAll(
                () -> assertThat(lines.lineCount()).isEqualTo(2),
                () -> assertThat(lines.lineStart(1)).isEqualTo(3),
                () -> assertThat(lines.lineOf(2)).isZero(),
                () -> assertThat(lines.lineEnd(0)).isEqualTo(3),
                () -> assertThat(lines.lineContentEnd(0)).isEqualTo(1),
                () -> assertThat(lines.terminatorLength(0)).isEqualTo(2));
    }

    @Test
    @DisplayName("adjacent mixed terminators each create exactly one next line")
    void mapsAdjacentMixedTerminators() {
        final LineMap lfCr = SourceText.of("mixed", "a\n\rb").lines();
        final LineMap laterCrLf = SourceText.of("mixed", "a\nb\r\nc").lines();

        assertAll(
                () -> assertThat(lfCr.lineCount()).isEqualTo(3),
                () -> assertThat(lfCr.lineStart(0)).isZero(),
                () -> assertThat(lfCr.lineStart(1)).isEqualTo(2),
                () -> assertThat(lfCr.lineStart(2)).isEqualTo(3),
                () -> assertThat(laterCrLf.lineCount()).isEqualTo(3),
                () -> assertThat(laterCrLf.lineStart(0)).isZero(),
                () -> assertThat(laterCrLf.lineStart(1)).isEqualTo(2),
                () -> assertThat(laterCrLf.lineStart(2)).isEqualTo(5));
    }

    @Test
    @DisplayName("consecutive CR, CRLF and LF boundaries have literal starts and lengths")
    void mapsConsecutiveTerminators() {
        final LineMap lines = SourceText.of("terminators", "\r\r\n\n").lines();

        assertAll(
                () -> assertThat(lines.lineCount()).isEqualTo(4),
                () -> assertThat(new int[]{
                        lines.lineStart(0), lines.lineStart(1), lines.lineStart(2), lines.lineStart(3)
                }).containsExactly(0, 1, 3, 4),
                () -> assertThat(new int[]{
                        lines.lineEnd(0), lines.lineEnd(1), lines.lineEnd(2), lines.lineEnd(3)
                }).containsExactly(1, 3, 4, 4),
                () -> assertThat(new int[]{
                        lines.lineContentEnd(0), lines.lineContentEnd(1),
                        lines.lineContentEnd(2), lines.lineContentEnd(3)
                }).containsExactly(0, 1, 3, 4),
                () -> assertThat(new int[]{
                        lines.terminatorLength(0), lines.terminatorLength(1),
                        lines.terminatorLength(2), lines.terminatorLength(3)
                }).containsExactly(1, 2, 1, 0));
    }

    @Test
    @DisplayName("Unicode separators outside LF and CR remain content")
    void keepsOtherUnicodeSeparatorsInOneLine() {
        final String value = "a\u2028b\u2029c\u0085d";
        final LineMap lines = SourceText.of("unicode", value).lines();

        assertAll(
                () -> assertThat(lines.lineCount()).isEqualTo(1),
                () -> assertThat(lines.lineContentEnd(0)).isEqualTo(7),
                () -> assertThat(lines.lineOf(7)).isZero(),
                () -> assertThat(lines.column(7, ColumnUnit.UTF8)).isEqualTo(12));
    }

    @Test
    @DisplayName("line and offset accessors reject values outside their intervals")
    void rejectsOutOfBoundsPositions() {
        final LineMap lines = SourceText.of("n", "a\n").lines();

        assertAll(
                () -> assertThatIndexOutOfBoundsException()
                        .isThrownBy(() -> lines.lineOf(-1))
                        .withMessage("offset -1 outside [0, 2]"),
                () -> assertThatIndexOutOfBoundsException()
                        .isThrownBy(() -> lines.lineOf(3))
                        .withMessage("offset 3 outside [0, 2]"),
                () -> assertThatIndexOutOfBoundsException()
                        .isThrownBy(() -> lines.lineStart(-1))
                        .withMessage("line -1 outside [0, 2)"),
                () -> assertThatIndexOutOfBoundsException()
                        .isThrownBy(() -> lines.lineEnd(2))
                        .withMessage("line 2 outside [0, 2)"),
                () -> assertThatIndexOutOfBoundsException()
                        .isThrownBy(() -> lines.lineContentEnd(2))
                        .withMessage("line 2 outside [0, 2)"),
                () -> assertThatIndexOutOfBoundsException()
                        .isThrownBy(() -> lines.terminatorLength(2))
                        .withMessage("line 2 outside [0, 2)"),
                () -> assertThatIndexOutOfBoundsException()
                        .isThrownBy(() -> lines.isAsciiLine(2))
                        .withMessage("line 2 outside [0, 2)"));
    }

    @Test
    @DisplayName("package constructor rejects null text")
    void rejectsNullText() {
        assertThatNullPointerException()
                .isThrownBy(() -> new LineMap(null))
                .withMessage("text");
    }

    @Test
    @DisplayName("lineOf stays exact after forward, reverse and shuffled cache access")
    void lineCacheNeverChangesAnswers() {
        final LineMap lines = SourceText.of("cache", "a\nbb\r\nc\rd").lines();
        final int[] expected = {0, 0, 1, 1, 1, 1, 2, 2, 3, 3};
        final int[] shuffled = {8, 0, 9, 2, 7, 1, 6, 4, 3, 5};

        for (int offset = 0; offset < expected.length; offset++) {
            assertThat(lines.lineOf(offset)).isEqualTo(expected[offset]);
        }
        for (int offset = expected.length - 1; offset >= 0; offset--) {
            assertThat(lines.lineOf(offset)).isEqualTo(expected[offset]);
        }
        for (final int offset : shuffled) {
            assertThat(lines.lineOf(offset)).isEqualTo(expected[offset]);
        }
    }

    @Test
    @DisplayName("ASCII queries exclude terminators and distinguish individual lines")
    void indexesAsciiLines() {
        final LineMap mixed = SourceText.of("mixed", "a\r\n\u00E9").lines();
        final LineMap allAscii = SourceText.of("ascii", "abc\r\n").lines();

        assertAll(
                () -> assertThat(mixed.isAsciiLine(0)).isTrue(),
                () -> assertThat(mixed.isAsciiLine(1)).isFalse(),
                () -> assertThat(mixed.isAscii()).isFalse(),
                () -> assertThat(allAscii.isAscii()).isTrue(),
                () -> assertThat(allAscii.isAsciiLine(0)).isTrue(),
                () -> assertThat(allAscii.isAsciiLine(1)).isTrue());
    }

    @Test
    @DisplayName("line contents are extracted independently of mixed terminators")
    void extractsDocumentedLineContents() {
        final SourceText text = SourceText.of("list.txt", "alpha\r\nbeta\rgamma\n");
        final LineMap lines = text.lines();
        final List<String> contents = new ArrayList<>();
        for (int line = 0; line < lines.lineCount(); line++) {
            contents.add(text.slice(lines.lineStart(line), lines.lineContentEnd(line)));
        }

        assertAll(
                () -> assertThat(contents).containsExactly("alpha", "beta", "gamma", ""),
                () -> assertThat(new int[]{
                        lines.lineStart(0), lines.lineStart(1), lines.lineStart(2), lines.lineStart(3)
                }).containsExactly(0, 7, 12, 18));
    }

    @Test
    @DisplayName("maps of equal text have structural equality independent of caches")
    void hasTextValueSemantics() {
        final LineMap first = SourceText.of("first", "a\n\u00E9").lines();
        final LineMap equal = SourceText.of("second", "a\n\u00E9").lines();
        final LineMap different = SourceText.of("first", "a\ne").lines();
        first.lineOf(2);
        first.isAscii();

        assertAll(
                () -> assertThat(first).isEqualTo(equal),
                () -> assertThat(first.hashCode()).isEqualTo(equal.hashCode()),
                () -> assertThat(first).isNotEqualTo(different),
                () -> assertThat(first).isNotEqualTo(null),
                () -> assertThat(first).isNotEqualTo("a\n\u00E9"));
    }

    @Test
    @DisplayName("toString is bounded and uses locale-independent decimal digits")
    void summarizesWithoutText() {
        final Locale original = Locale.getDefault();
        try {
            Locale.setDefault(Locale.forLanguageTag("ar-EG-u-nu-arab"));
            final LineMap lines = SourceText.of("input.calc", "1 +\n  * 2").lines();
            assertThat(lines.toString()).isEqualTo("LineMap[lines=2, length=9]");
        } finally {
            Locale.setDefault(original);
        }
    }

    @Test
    @Timeout(60)
    @DisplayName("concurrent line and ASCII lookups agree with precomputed answers")
    void concurrentLookupsAgree() throws InterruptedException {
        final String value = "x\n".repeat(9_999) + "\u00E9\n";
        final LineMap lines = SourceText.of("concurrent", value).lines();
        final int[][] offsets = new int[8][100_000];
        final int[][] expectedLines = new int[8][100_000];
        for (int worker = 0; worker < offsets.length; worker++) {
            final SplittableRandom random = new SplittableRandom(0xC0FFEE00L + worker);
            for (int sample = 0; sample < offsets[worker].length; sample++) {
                offsets[worker][sample] = random.nextInt(value.length() + 1);
                expectedLines[worker][sample] = offsets[worker][sample] / 2;
            }
        }

        final CountDownLatch start = new CountDownLatch(1);
        final Throwable[] failures = new Throwable[8];
        final Thread[] threads = new Thread[8];
        for (int worker = 0; worker < threads.length; worker++) {
            final int slot = worker;
            threads[worker] = Thread.ofPlatform().name("line-map-" + worker).start(() -> {
                try {
                    start.await();
                    for (int sample = 0; sample < offsets[slot].length; sample++) {
                        final int actualLine = lines.lineOf(offsets[slot][sample]);
                        if (actualLine != expectedLines[slot][sample]) {
                            throw new AssertionError("line mismatch at offset " + offsets[slot][sample]);
                        }
                        final boolean expectedAscii = actualLine != 9_999;
                        if (lines.isAsciiLine(actualLine) != expectedAscii) {
                            throw new AssertionError("ASCII mismatch on line " + actualLine);
                        }
                    }
                } catch (final InterruptedException exception) {
                    failures[slot] = exception;
                    Thread.currentThread().interrupt();
                } catch (final Throwable exception) {
                    failures[slot] = exception;
                }
            });
        }

        start.countDown();
        for (final Thread thread : threads) {
            thread.join();
        }

        assertThat(failures).containsOnlyNulls();
    }
}
