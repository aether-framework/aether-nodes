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

package de.splatgames.aether.nodes.preprocess.token;

import de.splatgames.aether.nodes.kind.KindSet;
import de.splatgames.aether.nodes.lex.TokenBuffer;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies C-style argument stringizing, spacing, escaping, and empty input.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class StringizeRuleTest {

    /**
     * C-style rule for the fixture's string and character kinds.
     */
    private static final StringizeRule RULE = StringizeRule.cStyle(KindSet.of(
            MiniCpp.KINDS.kind(MiniCpp.Kind.STRING),
            MiniCpp.KINDS.kind(MiniCpp.Kind.CHAR)));

    @Test
    @DisplayName("C-style stringizing collapses trivia to one space")
    void collapsesTrivia() {
        assertThat(stringize("  a   /* c */  b  ")).isEqualTo("\"a b\"");
    }

    @Test
    @DisplayName("C-style stringizing escapes quotes and backslashes only inside literal tokens")
    void escapesLiteralTokens() {
        assertAll(
                () -> assertThat(stringize("\"a\\n\" '\\\''"))
                        .isEqualTo("\"\\\"a\\\\n\\\" '\\\\''\""),
                () -> assertThat(stringize("@\\n")).isEqualTo("\"@\\n\""));
    }

    @Test
    @DisplayName("C-style stringizing turns an empty slice into an empty string token")
    void stringizesEmptySlice() {
        final TokenBuffer tokens = MiniCpp.tokens("");
        final TokenSlice empty = TokenSlice.of(tokens, 0, 0);

        assertAll(
                () -> assertThat(RULE.stringize(empty)).isEqualTo("\"\""),
                () -> assertThatNullPointerException().isThrownBy(() -> RULE.stringize(null)),
                () -> assertThatNullPointerException().isThrownBy(() -> StringizeRule.cStyle(null)));
    }

    /**
     * Tokenizes and stringizes one complete fixture argument.
     *
     * @param text the raw argument text
     * @return the C-style spelling
     */
    @org.jetbrains.annotations.Nullable
    private static String stringize(@org.jetbrains.annotations.NotNull final String text) {
        final TokenBuffer tokens = MiniCpp.tokens(text);
        return RULE.stringize(TokenSlice.of(tokens, 0, tokens.size() - 1));
    }
}
