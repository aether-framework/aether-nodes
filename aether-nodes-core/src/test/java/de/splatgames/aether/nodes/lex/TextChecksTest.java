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

package de.splatgames.aether.nodes.lex;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIndexOutOfBoundsException;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies bounded text-flow and invisible-character scans.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class TextChecksTest {

    @Test
    @DisplayName("text flow scan returns the first matching UTF-16 offset inside the selected range")
    void findsFirstTextFlowControlInRange() {
        final String text = Character.toString(0x202E) + "ab" + Character.toString(0x2066) + "c";

        assertAll(
                () -> assertThat(TextChecks.findTextFlowControl(text, 0, text.length())).isZero(),
                () -> assertThat(TextChecks.findTextFlowControl(text, 1, text.length())).isEqualTo(3),
                () -> assertThat(TextChecks.findTextFlowControl(text, 1, 3)).isEqualTo(-1));
    }

    @Test
    @DisplayName("invisible scan finds ignorable BMP and astral code points but not whitespace")
    void findsIdentifierIgnorables() {
        final String astral = Character.toString(0xE0020);
        final String text = "\t\n\r" + Character.toString(0x00AD) + Character.toString(0x061C)
                + Character.toString(0xFEFF) + astral;
        final String whitespace = "\t\n\r" + Character.toString(0x000B) + Character.toString(0x000C);

        assertAll(
                () -> assertThat(TextChecks.findInvisible(text, 0, text.length())).isEqualTo(3),
                () -> assertThat(TextChecks.findInvisible(text, 4, text.length())).isEqualTo(4),
                () -> assertThat(TextChecks.findInvisible(text, 5, text.length())).isEqualTo(5),
                () -> assertThat(TextChecks.findInvisible(text, 6, text.length())).isEqualTo(6),
                () -> assertThat(TextChecks.findInvisible(whitespace, 0, whitespace.length())).isEqualTo(-1));
    }

    @Test
    @DisplayName("lone surrogates are traversed without matching")
    void ignoresLoneSurrogates() {
        final String text = "a" + String.valueOf((char) 0xD800) + "b" + String.valueOf((char) 0xDC00);

        assertAll(
                () -> assertThat(TextChecks.findTextFlowControl(text, 0, text.length())).isEqualTo(-1),
                () -> assertThat(TextChecks.findInvisible(text, 0, text.length())).isEqualTo(-1));
    }

    @Test
    @DisplayName("surrogate pairs do not extend a selected range")
    void respectsSurrogatePairRegionBoundaries() {
        final String text = "x" + Character.toString(0xE0020);

        assertAll(
                () -> assertThat(TextChecks.findInvisible(text, 0, 2)).isEqualTo(-1),
                () -> assertThat(TextChecks.findTextFlowControl(text, 0, 2)).isEqualTo(-1),
                () -> assertThat(TextChecks.findInvisible(text, 2, 3)).isEqualTo(-1),
                () -> assertThat(TextChecks.findTextFlowControl(text, 2, 3)).isEqualTo(-1));
    }

    @Test
    @DisplayName("empty ranges return minus one")
    void acceptsEmptyRange() {
        assertAll(
                () -> assertThat(TextChecks.findTextFlowControl("abc", 2, 2)).isEqualTo(-1),
                () -> assertThat(TextChecks.findInvisible("abc", 0, 0)).isEqualTo(-1));
    }

    @Test
    @DisplayName("both scans reject null and invalid half-open ranges")
    void rejectsInvalidInput() {
        assertAll(
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> TextChecks.findInvisible(null, 0, 0)).withMessage("text"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> TextChecks.findTextFlowControl(null, 0, 0)).withMessage("text"),
                () -> assertThatIndexOutOfBoundsException()
                        .isThrownBy(() -> TextChecks.findInvisible("abc", -1, 1)),
                () -> assertThatIndexOutOfBoundsException()
                        .isThrownBy(() -> TextChecks.findInvisible("abc", 2, 1)),
                () -> assertThatIndexOutOfBoundsException()
                        .isThrownBy(() -> TextChecks.findTextFlowControl("abc", 0, 4)));
    }
}
