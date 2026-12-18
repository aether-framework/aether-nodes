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

package de.splatgames.aether.nodes.examples.snippets.combinator;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * Verifies every literal value claimed by the compiled combinator snippets.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class CombinatorSnippetsTest {

    @Test
    @DisplayName("the grammar snippet returns its parsed names")
    void parsesNameList() {
        assertEquals(List.of("ab", "c"), CombinatorSnippets.combinatorGrammar());
    }

    @Test
    @DisplayName("the tree snippet returns its documented event stream")
    void parsesTree() {
        assertEquals("""
                ROOT@0..3
                  IDENT@0..1 "a"
                  COMMA@1..2 ","
                  IDENT@2..3 "b"
                  EOF@3..3 ""
                """, CombinatorSnippets.combinatorTree());
    }

    @Test
    @DisplayName("the node snippet retains a named list node in its event tree")
    void parsesNodeTree() {
        assertEquals("""
                ROOT@0..5
                  LIST@0..5
                    LP@0..1 "("
                    IDENT@1..2 "a"
                    COMMA@2..3 ","
                    IDENT@3..4 "b"
                    RP@4..5 ")"
                  EOF@5..5 ""
                """, CombinatorSnippets.combinatorNodes());
    }

    @Test
    @DisplayName("the custom combinator consumes and returns the number token")
    void parsesCustomNumber() {
        assertEquals("42", CombinatorSnippets.combinatorCustom());
    }

    @Test
    @DisplayName("the recursion snippet returns its documented recursive grammar")
    void buildsRecursiveGrammar() {
        assertEquals("""
                root = type ;
                type = IDENT [ `<` [ type { `,` type } ] `>` ] ;""",
                CombinatorSnippets.combinatorRecursion().describe());
    }

    @Test
    @DisplayName("the speculative choice snippet selects the member alternative")
    void backtracksToMember() {
        assertEquals("member:name", CombinatorSnippets.combinatorAttempt());
    }

    @Test
    @DisplayName("the contextual choice snippet selects the keyword alternative")
    void selectsContextualKeyword() {
        assertEquals("keyword", CombinatorSnippets.combinatorContextual());
    }

    @Test
    @DisplayName("the typing snippet returns a consuming sequence syntax")
    void preservesConsumingType() {
        assertEquals("Syntax[then]", CombinatorSnippets.combinatorTyping().toString());
    }

    @Test
    @DisplayName("the mixed parser snippet returns the combinator value")
    void mixesParserStyles() {
        assertEquals("name", CombinatorSnippets.combinatorMixing());
    }

    @Test
    @DisplayName("the description snippet returns its documented grammar text")
    void describesGrammar() {
        assertEquals("root = IDENT { `.` IDENT } ;", CombinatorSnippets.combinatorDescribe());
    }

    @Test
    @DisplayName("the expression snippet honors operator precedence")
    void evaluatesExpression() {
        assertEquals(7L, CombinatorSnippets.combinatorExpression());
    }

    @Test
    @DisplayName("the between snippet retains the delimited list value")
    void parsesBetween() {
        assertEquals(List.of("a", "b"), CombinatorSnippets.combinatorBetween());
    }

    @Test
    @DisplayName("the trailing-separator snippet accepts its final comma")
    void parsesTrailingSeparator() {
        assertEquals(List.of("a", "b"), CombinatorSnippets.combinatorAllowTrailing());
    }
}
