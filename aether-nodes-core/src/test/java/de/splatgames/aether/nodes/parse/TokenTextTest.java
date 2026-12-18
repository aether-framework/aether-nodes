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

package de.splatgames.aether.nodes.parse;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies parser token escaping, truncation and found-token descriptions.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class TokenTextTest {

    @Test
    @DisplayName("quoted excerpts escape controls, invisibles, quotes, slashes and unpaired surrogates")
    void escapesSpecialText() {
        final StringBuilder result = new StringBuilder();
        TokenText.appendQuoted(result, "\\\"\n\r\t\u0000\u0085​﻿\uD800", 20);

        assertThat(result.toString()).isEqualTo(
                "\"\\\\\\\"\\n\\r\\t\\u{0000}\\u{0085}\\u{200B}\\u{FEFF}\\u{D800}\"");
    }

    @Test
    @DisplayName("truncation never splits a valid surrogate pair")
    void preservesSurrogatePairsAtBoundary() {
        final StringBuilder result = new StringBuilder();
        TokenText.appendQuoted(result, "a😀b", 2);

        assertThat(result.toString()).isEqualTo("\"a...\"");
    }

    @Test
    @DisplayName("found descriptions use display text for fixed and EOF kinds and excerpts otherwise")
    void describesFoundTokens() {
        assertAll(
                () -> assertThat(TokenText.describe(TestParsers.kind(ParseKind.PLUS), "+")).isEqualTo("`+`"),
                () -> assertThat(TokenText.describe(TestParsers.kind(ParseKind.EOF), ""))
                        .isEqualTo("end of input"),
                () -> assertThat(TokenText.describe(TestParsers.kind(ParseKind.IDENT), "name"))
                        .isEqualTo("`name`"));
    }

    @Test
    @DisplayName("helper arguments reject null and negative limits")
    void validatesArguments() {
        assertAll(
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> TokenText.appendQuoted(null, "x", 1))
                        .withMessage("out"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> TokenText.appendQuoted(new StringBuilder(), null, 1))
                        .withMessage("text"),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> TokenText.appendQuoted(new StringBuilder(), "x", -1))
                        .withMessageContaining("-1"));
    }
}
