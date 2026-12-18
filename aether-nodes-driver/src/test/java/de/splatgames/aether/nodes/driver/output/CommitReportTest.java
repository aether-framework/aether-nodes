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
import de.splatgames.aether.nodes.driver.cache.Digest;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.TreeMap;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies commit-report copies, ordering, and success classification.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class CommitReportTest {

    @Test
    @DisplayName("construction copies path lists and digest maps")
    void copiesCollections() {
        final OutputPath path = OutputPath.of("a");
        final List<OutputPath> written = new ArrayList<>(List.of(path));
        final TreeMap<OutputPath, Digest> digests = new TreeMap<>();
        digests.put(path, Digest.of(new byte[]{1}));
        final CommitReport report = new CommitReport(written, List.of(), digests, DiagnosticList.empty());
        written.clear();
        digests.clear();
        assertAll(
                () -> assertThat(report.written()).containsExactly(path),
                () -> assertThat(report.digests()).containsOnlyKeys(path),
                () -> assertThat(report.isSuccess()).isTrue());
    }

    @Test
    @DisplayName("problems make a commit unsuccessful")
    void reportsProblems() {
        final DiagnosticList problems = DiagnosticList.of(List.of(OutputDiagnostics.unwritable("a", "denied")));
        final CommitReport report = new CommitReport(List.of(), List.of(), new TreeMap<>(), problems);
        assertThat(report.isSuccess()).isFalse();
    }

    @Test
    @DisplayName("construction rejects null components")
    void rejectsNulls() {
        assertAll(
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> new CommitReport(null, List.of(), new TreeMap<>(), DiagnosticList.empty()))
                        .withMessage("written"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> new CommitReport(List.of(), null, new TreeMap<>(), DiagnosticList.empty()))
                        .withMessage("unchanged"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> new CommitReport(List.of(), List.of(), null, DiagnosticList.empty()))
                        .withMessage("digests"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> new CommitReport(List.of(), List.of(), new TreeMap<>(), null))
                        .withMessage("problems"));
    }
}
