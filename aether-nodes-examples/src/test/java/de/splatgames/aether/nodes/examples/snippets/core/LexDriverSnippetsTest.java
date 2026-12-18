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

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Verifies every value claimed by the compiled lexer-driver snippets.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class LexDriverSnippetsTest {

    @Test
    @DisplayName("direct and enum lexer snippets produce their literal token results")
    void scansWithBothCallbackForms() {
        assertAll(
                () -> assertEquals("""
                        IDENT@0..4 "word" [JOINT_WITH_NEXT,AT_LINE_START]
                        ERROR_TOKEN@4..5 "?" [JOINT_WITH_NEXT]
                        EOF@5..5 ""
                        """, LexDriverSnippets.handWrittenLexer()),
                () -> assertEquals(2, LexDriverSnippets.enumLexer()));
    }

    @Test
    @DisplayName("mode and range snippets return their literal counts and bounds")
    void appliesModesAndOptions() {
        assertAll(
                () -> assertEquals(4, LexDriverSnippets.lexerModes()),
                () -> assertEquals(List.of(2, 7, 32), LexDriverSnippets.lexOptionsRange()));
    }

    @Test
    @DisplayName("stream and restart snippets expose the complete expected sequence")
    void streamsAndRestarts() {
        assertAll(
                () -> assertEquals(List.of("IDENT", "PLUS", "IDENT", "EOF"),
                        LexDriverSnippets.pullTokens()),
                () -> assertTrue(LexDriverSnippets.restartFromState()));
    }

    @Test
    @DisplayName("suffix relexing reproduces the literal complete dump")
    void relexesSuffix() {
        assertEquals("""
                IDENT@0..1 "a" [JOINT_WITH_NEXT,AT_LINE_START]
                PLUS@1..2 "+" [JOINT_WITH_NEXT]
                IDENT@2..3 "b" [JOINT_WITH_NEXT]
                EOF@3..3 "" {state=-1}
                """, LexDriverSnippets.relexSuffix());
    }
}
