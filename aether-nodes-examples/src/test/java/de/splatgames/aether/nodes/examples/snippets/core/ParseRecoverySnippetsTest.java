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

import de.splatgames.aether.nodes.parse.InputStatus;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Verifies every literal value claimed by the compiled resilient-parser snippets.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class ParseRecoverySnippetsTest {

    @Test
    @DisplayName("value, expectation and status examples return their literal values")
    void parsesValuesAndClassifiesInput() {
        assertAll(
                () -> assertEquals(2, ParseRecoverySnippets.parseValue()),
                () -> assertEquals("INCOMPLETE: expected `;`, found end of input",
                        ParseRecoverySnippets.expectRecovery()),
                () -> assertEquals("expected value, found `;`",
                        ParseRecoverySnippets.expectingLabel()),
                () -> assertTrue(ParseRecoverySnippets.speculativeBranch()),
                () -> assertEquals(InputStatus.INVALID, ParseRecoverySnippets.nestingGuard()),
                () -> assertEquals("read another line", ParseRecoverySnippets.inputStatusRepl()));
    }

    @Test
    @DisplayName("tree driver records the literal flat tree")
    void parsesTree() {
        assertEquals("""
                ROOT@0..7
                  IDENT@0..3 "one"
                  COMMA@3..4 ","
                  IDENT@4..7 "two"
                  EOF@7..7 ""
                """, ParseRecoverySnippets.parseTree());
    }

    @Test
    @DisplayName("balanced recovery records one literal error node")
    void skipsToRecovery() {
        assertEquals("""
                ROOT@0..9
                  ERROR_NODE@0..6
                    !AN0201@0..6 "expected statement"
                    IDENT@0..3 "bad"
                    L_PAREN@3..4 "("
                    SEMI@4..5 ";"
                    R_PAREN@5..6 ")"
                  SEMI@6..7 ";"
                  IDENT@7..9 "ok"
                  EOF@9..9 ""
                """, ParseRecoverySnippets.recoverySkip());
    }

    @Test
    @DisplayName("context switch reclassifies the unconsumed slash")
    void relexesContextualSuffix() {
        assertEquals("""
                ROOT@0..3
                  IDENT@0..1 "a"
                  NUMBER@1..2 "/"
                  IDENT@2..3 "b"
                  EOF@3..3 ""
                """, ParseRecoverySnippets.relexContextSwitch());
    }
}
