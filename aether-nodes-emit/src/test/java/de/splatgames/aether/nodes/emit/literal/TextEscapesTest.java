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

package de.splatgames.aether.nodes.emit.literal;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies fixed escape-set boundaries and shared output-length checks.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class TextEscapesTest {

    @Test
    @DisplayName("the fixed invisible set includes every range boundary and excludes its neighbors")
    void recognizesInvisibleBoundaries() {
        assertAll(
                () -> assertThat(TextEscapes.isInvisible(0x001F)).isTrue(),
                () -> assertThat(TextEscapes.isInvisible(0x0020)).isFalse(),
                () -> assertThat(TextEscapes.isInvisible(0x007E)).isFalse(),
                () -> assertThat(TextEscapes.isInvisible(0x007F)).isTrue(),
                () -> assertThat(TextEscapes.isInvisible(0x009F)).isTrue(),
                () -> assertThat(TextEscapes.isInvisible(0x00A0)).isFalse(),
                () -> assertThat(TextEscapes.isInvisible(0x00AD)).isTrue(),
                () -> assertThat(TextEscapes.isInvisible(0x200A)).isFalse(),
                () -> assertThat(TextEscapes.isInvisible(0x200B)).isTrue(),
                () -> assertThat(TextEscapes.isInvisible(0x200F)).isTrue(),
                () -> assertThat(TextEscapes.isInvisible(0x2010)).isFalse(),
                () -> assertThat(TextEscapes.isInvisible(0x2027)).isFalse(),
                () -> assertThat(TextEscapes.isInvisible(0x2028)).isTrue(),
                () -> assertThat(TextEscapes.isInvisible(0x202E)).isTrue(),
                () -> assertThat(TextEscapes.isInvisible(0x202F)).isFalse(),
                () -> assertThat(TextEscapes.isInvisible(0x2064)).isTrue(),
                () -> assertThat(TextEscapes.isInvisible(0x2065)).isFalse(),
                () -> assertThat(TextEscapes.isInvisible(0x2066)).isTrue(),
                () -> assertThat(TextEscapes.isInvisible(0x206F)).isTrue(),
                () -> assertThat(TextEscapes.isInvisible(0xFEFE)).isFalse(),
                () -> assertThat(TextEscapes.isInvisible(0xFEFF)).isTrue(),
                () -> assertThat(TextEscapes.isInvisible(0xFFFB)).isTrue(),
                () -> assertThat(TextEscapes.isInvisible(0xFFFC)).isFalse(),
                () -> assertThat(TextEscapes.isInvisible(0xD800)).isTrue());
    }

    @Test
    @DisplayName("checkedLength accepts the exact JVM array bound and rejects one character more")
    void checksOutputLengthBoundary() {
        assertAll(
                () -> assertThat(TextEscapes.checkedLength(Integer.MAX_VALUE - 8L, "Java string"))
                        .isEqualTo(Integer.MAX_VALUE - 8),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> TextEscapes.checkedLength(Integer.MAX_VALUE - 7L, "Java string"))
                        .withMessage("Java string literal would need 2147483640 characters, more than 2147483639"));
    }

    @Test
    @DisplayName("appendHex uses exact upper and lower case digits")
    void appendsHexDigits() {
        final StringBuilder upper = new StringBuilder();
        final StringBuilder lower = new StringBuilder();

        TextEscapes.appendHex(upper, 0x00C0FFEE, 8, true);
        TextEscapes.appendHex(lower, 0x00C0FFEE, 8, false);

        assertAll(
                () -> assertThat(upper).hasToString("00C0FFEE"),
                () -> assertThat(lower).hasToString("00c0ffee"),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> TextEscapes.appendHex(upper, 0, 0, true))
                        .withMessage("digits must be positive: 0"));
    }

    @Test
    @DisplayName("shared helpers reject null references")
    @SuppressWarnings("NullAway")
    void rejectsNulls() {
        assertAll(
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> TextEscapes.checkedLength(0, null))
                        .withMessage("kind"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> TextEscapes.appendHex(null, 0, 1, true))
                        .withMessage("out"));
    }
}
