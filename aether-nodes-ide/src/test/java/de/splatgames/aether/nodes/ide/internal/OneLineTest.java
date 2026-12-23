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

package de.splatgames.aether.nodes.ide.internal;

import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;

/**
 * Verifies the rule for texts that an editor shows in one line.
 *
 * @author Erik Pförtner
 * @since 0.2.0
 */
final class OneLineTest {

    @Test
    @DisplayName("returns the same text, with spaces at its ends and characters outside the first plane")
    void acceptsOneLine() {
        final String text = " a \uD83D\uDE00 b\u00A0";

        assertThat(OneLine.require("the text", text)).isSameAs(text);
        assertThat(OneLine.requireNoBreak("the text", text)).isSameAs(text);
        assertThat(OneLine.requireNoBreak("the text", "")).isEmpty();
        assertThat(OneLine.indexOfBreak(text)).isEqualTo(-1);
        assertThat(OneLine.indexOfBreak("")).isEqualTo(-1);
    }

    @ParameterizedTest
    @ValueSource(strings = {"", " ", "\t", "\n", "\u2028"})
    @DisplayName("a blank text is rejected with the words that name it")
    void rejectsBlankText(@NotNull final String text) {
        assertThatIllegalArgumentException().isThrownBy(() -> OneLine.require("the text", text))
                .withMessage("the text is not blank");
    }

    @ParameterizedTest
    @ValueSource(chars = {'\n', '\r', '\t', '\u0000', '\u0085', '\u2028', '\u2029', '\u007F'})
    @DisplayName("a control character or a line separator is rejected with its offset and without the text")
    void rejectsBreaks(final char character) {
        assertThat(OneLine.breaksLine(character)).isTrue();
        assertThat(OneLine.indexOfBreak("ab" + character + character)).isEqualTo(2);
        assertThatIllegalArgumentException().isThrownBy(() -> OneLine.require("the text", "secret" + character))
                .withMessage("the text is one line without control characters, found one at 6");
        assertThatIllegalArgumentException()
                .isThrownBy(() -> OneLine.requireNoBreak("the text", String.valueOf(character)))
                .withMessage("the text is one line without control characters, found one at 0");
    }

    @Test
    @DisplayName("each run of breaks becomes one space, a run at the end is dropped, and one line stays the same text")
    void joinsLines() {
        final String text = " a  \uD83D\uDE00 b ";

        assertThat(OneLine.joined(text)).isSameAs(text);
        assertThat(OneLine.joined("")).isEmpty();
        assertThat(OneLine.joined("a\r\nb\u2028\u0000\tc \n d\n\n")).isEqualTo("a b c   d");
        assertThat(OneLine.joined("\na")).isEqualTo(" a");
        assertThat(OneLine.joined("\r\n")).isEmpty();
    }

    @Test
    @DisplayName("null arguments are rejected by name")
    void rejectsNull() {
        assertThatNullPointerException().isThrownBy(() -> OneLine.require(null, "a")).withMessage("what");
        assertThatNullPointerException().isThrownBy(() -> OneLine.require("a", null)).withMessage("value");
        assertThatNullPointerException().isThrownBy(() -> OneLine.requireNoBreak(null, "a")).withMessage("what");
        assertThatNullPointerException().isThrownBy(() -> OneLine.requireNoBreak("a", null)).withMessage("value");
        assertThatNullPointerException().isThrownBy(() -> OneLine.indexOfBreak(null)).withMessage("value");
        assertThatNullPointerException().isThrownBy(() -> OneLine.joined(null)).withMessage("value");
    }
}
