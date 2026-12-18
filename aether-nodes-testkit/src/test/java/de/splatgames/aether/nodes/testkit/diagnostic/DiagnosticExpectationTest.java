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
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Verifies diagnostic expectation value contracts.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class DiagnosticExpectationTest {

    @Test
    @DisplayName("accepts every valid marker shape")
    void acceptsEveryValidMarkerShape() {
        final List<DiagnosticExpectation> values = List.of(
                expectation(DiagnosticExpectation.Marker.ANYWHERE, 0, 0, 0, 0),
                expectation(DiagnosticExpectation.Marker.LINE, 2, 0, 0, 0),
                expectation(DiagnosticExpectation.Marker.EMPTY, 2, 3, 2, 3),
                expectation(DiagnosticExpectation.Marker.CARETS, 2, 3, 2, 4),
                expectation(DiagnosticExpectation.Marker.EXPLICIT, 2, 3, 4, 1));

        assertThat(values).hasSize(5).allSatisfy(value -> assertThat(value.hasLocation())
                .isEqualTo(value.marker() != DiagnosticExpectation.Marker.ANYWHERE));
    }

    @Test
    @DisplayName("rejects marker shapes that violate their coordinate contract")
    void rejectsInvalidMarkerShapes() {
        assertThatIllegalArgumentException().isThrownBy(() ->
                expectation(DiagnosticExpectation.Marker.ANYWHERE, 1, 0, 0, 0)).withMessageContaining("ANYWHERE");
        assertThatIllegalArgumentException().isThrownBy(() ->
                expectation(DiagnosticExpectation.Marker.LINE, 1, 1, 0, 0)).withMessageContaining("LINE");
        assertThatIllegalArgumentException().isThrownBy(() ->
                expectation(DiagnosticExpectation.Marker.EMPTY, 1, 1, 1, 2)).withMessageContaining("EMPTY");
        assertThatIllegalArgumentException().isThrownBy(() ->
                expectation(DiagnosticExpectation.Marker.CARETS, 1, 1, 1, 1)).withMessageContaining("CARETS");
        assertThatIllegalArgumentException().isThrownBy(() ->
                expectation(DiagnosticExpectation.Marker.EXPLICIT, 2, 3, 1, 4)).withMessageContaining("EXPLICIT");
    }

    @Test
    @DisplayName("copies and freezes child expectations")
    void copiesAndFreezesChildren() {
        final List<DiagnosticExpectation> children = new ArrayList<>();
        final DiagnosticExpectation value = new DiagnosticExpectation(
                Severity.ERROR, null, "message", DiagnosticExpectation.Marker.LINE,
                1, 0, 0, 0, children);
        children.add(expectation(DiagnosticExpectation.Marker.ANYWHERE, 0, 0, 0, 0));

        assertThat(value.children()).isEmpty();
        assertThatThrownBy(() -> value.children().add(
                expectation(DiagnosticExpectation.Marker.ANYWHERE, 0, 0, 0, 0)))
                .isInstanceOf(UnsupportedOperationException.class);
    }

    @Test
    @DisplayName("rejects null required components and null children")
    @SuppressWarnings("DataFlowIssue")
    void rejectsNulls() {
        assertThatNullPointerException().isThrownBy(() -> new DiagnosticExpectation(
                null, null, "x", DiagnosticExpectation.Marker.ANYWHERE, 0, 0, 0, 0, List.of()))
                .withMessage("severity");
        assertThatNullPointerException().isThrownBy(() -> new DiagnosticExpectation(
                Severity.ERROR, null, null, DiagnosticExpectation.Marker.ANYWHERE, 0, 0, 0, 0, List.of()))
                .withMessage("messageSubstring");
        final List<DiagnosticExpectation> children = new ArrayList<>();
        children.add(null);
        assertThatNullPointerException().isThrownBy(() -> new DiagnosticExpectation(
                Severity.ERROR, null, "x", DiagnosticExpectation.Marker.ANYWHERE,
                0, 0, 0, 0, children));
    }

    @Test
    @DisplayName("renders exact bounded report lines")
    void rendersReportLines() {
        final DiagnosticExpectation coded = new DiagnosticExpectation(
                Severity.ERROR, "PK0001", "expected an integer", DiagnosticExpectation.Marker.CARETS,
                1, 8, 1, 14, List.of());
        final DiagnosticExpectation anywhere = new DiagnosticExpectation(
                Severity.WARNING, null, "x", DiagnosticExpectation.Marker.ANYWHERE,
                0, 0, 0, 0, List.of());
        final DiagnosticExpectation line = new DiagnosticExpectation(
                Severity.INFO, null, "x", DiagnosticExpectation.Marker.LINE,
                3, 0, 0, 0, List.of());

        assertThat(coded).hasToString("1:8-1:14 error[PK0001] \"expected an integer\"");
        assertThat(anywhere).hasToString("<none> warning \"x\"");
        assertThat(line).hasToString("3:* info \"x\"");
    }

    @Test
    @DisplayName("hashes changing end columns across the record")
    void hashesChangingEndColumns() {
        final Set<Integer> hashes = new HashSet<>();
        for (int column = 2; column < 1_002; column++) {
            hashes.add(expectation(DiagnosticExpectation.Marker.CARETS, 1, 1, 1, column).hashCode());
        }

        assertThat(hashes).hasSizeGreaterThanOrEqualTo(990);
    }

    @NotNull
    private static DiagnosticExpectation expectation(@NotNull final DiagnosticExpectation.Marker marker,
                                                     final int line, final int startColumn,
                                                     final int endLine, final int endColumn) {
        return new DiagnosticExpectation(Severity.ERROR, null, "x", marker,
                line, startColumn, endLine, endColumn, List.of());
    }
}
