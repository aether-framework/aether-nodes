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

import java.util.List;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * Verifies exact results documented by the compiled reporting snippets.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class ReportingSnippetsTest {

    @Test
    @DisplayName("collectErrors retains one error and vouches for its proof")
    void collectErrorsRetainsAndVouches() {
        assertEquals("1:true", ReportingSnippets.collectErrors());
    }

    @Test
    @DisplayName("decoratedError auto-emits and returns a valid proof")
    void decoratedErrorAutoEmits() {
        assertEquals(true, ReportingSnippets.decoratedError());
    }

    @Test
    @DisplayName("codedPoison carries a valid proof in a typed result")
    void codedPoisonCarriesProof() {
        assertEquals(true, ReportingSnippets.codedPoison());
    }

    @Test
    @DisplayName("policyPreset customizes the command-line defaults")
    void policyPresetCustomizesDefaults() {
        assertEquals("20:true", ReportingSnippets.policyPreset());
    }

    @Test
    @DisplayName("lintSuppression drops only the warning at the selected anchor")
    void lintSuppressionDropsSelectedAnchor() {
        final var diagnostics = ReportingSnippets.lintSuppression();
        assertEquals(1, diagnostics.size());
        assertEquals("#0:5..6", diagnostics.get(0).anchorSpan().toString());
    }

    @Test
    @DisplayName("speculativeParse vouches only for the committed branch")
    void speculativeParseTracksCommit() {
        assertEquals(false, ReportingSnippets.speculativeParse(false));
        assertEquals(true, ReportingSnippets.speculativeParse(true));
    }

    @Test
    @DisplayName("forkAndJoin follows explicit join order")
    void forkAndJoinUsesJoinOrder() {
        assertEquals(List.of("second worker failed", "first worker failed"), ReportingSnippets.forkAndJoin());
    }

    @Test
    @DisplayName("streamingSink receives output without retained diagnostics")
    void streamingSinkReceivesOutput() {
        assertEquals(List.of("missing input"), ReportingSnippets.streamingSink());
    }
}
