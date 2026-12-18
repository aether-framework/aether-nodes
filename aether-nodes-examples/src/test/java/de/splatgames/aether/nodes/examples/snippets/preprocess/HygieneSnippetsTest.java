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

import de.splatgames.aether.nodes.examples.minic.MiniCFrontEnd;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

/**
 * Verifies every compiled hygiene snippet.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class HygieneSnippetsTest {

    @Test
    @DisplayName("context derivation marks definitions and passes arguments")
    void derivesContextsFromSegmentRoles() {
        final String expected = "[Mark[expansion=#2, transparency=SEMI_OPAQUE]] true";
        assertEquals(expected, HygieneSnippets.hygieneTableContextOf());
        assertEquals(expected, HygieneSnippets.hygieneContextOf());
    }

    @Test
    @DisplayName("mixed-site policy keeps local marks and drops them for items")
    void normalizesMixedSiteNamespaces() {
        assertEquals("true true", HygieneSnippets.hygienePolicyMixedSite());
        assertEquals("true true", HygieneSnippets.hygieneMixedSite());
    }

    @Test
    @DisplayName("MiniC hygiene resolves copied caller and macro-local names differently")
    void resolvesMiniCMacroNames() {
        assertEquals(4, HygieneSnippets.miniCHygienicResolution(MiniCFrontEnd.hygienic()));
        assertEquals(37, HygieneSnippets.miniCHygienicResolution(MiniCFrontEnd.c()));
    }

    @Test
    @DisplayName("MiniC hygiene resolution rejects a null front end")
    @SuppressWarnings("NullAway")
    void miniCHygieneRejectsNullFrontEnd() {
        final NullPointerException error = assertThrows(
                NullPointerException.class, () -> HygieneSnippets.miniCHygienicResolution(null));
        assertEquals("frontEnd", error.getMessage());
    }
}
