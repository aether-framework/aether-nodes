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

import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * Verifies deterministic return values from all compiled query snippets.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class QuerySnippetsTest {

    @Test
    @DisplayName("query snippets return their documented values")
    void snippetsReturnDocumentedValues() {
        assertAll(
                () -> assertEquals(55, QuerySnippets.queryMemoization()),
                () -> assertEquals("answer = 42", QuerySnippets.queryInputs()),
                () -> assertEquals(10, QuerySnippets.queryForkAll()),
                () -> assertEquals(10, QuerySnippets.queryConcurrent()),
                () -> assertEquals(1, QuerySnippets.queryAccumulated()),
                () -> assertEquals("AN0510", QuerySnippets.queryCycleReport()),
                () -> assertEquals(Set.of("a", "b", "c"), QuerySnippets.queryFixpoint()),
                () -> assertEquals(0, QuerySnippets.queryFallback()));
    }
}
