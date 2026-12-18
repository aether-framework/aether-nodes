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
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies stable token-flag values and canonical descriptions.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class TokenFlagsTest {

    @Test
    @DisplayName("flag constants occupy the seven low bits with the documented lexer subset")
    void exposesStableBits() {
        assertAll(
                () -> assertThat(TokenFlags.UNTERMINATED).isEqualTo(1),
                () -> assertThat(TokenFlags.MALFORMED).isEqualTo(2),
                () -> assertThat(TokenFlags.JOINT_WITH_NEXT).isEqualTo(4),
                () -> assertThat(TokenFlags.PRECEDED_BY_NEWLINE).isEqualTo(8),
                () -> assertThat(TokenFlags.AT_LINE_START).isEqualTo(16),
                () -> assertThat(TokenFlags.USER_1).isEqualTo(32),
                () -> assertThat(TokenFlags.USER_2).isEqualTo(64),
                () -> assertThat(TokenFlags.LEXER_SETTABLE).isEqualTo(0x63),
                () -> assertThat(TokenFlags.ALL).isEqualTo(0x7F),
                () -> assertThat(TokenFlags.ALL).isLessThan(0x80));
    }

    @Test
    @DisplayName("descriptions list selected names in ascending bit order")
    void describesFlagsInBitOrder() {
        assertAll(
                () -> assertThat(TokenFlags.describe(0)).isEmpty(),
                () -> assertThat(TokenFlags.describe(TokenFlags.JOINT_WITH_NEXT | TokenFlags.AT_LINE_START))
                        .isEqualTo("JOINT_WITH_NEXT,AT_LINE_START"),
                () -> assertThat(TokenFlags.describe(TokenFlags.ALL)).isEqualTo(
                        "UNTERMINATED,MALFORMED,JOINT_WITH_NEXT,PRECEDED_BY_NEWLINE,AT_LINE_START,USER_1,USER_2"));
    }

    @Test
    @DisplayName("descriptions reject reserved and unknown bits with their hexadecimal value")
    void rejectsUnknownBits() {
        assertThatIllegalArgumentException()
                .isThrownBy(() -> TokenFlags.describe(0x180))
                .withMessageContaining("0x180");
    }
}
