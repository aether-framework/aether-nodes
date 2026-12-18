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

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * Verifies every compiled preprocessing IDE snippet.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class IdeSnippetsTest {

    @Test
    @DisplayName("navigator maps editable arguments and navigable macro bodies")
    void mapsExpansionProvenance() {
        final String expected = "#0:26..27 #0:13..14 Allowed[edits=[#0:20..21, #0:26..27]]";
        assertEquals(expected, IdeSnippets.expansionNavigator());
        assertEquals(expected, IdeSnippets.navigateExpansion());
    }

    @Test
    @DisplayName("sealed rename results support an exhaustive rejection switch")
    void switchesOverRenameFeasibility() {
        assertEquals(
                "cannot rename: IN_DEFINITION_BODY of f",
                IdeSnippets.renameFeasibilitySwitch());
    }
}
