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

package de.splatgames.aether.nodes.driver.output;

import de.splatgames.aether.nodes.diagnostic.DiagnosticList;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies cleanup-report defensive copies and null contracts.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class CleanupReportTest {

    @Test
    @DisplayName("construction copies removed paths")
    void copiesRemovedPaths() {
        final OutputPath path = OutputPath.of("a");
        final List<OutputPath> removed = new ArrayList<>(List.of(path));
        final CleanupReport report = new CleanupReport(removed, DiagnosticList.empty());
        removed.clear();
        assertThat(report.removed()).containsExactly(path);
    }

    @Test
    @DisplayName("construction rejects null components")
    void rejectsNulls() {
        assertAll(
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> new CleanupReport(null, DiagnosticList.empty()))
                        .withMessage("removed"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> new CleanupReport(List.of(), null))
                        .withMessage("problems"));
    }
}
