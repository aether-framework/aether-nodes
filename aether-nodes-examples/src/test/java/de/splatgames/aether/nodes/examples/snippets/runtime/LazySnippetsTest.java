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
 * Verifies the literal outcomes of the lazy-value JavaDoc snippets.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class LazySnippetsTest {

    @Test
    @DisplayName("the lazy-force snippet produces its documented literal result")
    void forceLazyValueProducesDocumentedResult() {
        assertEquals("42 42 1", LazySnippets.forceLazyValue());
    }

    @Test
    @DisplayName("the cycle-detection snippet produces its documented literal result")
    void cycleDetectionProducesDocumentedResult() {
        assertEquals("cyclic evaluation of loop 2", LazySnippets.detectThunkCycle());
    }
}
