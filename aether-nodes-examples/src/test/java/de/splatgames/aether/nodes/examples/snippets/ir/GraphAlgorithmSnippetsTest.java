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

/**
 * Verifies the values stated beside compiled graph algorithm snippets.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class GraphAlgorithmSnippetsTest {

    @Test
    @DisplayName("snippet comments match the graph values they return")
    void commentsMatchReturnedValues() {
        assertAll(
                () -> assertEquals(7, GraphAlgorithmSnippets.directedGraph()),
                () -> assertEquals(6, GraphAlgorithmSnippets.dominatorTree()),
                () -> assertEquals(2, GraphAlgorithmSnippets.dominanceFrontier()),
                () -> assertEquals(6, GraphAlgorithmSnippets.loopNesting()),
                () -> assertEquals(4, GraphAlgorithmSnippets.sccOrder()),
                () -> assertEquals(6, GraphAlgorithmSnippets.graphOrder()));
    }
}
