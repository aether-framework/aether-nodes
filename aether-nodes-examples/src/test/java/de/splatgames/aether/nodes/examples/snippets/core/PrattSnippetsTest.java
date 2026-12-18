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
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Verifies every literal value claimed by the compiled Pratt snippets.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class PrattSnippetsTest {

    @Test
    @DisplayName("operator-table derivation and value evaluation return their documented values")
    void buildsAndEvaluates() {
        assertAll(
                () -> assertTrue(PrattSnippets.operatorTable()),
                () -> assertEquals("expected expression, found `*`", PrattSnippets.operandLabel()),
                () -> assertEquals(15L, PrattSnippets.prattEvaluate()));
    }

    @Test
    @DisplayName("tree-mode Pratt parsing returns the documented precedence tree")
    void parsesExpressionTree() {
        assertEquals("""
                ROOT@0..9
                  BINARY@0..9
                    LITERAL@0..1
                      NUMBER@0..1 "1"
                    PLUS@2..3 "+"
                    BINARY@4..9
                      LITERAL@4..5
                        NUMBER@4..5 "2"
                      STAR@6..7 "*"
                      LITERAL@8..9
                        NUMBER@8..9 "3"
                  EOF@9..9 ""
                """, PrattSnippets.prattExpression());
    }

    @Test
    @DisplayName("value-and-node Pratt parsing returns the documented value and precedence tree")
    void evaluatesAndRecordsExpressionTree() {
        assertEquals("""
                7
                ROOT@0..9
                  BINARY@0..9
                    NUMBER@0..1 "1"
                    PLUS@2..3 "+"
                    BINARY@4..9
                      NUMBER@4..5 "2"
                      STAR@6..7 "*"
                      NUMBER@8..9 "3"
                  EOF@9..9 ""
                """, PrattSnippets.prattEvaluateWithNodes());
    }
}
