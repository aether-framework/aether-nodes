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
 * Executes every type-analysis snippet and every exhaustive-switch branch.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class AnalysisTypeSnippetsTest {

    @Test
    @DisplayName("the type structure snippet resolves an inferred list element")
    void runsTypeStructureSnippet() {
        assertEquals("List<Int>", AnalysisTypeSnippets.analysisTypeStructure());
    }

    @Test
    @DisplayName("the unifier snippet reaches all four frozen result variants")
    void runsEveryUnifierResultBranch() {
        assertAll(
                () -> assertEquals("unified", AnalysisTypeSnippets.analysisUnifier("unified")),
                () -> assertEquals("Int != Bool", AnalysisTypeSnippets.analysisUnifier("mismatch")),
                () -> assertEquals("infinite ?0", AnalysisTypeSnippets.analysisUnifier("infinite")),
                () -> assertEquals("limit 1", AnalysisTypeSnippets.analysisUnifier("tooLarge")));
    }

    @Test
    @DisplayName("the table snapshot snippet distinguishes probe and commit")
    void runsTableSnapshotSnippet() {
        assertEquals("probe/commit", AnalysisTypeSnippets.analysisTableSnapshots());
    }

    @Test
    @DisplayName("the expectation snippet reaches inference and checking modes")
    void runsExpectationSnippet() {
        assertAll(
                () -> assertEquals("infer", AnalysisTypeSnippets.analysisExpectation(false)),
                () -> assertEquals("check Int", AnalysisTypeSnippets.analysisExpectation(true)));
    }

    @Test
    @DisplayName("the diagnostic snippet emits the mismatch code")
    void runsUnifyDiagnosticSnippet() {
        assertEquals("AN0540", AnalysisTypeSnippets.analysisUnifyDiagnostics());
    }

    @Test
    @DisplayName("the flat lattice snippet joins upward and meets downward")
    void runsFlatLatticeSnippet() {
        assertEquals("top/bottom", AnalysisTypeSnippets.analysisFlatLattice());
    }

    @Test
    @DisplayName("the collection lattice snippet preserves operand key order")
    void runsCollectionLatticeSnippet() {
        assertEquals("bac/xy", AnalysisTypeSnippets.analysisLattices());
    }
}
