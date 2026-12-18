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

package de.splatgames.aether.nodes.examples.snippets.ir;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Verifies the values stated beside compiled structuring snippets.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class StructureSnippetsTest {

    @Test
    @DisplayName("snippet comments match the structuring values they return")
    void commentsMatchReturnedValues() {
        assertAll(
                () -> assertEquals(1, StructureSnippets.structureIfElse()),
                () -> assertEquals(3, StructureSnippets.structureWalk()),
                () -> assertTrue(StructureSnippets.structureIrreducible()),
                () -> assertEquals(
                        "[Move[target=%2, source=%0], Move[target=%0, source=%1], "
                                + "Move[target=%1, source=%2]]",
                        StructureSnippets.parallelMovesSwap()));
    }
}
