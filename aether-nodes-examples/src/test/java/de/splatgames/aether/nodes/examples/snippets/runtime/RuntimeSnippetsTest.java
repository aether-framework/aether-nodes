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
 * Verifies the literal outcomes of runtime JavaDoc snippets.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class RuntimeSnippetsTest {

    @Test
    @DisplayName("runtime snippets produce their documented literal results")
    void producesDocumentedResults() {
        assertAll(
                () -> assertEquals("STEPS after 1000 steps", RuntimeSnippets.stepLimit()),
                () -> assertEquals("AN0651 with 4 frames", RuntimeSnippets.guestCalls()),
                () -> assertEquals("true STEPS", RuntimeSnippets.sharedBudget()),
                () -> assertEquals("hello guest, granted 1", RuntimeSnippets.grantCapability()),
                () -> assertEquals("Greeter denied", RuntimeSnippets.capabilityDenied()),
                () -> assertEquals("value 42 after 1 step", RuntimeSnippets.evaluationsRun(false)),
                () -> assertEquals("aborted STEPS after 1 step", RuntimeSnippets.evaluationsRun(true)),
                () -> assertEquals("value 7", RuntimeSnippets.evaluatorPool(false)),
                () -> assertEquals("[AN0650]", RuntimeSnippets.evaluatorPool(true)));
    }
}
