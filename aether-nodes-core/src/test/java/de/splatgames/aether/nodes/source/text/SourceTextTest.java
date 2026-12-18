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

import java.util.Locale;
import java.util.concurrent.CountDownLatch;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatIndexOutOfBoundsException;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies immutable source-text access, validation, equality and lazy line-map publication.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class SourceTextTest {

    @Test
    @DisplayName("factories retain the exact name and String instance")
    void retainsExactInput() {
        final String value = "\uFEFFa\u0000\uD800\r\n";
        final SourceText text = SourceText.of("", value);

        assertAll(
                () -> assertThat(text.name()).isEmpty(),
                () -> assertThat(text.asString()).isSameAs(value),
                () -> assertThat(text.length()).isEqualTo(6),
                () -> assertThat(text.bomLength()).isZero(),
                () -> assertThat(text.charAt(3)).isEqualTo('\uD800'));
    }

    @Test
    @DisplayName("only byte-order-mark lengths 0, 2, 3 and 4 are accepted")
    void validatesBomLength() {
        assertAll(
                () -> assertThat(SourceText.of("n", "x", 0).bomLength()).isZero(),
                () -> assertThat(SourceText.of("n", "x", 2).bomLength()).isEqualTo(2),
                () -> assertThat(SourceText.of("n", "x", 3).bomLength()).isEqualTo(3),
                () -> assertThat(SourceText.of("n", "x", 4).bomLength()).isEqualTo(4),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> SourceText.of("n", "x", -1))
                        .withMessage("bomLength must be 0, 2, 3 or 4: -1"),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> SourceText.of("n", "x", 1))
                        .withMessage("bomLength must be 0, 2, 3 or 4: 1"),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> SourceText.of("n", "x", 5))
                        .withMessage("bomLength must be 0, 2, 3 or 4: 5"));
    }

    @Test
    @DisplayName("null name and text checks precede byte-order-mark validation")
    void rejectsNullInputsFirst() {
        assertAll(
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> SourceText.of(null, "x"))
                        .withMessage("name"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> SourceText.of("n", null))
                        .withMessage("text"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> SourceText.of(null, null, 1))
                        .withMessage("name"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> SourceText.of("n", null, 1))
                        .withMessage("text"));
    }

    @Test
    @DisplayName("charAt returns raw UTF-16 units and rejects the end position")
    void accessesRawCodeUnits() {
        final SourceText text = SourceText.of("pair", "a\uD801\uDC00b");

        assertAll(
                () -> assertThat(text.charAt(1)).isEqualTo('\uD801'),
                () -> assertThat(text.charAt(2)).isEqualTo('\uDC00'),
                () -> assertThatIndexOutOfBoundsException()
                        .isThrownBy(() -> text.charAt(4))
                        .withMessage("Index 4 out of bounds for length 4"),
                () -> assertThatIndexOutOfBoundsException()
                        .isThrownBy(() -> text.charAt(-1))
                        .withMessage("Index -1 out of bounds for length 4"));
    }

    @Test
    @DisplayName("slice follows half-open String bounds exactly")
    void slicesHalfOpenRanges() {
        final SourceText text = SourceText.of("input.calc", "1 +\n  * 2");

        assertAll(
                () -> assertThat(text.slice(0, 9)).isEqualTo("1 +\n  * 2"),
                () -> assertThat(text.slice(1, 1)).isEmpty(),
                () -> assertThat(text.slice(TextRange.of(4, 7))).isEqualTo("  *"),
                () -> assertThatIndexOutOfBoundsException()
                        .isThrownBy(() -> text.slice(2, 1))
                        .withMessage("Range [2, 1) out of bounds for length 9"),
                () -> assertThatIndexOutOfBoundsException()
                        .isThrownBy(() -> text.slice(0, 10))
                        .withMessage("Range [0, 10) out of bounds for length 9"),
                () -> assertThatIndexOutOfBoundsException()
                        .isThrownBy(() -> text.slice(TextRange.of(0, 10)))
                        .withMessage("Range [0, 10) out of bounds for length 9"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> text.slice((TextRange) null))
                        .withMessage("range"));
    }

    @Test
    @DisplayName("region comparison accepts the end offset and never overflows an expected length")
    void comparesRegionsWithoutSlicing() {
        final SourceText text = SourceText.of("input.calc", "1 +\n  * 2");
        final String longer = "x".repeat(100);

        assertAll(
                () -> assertThat(text.regionEquals(6, "* 2")).isTrue(),
                () -> assertThat(text.regionEquals(9, "")).isTrue(),
                () -> assertThat(text.regionEquals(8, "2x")).isFalse(),
                () -> assertThat(text.regionEquals(0, longer)).isFalse(),
                () -> assertThatIndexOutOfBoundsException()
                        .isThrownBy(() -> text.regionEquals(-1, ""))
                        .withMessage("offset -1 outside [0, 9]"),
                () -> assertThatIndexOutOfBoundsException()
                        .isThrownBy(() -> text.regionEquals(10, ""))
                        .withMessage("offset 10 outside [0, 9]"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> text.regionEquals(-1, null))
                        .withMessage("expected"));
    }

    @Test
    @DisplayName("lines returns one cached line-map instance")
    void cachesLineMap() {
        final SourceText text = SourceText.of("n", "a\nb");
        final LineMap first = text.lines();

        assertThat(text.lines()).isSameAs(first);
    }

    @Test
    @Timeout(60)
    @DisplayName("concurrent first line-map calls publish one instance")
    void lazyLinesAreBuiltOncePerTextUnderContention() throws InterruptedException {
        final String value = "line\n".repeat((1 << 20) / 5);
        final SourceText text = SourceText.of("large", value);
        final CountDownLatch start = new CountDownLatch(1);
        final LineMap[] results = new LineMap[16];
        final Throwable[] failures = new Throwable[16];
        final Thread[] threads = new Thread[16];
        for (int index = 0; index < threads.length; index++) {
            final int slot = index;
            threads[index] = Thread.ofPlatform().name("source-lines-" + index).start(() -> {
                try {
                    start.await();
                    results[slot] = text.lines();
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
        assertThat(results).doesNotContainNull();
        for (final LineMap result : results) {
            assertThat(result).isSameAs(results[0]);
        }
    }

    @Test
    @DisplayName("equality uses name, text and byte-order-mark length but not lazy state")
    void hasStructuralEqualityIndependentOfLines() {
        final SourceText first = SourceText.of("n", "a\nb", 3);
        final SourceText equal = SourceText.of("n", "a\nb", 3);
        final SourceText differentBom = SourceText.of("n", "a\nb", 2);
        final SourceText differentName = SourceText.of("m", "a\nb", 3);
        final SourceText differentText = SourceText.of("n", "a\nc", 3);
        first.lines();

        assertAll(
                () -> assertThat(first).isEqualTo(equal),
                () -> assertThat(first.hashCode()).isEqualTo(equal.hashCode()),
                () -> assertThat(first).isNotEqualTo(differentBom),
                () -> assertThat(first).isNotEqualTo(differentName),
                () -> assertThat(first).isNotEqualTo(differentText),
                () -> assertThat(first).isNotEqualTo(null),
                () -> assertThat(first).isNotEqualTo("a\nb"));
    }

    @Test
    @DisplayName("the documented position example renders as input.calc line 2 column 3")
    void rendersDocumentedPosition() {
        final SourceText text = SourceText.of("input.calc", "1 +\n  * 2");
        final int offset = text.asString().indexOf('*');
        final LineColumn position = text.lines().lineColumn(offset, ColumnUnit.CODE_POINT);
        final String location = text.name() + ":" + (position.line() + 1) + ":" + (position.column() + 1);

        assertAll(
                () -> assertThat(offset).isEqualTo(6),
                () -> assertThat(position).isEqualTo(new LineColumn(1, 2)),
                () -> assertThat(location).isEqualTo("input.calc:2:3"));
    }

    @Test
    @DisplayName("toString is bounded and excludes source contents")
    void summarizesWithoutText() {
        final SourceText text = SourceText.of("input.calc", "1 +\n  * 2");

        assertThat(text.toString()).isEqualTo("SourceText[input.calc, length=9]");
    }

    @Test
    @DisplayName("toString uses locale-independent decimal digits")
    void toStringIgnoresDefaultLocale() {
        final Locale original = Locale.getDefault();
        try {
            Locale.setDefault(Locale.forLanguageTag("ar-EG-u-nu-arab"));
            final SourceText text = SourceText.of("input.calc", "1 +\n  * 2");
            assertThat(text.toString()).isEqualTo("SourceText[input.calc, length=9]");
        } finally {
            Locale.setDefault(original);
        }
    }
}
