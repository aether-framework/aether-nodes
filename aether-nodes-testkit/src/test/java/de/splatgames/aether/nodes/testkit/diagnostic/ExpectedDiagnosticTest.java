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

package de.splatgames.aether.nodes.testkit.diagnostic;

import de.splatgames.aether.nodes.diagnostic.Severity;
import de.splatgames.aether.nodes.source.SourceId;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Verifies conversion from public parsed expectations to matcher values.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class ExpectedDiagnosticTest {

    @Test
    @DisplayName("converts exact parent and anywhere child with deterministic locations")
    void convertsParentAndChild() {
        final DiagnosticExpectation child = new DiagnosticExpectation(
                Severity.INFO, null, "note", DiagnosticExpectation.Marker.ANYWHERE,
                0, 0, 0, 0, List.of());
        final DiagnosticExpectation parent = new DiagnosticExpectation(
                Severity.ERROR, "AN0200", "failure", DiagnosticExpectation.Marker.CARETS,
                2, 3, 2, 5, List.of(child));

        final ExpectedDiagnostic converted = ExpectedDiagnostic.fromParsed(
                parent, List.of(SourceId.of(4)), "/main");

        assertThat(converted.location()).isInstanceOf(LocationRule.AtLine.class);
        assertThat(converted.locationText()).isEqualTo("/main:2:3-2:5");
        assertThat(converted.children()).singleElement().satisfies(value -> {
            assertThat(value.location()).isInstanceOf(LocationRule.AnyLocation.class);
            assertThat(value.locationText()).isEqualTo("<none>");
        });
    }
}
