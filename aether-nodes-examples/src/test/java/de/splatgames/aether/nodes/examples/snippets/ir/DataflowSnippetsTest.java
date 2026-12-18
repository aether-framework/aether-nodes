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
 * Verifies the literal outcomes claimed by compiled dataflow snippets.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class DataflowSnippetsTest {

    @Test
    @DisplayName("dataflow snippets produce their documented values")
    void snippetsProduceDocumentedValues() {
        assertAll(
                () -> assertEquals(
                        "DenseBits[cardinality=2, bits={3, 5}]",
                        DataflowSnippets.denseBits()),
                () -> assertEquals(1, DataflowSnippets.dataflowLiveness()),
                () -> assertEquals(42, DataflowSnippets.dataflowConstants()),
                () -> assertTrue(DataflowSnippets.dataflowNotConverged()));
    }
}
