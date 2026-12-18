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

package de.splatgames.aether.nodes.kit.lines.internal;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatIndexOutOfBoundsException;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies stable escaping and surrogate-safe excerpt truncation.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class LineTextTest {

    @Test
    @DisplayName("escaping covers controls invisible characters quotes backslashes and surrogate shapes")
    void escapesTheLiteralTable() {
        final String source = new String(new char[]{
                '\\', '"', '\n', '\r', '\t', 0x0000, 0x001F, 0x007F, 0x009F,
                0x00AD, 0x061C, 0x200B, 0x200F, 0x2028, 0x202E,
                0x2060, 0x2064, 0x2066, 0x2069, 0xFEFF,
                0xD83D, 0xDE00, 0xD800, 'x', 0xDC00
        });
        final StringBuilder result = new StringBuilder();

        LineText.appendEscaped(result, source, 0, source.length());

        assertThat(result.toString()).isEqualTo(
                "\\\\\\\"\\n\\r\\t"
                        + "\\u{0000}\\u{001F}\\u{007F}\\u{009F}"
                        + "\\u{00AD}\\u{061C}\\u{200B}\\u{200F}"
                        + "\\u{2028}\\u{202E}\\u{2060}\\u{2064}"
                        + "\\u{2066}\\u{2069}\\u{FEFF}😀"
                        + "\\u{D800}x\\u{DC00}");
    }

    @Test
    @DisplayName("quoted excerpts keep a surrogate pair whole at the truncation boundary")
    void truncatesWithoutSplittingSurrogatePairs() {
        final String text = "a".repeat(59) + "😀" + "z";

        final String quoted = LineText.quoted(text, 60);

        assertThat(quoted).isEqualTo('"' + "a".repeat(59) + "...\"");
    }

    @Test
    @DisplayName("quoted excerpts include an entire pair when the limit ends after it")
    void includesCompletePairWithinLimit() {
        final String text = "a".repeat(58) + "😀" + "z";

        final String quoted = LineText.quoted(text, 60);

        assertThat(quoted).isEqualTo('"' + "a".repeat(58) + "😀...\"");
    }

    @Test
    @DisplayName("empty and untruncated values retain quotes")
    void quotesCompleteValues() {
        assertAll(
                () -> assertThat(LineText.quoted("", 0)).isEqualTo("\"\""),
                () -> assertThat(LineText.quoted("a\\b", 3)).isEqualTo("\"a\\\\b\""));
    }

    @Test
    @DisplayName("unquoted excerpts escape bounded ranges and mark truncation")
    void extractsEscapedRanges() {
        assertAll(
                () -> assertThat(LineText.excerpt("x\\\n😀z", 1, 5, 4)).isEqualTo("\\\\\\n😀"),
                () -> assertThat(LineText.excerpt("abcdef", 1, 5, 2)).isEqualTo("bc..."),
                () -> assertThat(LineText.excerpt("a😀z", 0, 4, 2)).isEqualTo("a..."),
                () -> assertThat(LineText.excerpt("a😀z", 0, 4, 3)).isEqualTo("a😀..."),
                () -> assertThat(LineText.excerpt("abc", 1, 1, 0)).isEmpty());
    }

    @Test
    @DisplayName("raw excerpts retain source spelling and truncate on a surrogate boundary")
    void extractsRawRanges() {
        assertAll(
                () -> assertThat(LineText.rawExcerpt("x\\\n😀z", 1, 5, 4)).isEqualTo("\\\n😀"),
                () -> assertThat(LineText.rawExcerpt("abcdef", 1, 5, 2)).isEqualTo("bc..."),
                () -> assertThat(LineText.rawExcerpt("a😀z", 0, 4, 2)).isEqualTo("a..."),
                () -> assertThat(LineText.rawExcerpt("a😀z", 0, 4, 3)).isEqualTo("a😀..."),
                () -> assertThat(LineText.rawExcerpt("abc", 1, 1, 0)).isEmpty());
    }

    @Test
    @DisplayName("excerpt rejects null text invalid ranges and a negative source-unit limit")
    void rejectsInvalidExcerptArguments() {
        assertAll(
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> LineText.excerpt(null, 0, 0, 1))
                        .withMessage("text"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> LineText.rawExcerpt(null, 0, 0, 1))
                        .withMessage("text"),
                () -> assertThatIndexOutOfBoundsException()
                        .isThrownBy(() -> LineText.excerpt("a", -1, 1, 1)),
                () -> assertThatIndexOutOfBoundsException()
                        .isThrownBy(() -> LineText.excerpt("a", 1, 0, 1)),
                () -> assertThatIndexOutOfBoundsException()
                        .isThrownBy(() -> LineText.excerpt("a", 0, 2, 1)),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> LineText.excerpt("a", 0, 1, -1))
                        .withMessageContaining("maxUnits")
                        .withMessageContaining("-1"));
    }

    @Test
    @DisplayName("append rejects null destinations texts and invalid ranges")
    void rejectsInvalidAppendArguments() {
        assertAll(
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> LineText.appendEscaped(null, "a", 0, 1))
                        .withMessage("out"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> LineText.appendEscaped(new StringBuilder(), null, 0, 0))
                        .withMessage("text"),
                () -> assertThatIndexOutOfBoundsException()
                        .isThrownBy(() -> LineText.appendEscaped(new StringBuilder(), "a", -1, 1)),
                () -> assertThatIndexOutOfBoundsException()
                        .isThrownBy(() -> LineText.appendEscaped(new StringBuilder(), "a", 1, 0)));
    }

    @Test
    @DisplayName("quoted rejects null text and a negative source-unit limit")
    void rejectsInvalidQuoteArguments() {
        assertAll(
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> LineText.quoted(null, 1))
                        .withMessage("text"),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> LineText.quoted("a", -1))
                        .withMessageContaining("maxUnits")
                        .withMessageContaining("-1"));
    }
}
