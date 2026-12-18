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

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies the shared ASCII digit and separator rules.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class AsciiDigitsTest {

    @Test
    @DisplayName("ASCII alphanumerics map to base-36 digit values")
    void decodesAsciiDigits() {
        assertAll(
                () -> assertThat(AsciiDigits.digit('0')).isZero(),
                () -> assertThat(AsciiDigits.digit('9')).isEqualTo(9),
                () -> assertThat(AsciiDigits.digit('a')).isEqualTo(10),
                () -> assertThat(AsciiDigits.digit('z')).isEqualTo(35),
                () -> assertThat(AsciiDigits.digit('A')).isEqualTo(10),
                () -> assertThat(AsciiDigits.digit('Z')).isEqualTo(35),
                () -> assertThat(AsciiDigits.hexDigit('F')).isEqualTo(15),
                () -> assertThat(AsciiDigits.hexDigit('g')).isEqualTo(-1));
    }

    @Test
    @DisplayName("punctuation and non-ASCII digits never become digits")
    void rejectsOtherCharacters() {
        final char[] characters = {'/', ':', '@', '[', '`', '{', '١', '１'};

        for (final char character : characters) {
            assertThat(AsciiDigits.digit(character)).isEqualTo(-1);
        }
        assertAll(
                () -> assertThat(AsciiDigits.isDigit('1', 2)).isTrue(),
                () -> assertThat(AsciiDigits.isDigit('2', 2)).isFalse());
    }

    @Test
    @DisplayName("radix validation accepts both endpoints and rejects values outside them")
    void validatesRadix() {
        AsciiDigits.checkRadix(2);
        AsciiDigits.checkRadix(36);

        assertAll(
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> AsciiDigits.checkRadix(1))
                        .withMessage("radix must be between 2 and 36: 1"),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> AsciiDigits.checkRadix(37))
                        .withMessage("radix must be between 2 and 36: 37"));
    }

    @Test
    @DisplayName("separator validation distinguishes integer and floating punctuation")
    void validatesSeparators() {
        AsciiDigits.checkSeparator(-1, false);
        AsciiDigits.checkSeparator('.', false);
        AsciiDigits.checkSeparator('_', true);

        assertAll(
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> AsciiDigits.checkSeparator('a', false))
                        .withMessage("separator must be -1 or a character other than an ASCII letter, "
                                + "ASCII digit or surrogate: 97"),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> AsciiDigits.checkSeparator('.', true))
                        .withMessage("separator must be -1 or a character other than an ASCII letter, ASCII digit, "
                                + "'.', '+', '-' or surrogate: 46"));
    }

    @Test
    @DisplayName("separator placement inspects only the current run and identifies the second repeated separator")
    void detectsMisplacedSeparators() {
        assertAll(
                () -> assertThat(AsciiDigits.isMisplacedSeparator("_1", 0, 0, 2, 10, '_')).isTrue(),
                () -> assertThat(AsciiDigits.isMisplacedSeparator("1_", 1, 0, 2, 10, '_')).isTrue(),
                () -> assertThat(AsciiDigits.isMisplacedSeparator("1__0", 1, 0, 4, 10, '_')).isFalse(),
                () -> assertThat(AsciiDigits.isMisplacedSeparator("1__0", 2, 0, 4, 10, '_')).isTrue(),
                () -> assertThat(AsciiDigits.isMisplacedSeparator("1_0", 1, 0, 3, 10, '_')).isFalse(),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> AsciiDigits.isMisplacedSeparator(null, 0, 0, 0, 10, '_'))
                        .withMessage("text"));
    }
}
