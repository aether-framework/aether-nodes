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

package de.splatgames.aether.nodes.examples.snippets.query;

import de.splatgames.aether.nodes.testkit.Golden;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

import java.io.IOException;
import java.nio.file.Path;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Verifies deterministic return values from all compiled incremental-query snippets.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@Timeout(value = 120, unit = TimeUnit.SECONDS, threadMode = Timeout.ThreadMode.SEPARATE_THREAD)
class IncrementalSnippetsTest {

    @Test
    @DisplayName("incremental query snippets return their documented values")
    void snippetsReturnDocumentedValues() throws IOException {
        assertAll(
                () -> assertEquals(3, IncrementalSnippets.incrementalEngine()),
                () -> assertEquals(7, IncrementalSnippets.incrementalConcurrent()),
                () -> assertEquals(1L, IncrementalSnippets.incrementalBackdating()),
                () -> assertEquals(2L, IncrementalSnippets.incrementalDurability()),
                () -> assertEquals("none", IncrementalSnippets.incrementalCancellation()),
                () -> assertTrue(IncrementalSnippets.incrementalTryUpdate()),
                () -> assertEquals(6, IncrementalSnippets.incrementalLoader()),
                () -> assertEquals(1L, IncrementalSnippets.incrementalMemory()));
        final String graph = IncrementalSnippets.incrementalDumpGraph();
        Golden.assertMatches(
                Path.of("src/test/resources/examples/snippets/query/dump-graph.dot"), graph);
        assertTrue(graph.endsWith("\n"));
    }
}
