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

package de.splatgames.aether.nodes.examples.snippets.analysis;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * Verifies every compiled scope-graph policy snippet.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class AnalysisGraphSnippetsTest {

    @Test
    @DisplayName("scope-graph policy snippets produce their documented literal results")
    void snippetsProduceDocumentedResults() {
        assertAll(
                () -> assertEquals("3 true false", AnalysisGraphSnippets.analysisPathPolicy()),
                () -> assertEquals("4 1 3", AnalysisGraphSnippets.analysisLabelOrder()),
                () -> assertEquals("max PARENT", AnalysisGraphSnippets.analysisScopeGraph()),
                () -> assertEquals("parseConfig", AnalysisGraphSnippets.scopeGraphImport()),
                () -> assertEquals(
                        "2 true ScopeId[index=1] found", AnalysisGraphSnippets.analysisDeferredEdges()),
                () -> assertEquals("AN0524 1", AnalysisGraphSnippets.analysisScopeGraphDiagnostics()));
    }
}
