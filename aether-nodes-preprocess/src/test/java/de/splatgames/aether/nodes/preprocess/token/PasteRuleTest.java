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

import de.splatgames.aether.nodes.kind.SyntaxKind;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies paste relexing for valid, invalid, comment, empty, and diagnosed concatenations.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class PasteRuleTest {

    @Test
    @DisplayName("relexing accepts exactly one significant token")
    void recognizesValidPastes() {
        final PasteRule rule = PasteRule.relex(MiniCpp.LEXER, MiniCpp.VOCABULARY);

        assertAll(
                () -> assertKind(rule.glue("-", ">"), MiniCpp.Kind.ARROW),
                () -> assertKind(rule.glue("1e", "+"), MiniCpp.Kind.NUMBER),
                () -> assertKind(rule.glue("a", "b"), MiniCpp.Kind.IDENT));
    }

    @Test
    @DisplayName("relexing rejects multiple tokens, comments, empty text, and diagnostics")
    void rejectsInvalidPastes() {
        final PasteRule rule = PasteRule.relex(MiniCpp.LEXER, MiniCpp.VOCABULARY);

        assertAll(
                () -> assertThat(rule.glue("+", "-")).isNull(),
                () -> assertThat(rule.glue("/", "/")).isNull(),
                () -> assertThat(rule.glue("", "")).isNull(),
                () -> assertThat(rule.glue("a", "\"b")).isNull(),
                () -> assertThatNullPointerException().isThrownBy(() -> rule.glue(null, "x")),
                () -> assertThatNullPointerException().isThrownBy(() -> PasteRule.relex(null, MiniCpp.VOCABULARY)),
                () -> assertThatNullPointerException().isThrownBy(() -> PasteRule.relex(MiniCpp.LEXER, null)));
    }

    /**
     * Asserts one returned kind by enum declaration.
     *
     * @param actual the returned kind
     * @param expected the expected declaration
     */
    private static void assertKind(
            @org.jetbrains.annotations.Nullable final SyntaxKind actual,
            @org.jetbrains.annotations.NotNull final MiniCpp.Kind expected) {
        assertThat(actual).isSameAs(MiniCpp.KINDS.kind(expected));
    }
}
