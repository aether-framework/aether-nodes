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

package de.splatgames.aether.nodes.examples.snippets.testkit;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

/**
 * Executes every property-testing snippet and pins its visible result.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class PropertySnippetsTest {

    @Test
    @DisplayName("beginner invariant snippet completes")
    void invariantsCheckCompletes() {
        assertDoesNotThrow(PropertySnippets::invariantsCheck);
    }

    @Test
    @DisplayName("fuzz body caps and checks arbitrary text")
    @SuppressWarnings("NullArgumentForNonNullParameter")
    void fuzzBodyCompletes() {
        assertDoesNotThrow(() -> PropertySnippets.fuzzOne("a + ?".repeat(1_000)));
        final NullPointerException failure = assertThrows(
                NullPointerException.class,
                () -> PropertySnippets.fuzzOne(null));
        assertEquals("input", failure.getMessage());
    }

    @Test
    @DisplayName("token sequence snippet completes")
    void tokenSequencesComplete() {
        assertDoesNotThrow(PropertySnippets::tokenSequences);
    }

    @Test
    @DisplayName("seeded edit snippet completes")
    void seededEditsComplete() {
        assertDoesNotThrow(PropertySnippets::seededEdits);
    }

    @Test
    @Timeout(60)
    @DisplayName("growth snippet accepts the parser")
    void cpuGrowthCompletes() {
        assertDoesNotThrow(PropertySnippets::cpuGrowth);
    }

    @Test
    @DisplayName("dictionary snippet returns sorted quoted fragments")
    void dictionaryMatches() {
        assertEquals("\"+\"\n\"=\"\n\"let\"\n", PropertySnippets.fuzzDictionary());
    }
}
