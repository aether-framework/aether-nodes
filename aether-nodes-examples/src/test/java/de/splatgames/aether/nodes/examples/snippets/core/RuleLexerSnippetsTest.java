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

package de.splatgames.aether.nodes.examples.snippets.core;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * Verifies every value claimed by the compiled rule-lexer snippets.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class RuleLexerSnippetsTest {

    @Test
    @DisplayName("syntax-kind and enum builders produce the literal keyword and number token dump")
    void scansBasicRules() {
        assertAll(
                () -> assertEquals("""
                        LET@0..3 "let" [AT_LINE_START]
                        WHITESPACE@3..4 " "
                        PLUS@4..5 "+"
                        WHITESPACE@5..6 " "
                        NUMBER@6..8 "42" [JOINT_WITH_NEXT]
                        EOF@8..8 ""
                        """, RuleLexerSnippets.ruleLexerBasics()),
                () -> assertEquals("""
                        LET@0..3 "let" [AT_LINE_START]
                        WHITESPACE@3..4 " "
                        PLUS@4..5 "+"
                        WHITESPACE@5..6 " "
                        NUMBER@6..8 "42" [JOINT_WITH_NEXT]
                        EOF@8..8 ""
                        """, RuleLexerSnippets.ruleLexerEnum()));
    }

    @Test
    @DisplayName("comment and number-shape snippets produce their literal results")
    void scansCommentsAndBuildsNumberShape() {
        assertAll(
                () -> assertEquals("""
                        COMMENT@0..28 "(* outer (* inner *) done *)"
                        WHITESPACE@28..29 " "
                        STRING@29..33 "\\\"ok\\\"" [JOINT_WITH_NEXT,AT_LINE_START]
                        EOF@33..33 ""
                        """, RuleLexerSnippets.ruleLexerComments()),
                () -> assertEquals(
                        "NumberShape[separator='_', radixPrefixes=true, fraction=false, "
                                + "exponent=false, suffixes=[u8, L]]",
                        RuleLexerSnippets.numberShapes()));
    }
}
