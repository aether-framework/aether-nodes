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

package de.splatgames.aether.nodes.emit.c;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies the shared C byte escape table and output-length guard.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class CEscapesTest {

    @Test
    @DisplayName("reported escape lengths equal the bytes appended in both contexts")
    void reportsExactLengths() {
        for (int value = 0; value <= 0xFF; value++) {
            final int current = value;
            final StringBuilder string = new StringBuilder();
            final StringBuilder character = new StringBuilder();
            CEscapes.appendByte(string, current, false);
            CEscapes.appendByte(character, current, true);

            assertAll(
                    () -> assertThat(string).hasSize(CEscapes.escapedLength(current, false)),
                    () -> assertThat(character).hasSize(CEscapes.escapedLength(current, true)));
        }
    }

    @Test
    @DisplayName("the shared soft output limit accepts its boundary and rejects one over")
    void checksOutputLength() {
        assertAll(
                () -> assertThat(CEscapes.checkedLength(Integer.MAX_VALUE - 8L, "C comment"))
                        .isEqualTo(Integer.MAX_VALUE - 8),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> CEscapes.checkedLength(Integer.MAX_VALUE - 7L, "C comment"))
                        .withMessage("C comment would need 2147483640 characters, more than 2147483639"),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> CEscapes.checkedLength(-1, "C comment")));
    }

    @Test
    @DisplayName("values outside one unsigned byte are rejected")
    void rejectsNonBytes() {
        assertAll(
                () -> assertThatIllegalArgumentException().isThrownBy(
                        () -> CEscapes.appendByte(new StringBuilder(), -1, false)),
                () -> assertThatIllegalArgumentException().isThrownBy(
                        () -> CEscapes.escapedLength(256, false)),
                () -> assertThatNullPointerException().isThrownBy(
                        () -> CEscapes.appendByte(null, 0, false)).withMessage("out"),
                () -> assertThatNullPointerException().isThrownBy(
                        () -> CEscapes.checkedLength(0, null)).withMessage("kind"));
    }
}
