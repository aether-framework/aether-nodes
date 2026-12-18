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

import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * Verifies deterministic return values from all compiled pipeline snippets.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class PipelineSnippetsTest {

    @Test
    @DisplayName("pipeline snippets return their documented values")
    void snippetsReturnDocumentedValues() {
        assertAll(
                () -> assertEquals(6, PipelineSnippets.pipelineRun()),
                () -> assertEquals("COMPLETED:[1, 3, 2]", PipelineSnippets.pipelineForEach()),
                () -> assertEquals("parse", PipelineSnippets.phaseDescriptor()),
                () -> assertEquals("COMPLETED:true", PipelineSnippets.pipelineContinue()),
                () -> assertEquals("source", PipelineSnippets.pipelineDump()),
                () -> assertEquals("parsed=42", PipelineSnippets.dumpAfterPhase()),
                () -> assertEquals("value=42", PipelineSnippets.pipelineFailure()));
    }
}
