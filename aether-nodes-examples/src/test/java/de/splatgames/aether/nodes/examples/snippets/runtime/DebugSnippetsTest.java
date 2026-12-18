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

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * Verifies the literal outcome of the execution-hook JavaDoc snippet.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class DebugSnippetsTest {

    @Test
    @DisplayName("the hook-event snippet produces its documented literal result")
    void recordHookEventsProducesDocumentedResult() {
        assertEquals(
                "statement 0 at depth 0, enter square, statement 20 at depth 1, exit square",
                DebugSnippets.recordHookEvents());
        assertEquals("enter square, exit square", DebugSnippets.recordCallHooks());
    }
}
