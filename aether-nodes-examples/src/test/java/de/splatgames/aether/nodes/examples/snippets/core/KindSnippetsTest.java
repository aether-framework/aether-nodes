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

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Verifies exact results documented by the compiled syntax-kind snippets.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@DisplayName("Syntax-kind snippets")
class KindSnippetsTest {

    @Test
    @DisplayName("declareEnum maps the addition declaration into its vocabulary")
    void mapsDeclaredEnumKind() {
        assertEquals("PLUS", KindSnippets.CalcKind.KINDS.kind(KindSnippets.CalcKind.PLUS).toString());
    }

    @Test
    @DisplayName("switchOnKind classifies a declared operator")
    void switchesOnDeclaredKind() {
        assertEquals("operator", KindSnippets.describe(
                KindSnippets.CalcKind.KINDS.kind(KindSnippets.CalcKind.STAR)));
    }

    @Test
    @DisplayName("pluginKinds orders punctuation for maximal munch")
    void ordersPluginKinds() {
        assertEquals(List.of("**", "+", "-", "*", "(", ")"), KindSnippets.pluginKinds());
    }

    @Test
    @DisplayName("kindSet contains the declared multiplication kind")
    void containsDeclaredKind() {
        assertTrue(KindSnippets.kindSet());
    }

    @Test
    @DisplayName("keywordLookup returns the declared let keyword")
    void findsKeyword() {
        assertEquals("LET", KindSnippets.keywordLookup().toString());
    }
}
