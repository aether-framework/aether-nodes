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

import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;

/**
 * Verifies the compiled token-directive documentation snippets.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class TokenDirectiveSnippetsTest {

    @Test
    @DisplayName("the directive kit includes definitions and selects integer conditions")
    void runsDirectiveKit() {
        assertEquals("new_api ( ) ;", TokenDirectiveSnippets.runDirectiveKit());
    }

    @Test
    @DisplayName("the integer evaluator example configures every C-like operator")
    void configuresIntegerEvaluator() {
        assertEquals(24, TokenDirectiveSnippets.integerConditionEvaluator().kinds().operators().size());
    }

    @Test
    @DisplayName("the custom token directive expands its argument before emitting text")
    void runsDirectiveHandler() {
        assertAll(
                () -> assertNotNull(TokenDirectiveSnippets.tokenDirectiveHandler()),
                () -> assertEquals("9", TokenDirectiveSnippets.runDirectiveHandler()));
    }
}
