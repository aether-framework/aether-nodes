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
 * Verifies exact results documented by the compiled expansion snippets.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@DisplayName("Expansion snippets")
class ExpansionSnippetsTest {

    @Test
    @DisplayName("recordExpansion records copied text between synthesized delimiters")
    void recordsExpansion() {
        assertEquals("[name]", ExpansionSnippets.recordExpansion());
    }

    @Test
    @DisplayName("scratchSpelling retains the synthesized spelling")
    void retainsScratchSpelling() {
        assertEquals("joined", ExpansionSnippets.scratchSpelling());
    }

    @Test
    @DisplayName("both location examples map argument and definition text identically")
    void locatesThroughExpansion() {
        final String expected = "#0:2..3 #0:0..4 true";
        assertEquals(expected, ExpansionSnippets.locateThroughExpansion());
        assertEquals(expected, ExpansionSnippets.locateExpandedName());
    }

    @Test
    @DisplayName("presumedPosition applies the configured virtual line")
    void appliesPresumedPosition() {
        assertEquals("virtual.cfg:102:1", ExpansionSnippets.presumedPosition());
    }
}
