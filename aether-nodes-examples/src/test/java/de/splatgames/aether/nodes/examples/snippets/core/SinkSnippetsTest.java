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

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * Verifies the literal results documented by parser-to-tree sink snippets.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class SinkSnippetsTest {

    @Test
    @DisplayName("buildLosslessTree returns the documented indented dump")
    void buildsLosslessTree() {
        assertEquals("""
                ROOT@0..5
                  IDENT@0..1 "a"
                  WHITESPACE@1..2 " "
                  PLUS@2..3 "+"
                  WHITESPACE@3..4 " "
                  IDENT@4..5 "b"
                  EOF@5..5 ""
                """, SinkSnippets.buildLosslessTree());
    }

    @Test
    @DisplayName("customTriviaPolicy keeps documentation trivia leading")
    void keepsDocumentationTriviaLeading() {
        assertEquals(java.util.List.of("/// docs", "\n"), SinkSnippets.customTriviaPolicy());
    }

    @Test
    @DisplayName("verifyLossless returns no problems")
    void verifiesLosslessTree() {
        assertEquals(0, SinkSnippets.verifyLossless());
    }
}
