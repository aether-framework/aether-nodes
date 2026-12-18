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
 * Verifies the literal outcomes of the determinism JavaDoc snippets.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class DeterminismSnippetsTest {

    @Test
    @DisplayName("the overflow-policy snippet produces its documented literal result")
    void overflowPoliciesProduceDocumentedResult() {
        assertEquals("-2147483648 2147483647 integer overflow", DeterminismSnippets.overflowPolicies());
    }

    @Test
    @DisplayName("the charged-repeat snippet produces its documented literal result")
    void chargedRepeatProducesDocumentedResult() {
        assertEquals("ababab 6", DeterminismSnippets.chargedRepeat());
    }
}
