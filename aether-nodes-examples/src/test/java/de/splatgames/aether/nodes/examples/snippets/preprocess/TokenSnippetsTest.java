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

package de.splatgames.aether.nodes.examples.snippets.preprocess;

import de.splatgames.aether.nodes.preprocess.token.FunctionMacro;
import de.splatgames.aether.nodes.preprocess.token.MacroTable;
import de.splatgames.aether.nodes.preprocess.token.ObjectMacro;
import de.splatgames.aether.nodes.preprocess.token.TokenDirectiveSyntax;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Verifies every compiled token-preprocessing snippet.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class TokenSnippetsTest {

    @Test
    @DisplayName("token slice snippet preserves lossless source text")
    void tokenSlicePreservesText() {
        assertEquals("alpha + beta", TokenSnippets.tokenSliceOf());
    }

    @Test
    @DisplayName("token directive syntax snippet retains splice trivia")
    void directiveSyntaxRetainsSpliceTrivia() {
        final TokenDirectiveSyntax syntax = TokenSnippets.tokenDirectiveSyntax();

        assertAll(
                () -> assertEquals("#", syntax.introducer().fixedText()),
                () -> assertEquals(1, syntax.spliceTrivia().size()),
                () -> assertTrue(syntax.spliceTrivia().toList().getFirst().isTrivia()));
    }

    @Test
    @DisplayName("macro definition snippets preserve names, parameters, and bodies")
    void macroSnippetsBuildDefinitions() {
        final MacroTable table = TokenSnippets.macroTableOf();
        final FunctionMacro function = TokenSnippets.functionMacroOf();

        assertAll(
                () -> assertEquals(List.of("ANSWER"), table.names()),
                () -> assertEquals("42", ((ObjectMacro) table.macros().getFirst()).body().text()),
                () -> assertEquals("ADD", function.name()),
                () -> assertEquals(List.of("left", "right"), function.parameters()),
                () -> assertEquals("left + right", function.body().text()));
    }

    @Test
    @DisplayName("paste and stringize rule snippets produce literal spellings")
    void ruleSnippetsProduceSpellings() {
        assertAll(
                () -> assertEquals("->", TokenSnippets.pasteRuleRelex()),
                () -> assertEquals("\"a b\"", TokenSnippets.stringizeRuleCStyle()));
    }

    @Test
    @DisplayName("token preprocessor snippet expands its predefined macro")
    void tokenPreprocessorExpandsMacro() {
        assertEquals("42", TokenSnippets.tokenPreprocessorRun());
    }

    @Test
    @DisplayName("function and procedural macro snippets expand their arguments")
    void macroRunsExpandArguments() {
        assertAll(
                () -> assertEquals("1 + 2", TokenSnippets.functionMacroRun()),
                () -> assertEquals("a", TokenSnippets.proceduralMacroParenthesized()),
                () -> assertEquals("2", TokenSnippets.proceduralMacroObjectLike()));
    }

    @Test
    @DisplayName("expanded token output materializes as a token buffer")
    void expandedTokensMaterialize() {
        assertEquals("42", TokenSnippets.expandedTokensToBuffer());
    }
}
