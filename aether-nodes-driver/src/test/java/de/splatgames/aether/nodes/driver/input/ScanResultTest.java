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

package de.splatgames.aether.nodes.driver.input;

import de.splatgames.aether.nodes.diagnostic.Diagnostic;
import de.splatgames.aether.nodes.diagnostic.DiagnosticList;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies scan-result defensive copies and error classification.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class ScanResultTest {

    @Test
    @DisplayName("construction copies roots and units")
    void copiesLists() {
        final SourceRoot root = new SourceRoot("r", Path.of("src"), List.of(), List.of());
        final ScannedUnit unit = new ScannedUnit(new UnitId("r", "a"), Path.of("src/a"));
        final List<SourceRoot> roots = new ArrayList<>(List.of(root));
        final List<ScannedUnit> units = new ArrayList<>(List.of(unit));
        final ScanResult result = new ScanResult(roots, units, DiagnosticList.empty());
        roots.clear();
        units.clear();
        assertAll(
                () -> assertThat(result.roots()).containsExactly(root),
                () -> assertThat(result.units()).containsExactly(unit),
                () -> assertThat(result.hasErrors()).isFalse());
    }

    @Test
    @DisplayName("hasErrors follows error diagnostics")
    void reportsErrors() {
        final Diagnostic problem = Objects.requireNonNull(Glob.compile("").problem(), "problem");
        final ScanResult result = new ScanResult(List.of(), List.of(), DiagnosticList.of(List.of(problem)));
        assertThat(result.hasErrors()).isTrue();
    }

    @Test
    @DisplayName("construction rejects null components")
    void rejectsNulls() {
        assertAll(
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> new ScanResult(null, List.of(), DiagnosticList.empty()))
                        .withMessage("roots"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> new ScanResult(List.of(), null, DiagnosticList.empty()))
                        .withMessage("units"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> new ScanResult(List.of(), List.of(), null))
                        .withMessage("diagnostics"));
    }
}
