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

package de.splatgames.aether.nodes.driver.report;

import de.splatgames.aether.nodes.diagnostic.DiagnosticList;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.HashSet;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies JSON Lines read-result value semantics and exactness.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class JsonLinesReadResultTest {

    @Test
    @DisplayName("accessors expose every count and exactness ignores only skipped records")
    void exposesCountsAndExactness() {
        final JsonLinesReadResult exactWithSkipped = new JsonLinesReadResult(
                DiagnosticList.empty(), 0, 0, 0, 7, 0);
        final JsonLinesReadResult inexact = new JsonLinesReadResult(
                DiagnosticList.empty(), 1, 2, 3, 4, 5);

        assertAll(
                () -> assertThat(exactWithSkipped.isExact()).isTrue(),
                () -> assertThat(exactWithSkipped.skippedRecords()).isEqualTo(7),
                () -> assertThat(inexact.diagnostics()).isEqualTo(DiagnosticList.empty()),
                () -> assertThat(inexact.droppedDiagnostics()).isEqualTo(1),
                () -> assertThat(inexact.droppedLocations()).isEqualTo(2),
                () -> assertThat(inexact.malformedRecords()).isEqualTo(3),
                () -> assertThat(inexact.skippedRecords()).isEqualTo(4),
                () -> assertThat(inexact.adHocCodes()).isEqualTo(5),
                () -> assertThat(inexact.isExact()).isFalse());
    }

    @Test
    @DisplayName("equality and hashing cover diagnostics and every count")
    void comparesAndHashesAllState() {
        final JsonLinesReadResult first = new JsonLinesReadResult(DiagnosticList.empty(), 1, 2, 3, 4, 5);
        final JsonLinesReadResult equal = new JsonLinesReadResult(DiagnosticList.empty(), 1, 2, 3, 4, 5);
        final JsonLinesReadResult different = new JsonLinesReadResult(DiagnosticList.empty(), 1, 2, 3, 4, 6);

        assertAll(
                () -> assertThat(first).isEqualTo(equal),
                () -> assertThat(first.hashCode()).isEqualTo(29_615_266),
                () -> assertThat(equal.hashCode()).isEqualTo(first.hashCode()),
                () -> assertThat(first).isNotEqualTo(different),
                () -> assertThat(first).isNotEqualTo(null),
                () -> assertThat(first).isNotEqualTo("result"));
    }

    @Test
    @DisplayName("results differing in only one counter hash apart")
    void distributesCounterHashes() {
        final Set<Integer> hashes = new HashSet<>();
        hashes.add(new JsonLinesReadResult(DiagnosticList.empty(), 0, 0, 0, 0, 0).hashCode());
        hashes.add(new JsonLinesReadResult(DiagnosticList.empty(), 1, 0, 0, 0, 0).hashCode());
        hashes.add(new JsonLinesReadResult(DiagnosticList.empty(), 0, 1, 0, 0, 0).hashCode());
        hashes.add(new JsonLinesReadResult(DiagnosticList.empty(), 0, 0, 1, 0, 0).hashCode());
        hashes.add(new JsonLinesReadResult(DiagnosticList.empty(), 0, 0, 0, 1, 0).hashCode());
        hashes.add(new JsonLinesReadResult(DiagnosticList.empty(), 0, 0, 0, 0, 1).hashCode());

        assertThat(hashes).hasSize(6);
    }

    @Test
    @DisplayName("toString is bounded to counts and omits diagnostic content")
    void rendersBoundedCounts() {
        final JsonLinesReadResult result = new JsonLinesReadResult(DiagnosticList.empty(), 1, 2, 3, 4, 5);

        assertThat(result.toString()).isEqualTo("JsonLinesReadResult[diagnostics=0, droppedDiagnostics=1, "
                + "droppedLocations=2, malformedRecords=3, skippedRecords=4, adHocCodes=5]");
    }

    @Test
    @DisplayName("construction rejects null diagnostics and negative counters")
    void validatesConstruction() {
        assertAll(
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> new JsonLinesReadResult(null, 0, 0, 0, 0, 0))
                        .withMessage("diagnostics"),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> new JsonLinesReadResult(DiagnosticList.empty(), -1, 0, 0, 0, 0))
                        .withMessageContaining("droppedDiagnostics"),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> new JsonLinesReadResult(DiagnosticList.empty(), 0, -1, 0, 0, 0))
                        .withMessageContaining("droppedLocations"),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> new JsonLinesReadResult(DiagnosticList.empty(), 0, 0, -1, 0, 0))
                        .withMessageContaining("malformedRecords"),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> new JsonLinesReadResult(DiagnosticList.empty(), 0, 0, 0, -1, 0))
                        .withMessageContaining("skippedRecords"),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> new JsonLinesReadResult(DiagnosticList.empty(), 0, 0, 0, 0, -1))
                        .withMessageContaining("adHocCodes"));
    }
}
