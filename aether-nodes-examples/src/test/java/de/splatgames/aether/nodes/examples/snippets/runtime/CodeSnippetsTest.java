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

package de.splatgames.aether.nodes.examples.snippets.runtime;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * Verifies the literal outcomes of typed-code JavaDoc snippets.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class CodeSnippetsTest {

    @Test
    @DisplayName("typed-code snippets produce their documented literal results")
    void producesDocumentedResults() {
        assertAll(
                () -> assertEquals("NORMAL i=10 steps=11", CodeSnippets.codesCountingLoop()),
                () -> assertEquals("49 depth=0 steps=1", CodeSnippets.codesCallAndReturn()),
                () -> assertEquals("NORMAL outer=1", CodeSnippets.codesLabelledBreak()),
                () -> assertEquals("500500 after 1000 steps", CodeSnippets.trampolineSumDown()));
    }
}
