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
import static org.junit.jupiter.api.Assertions.assertFalse;

/**
 * Verifies compiled language-facade JavaDoc snippets and their literal results.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class LanguageSnippetsTest {

    @Test
    @DisplayName("facade and hand-composed parse produce the same non-empty tree dump")
    void facadeIsThinComposition() {
        final String facade = LanguageSnippets.facadeParse();
        final String handComposed = LanguageSnippets.handComposedParse();

        assertAll(
                () -> assertFalse(facade.isEmpty()),
                () -> assertEquals(handComposed, facade));
    }

    @Test
    @DisplayName("custom sink and value-language snippets return their literal results")
    void replaysCustomSinkAndEvaluatesValueLanguage() {
        assertAll(
                () -> assertEquals(1, LanguageSnippets.languageSink()),
                () -> assertEquals(3L, LanguageSnippets.valueLanguage()));
    }

    @Test
    @DisplayName("diagnostic snippet renders the literal deterministic ASCII report")
    void rendersDiagnostics() {
        assertEquals("""
                error[AN0100]: unexpected character ?
                 --> <input>:1:1
                  |
                1 | ?
                  | ^

                error: aborting due to 1 previous error
                """, LanguageSnippets.renderedDiagnostics());
    }
}
