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

package de.splatgames.aether.nodes.benchmarks.report;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies the smallest SARIF benchmark configuration and its fixed workload shape.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class SarifLogWriterBenchmarkTest {

    @Test
    @DisplayName("snippets-disabled workload writes one compact log with ten thousand results")
    void writesSmallestConfiguration() {
        final SarifLogWriterBenchmark benchmark = new SarifLogWriterBenchmark();
        benchmark.snippets = false;
        benchmark.setUp();

        final String output = benchmark.write();

        assertAll(
                () -> assertThat(output.lines().count()).isEqualTo(1L),
                () -> assertThat(output).startsWith(
                        "{\"$schema\":\"https://docs.oasis-open.org/sarif/sarif/v2.1.0/errata01/"
                                + "os/schemas/sarif-schema-2.1.0.json\",\"version\":\"2.1.0\","
                                + "\"runs\":[{\"tool\":{\"driver\":{\"name\":\"report-benchmark\""),
                () -> assertThat(output.split("\"ruleId\":", -1)).hasSize(10_001),
                () -> assertThat(output).doesNotContain("\"snippet\""),
                () -> assertThat(output).endsWith("\n"));
    }
}
