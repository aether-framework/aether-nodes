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

package de.splatgames.aether.nodes.format.internal;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies bounded deterministic escaping for comment diagnostics.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class CommentExcerptTest {

    @Test
    @DisplayName("short and hexadecimal escapes follow the complete code-unit table")
    void escapesCompleteTable() {
        final String[] inputs = {
                "\\", "\"", "\n", "\r", "\t", "\u0000", "\u0008", "\u000B", "\u000C", "\u001F",
                "\u007F", "\u0085", "\u009F", "\u00AD", "\u061C", "\u200B", "\u200F", "\u2028",
                "\u2029", "\u202A", "\u202E", "\u2060", "\u2064", "\u2066", "\u2069", "\uFEFF"
        };
        final String[] expected = {
                "\\\\", "\\\"", "\\n", "\\r", "\\t", "\\u{0000}", "\\u{0008}",
                "\\u{000B}", "\\u{000C}", "\\u{001F}", "\\u{007F}", "\\u{0085}",
                "\\u{009F}", "\\u{00AD}", "\\u{061C}", "\\u{200B}", "\\u{200F}",
                "\\u{2028}", "\\u{2029}", "\\u{202A}", "\\u{202E}", "\\u{2060}",
                "\\u{2064}", "\\u{2066}", "\\u{2069}", "\\u{FEFF}"
        };

        for (int index = 0; index < inputs.length; index++) {
            assertThat(CommentExcerpt.of(inputs[index])).isEqualTo(expected[index]);
        }
    }

    @Test
    @DisplayName("the forty-unit bound marks truncation and preserves surrogate pairs")
    void truncatesWithoutSplittingPairs() {
        final String exact = "a".repeat(40);
        final String over = exact + "b";
        final String pairAtCut = "a".repeat(39) + "😀";

        assertAll(
                () -> assertThat(CommentExcerpt.of(exact)).isEqualTo("a".repeat(40)),
                () -> assertThat(CommentExcerpt.of(over)).isEqualTo("a".repeat(40) + "..."),
                () -> assertThat(CommentExcerpt.of(pairAtCut)).isEqualTo("a".repeat(39) + "..."));
    }

    @Test
    @DisplayName("unpaired surrogates escape while valid pairs and U+2065 remain literal")
    void handlesSurrogatesAndTableGap() {
        assertAll(
                () -> assertThat(CommentExcerpt.of("a\uD800b")).isEqualTo("a\\u{D800}b"),
                () -> assertThat(CommentExcerpt.of("\uDC00")).isEqualTo("\\u{DC00}"),
                () -> assertThat(CommentExcerpt.of("\uD801\uDC00")).isEqualTo("𐐀"),
                () -> assertThat(CommentExcerpt.of("\u2064\u2065\u2066"))
                        .isEqualTo("\\u{2064}\u2065\\u{2066}"));
    }

    @Test
    @DisplayName("null text is rejected by name")
    @SuppressWarnings("NullArgumentForNonNullParameter")
    void rejectsNullText() {
        assertThatNullPointerException().isThrownBy(() -> CommentExcerpt.of(null)).withMessage("text");
    }
}
