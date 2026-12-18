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

package de.splatgames.aether.nodes.benchmarks.diagnostic;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies prepared benchmark shapes, policy selection and idempotent teardown.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class DiagnosticsEmitBenchmarkTest {

    @Test
    @DisplayName("default policy deduplicates half-duplicate shapes and teardown is idempotent")
    void measuresDefaultPolicy() {
        final DiagnosticsEmitBenchmark benchmark = new DiagnosticsEmitBenchmark();
        benchmark.policyName = "DEFAULT";
        benchmark.setUp();

        assertAll(
                () -> assertThat(benchmark.distinctOneLabel()).isEqualTo(256),
                () -> assertThat(benchmark.halfDuplicateOneLabel()).isEqualTo(128),
                () -> assertThat(benchmark.distinctEightLabels()).isEqualTo(256),
                () -> assertThat(benchmark.halfDuplicateEightLabels()).isEqualTo(128));

        benchmark.tearDown();
        benchmark.tearDown();
    }

    @Test
    @DisplayName("testing policy accepts all emissions in every measured shape")
    void measuresTestingPolicy() {
        final DiagnosticsEmitBenchmark benchmark = new DiagnosticsEmitBenchmark();
        benchmark.policyName = "TESTING";
        benchmark.setUp();

        assertAll(
                () -> assertThat(benchmark.distinctOneLabel()).isEqualTo(256),
                () -> assertThat(benchmark.halfDuplicateOneLabel()).isEqualTo(256),
                () -> assertThat(benchmark.distinctEightLabels()).isEqualTo(256),
                () -> assertThat(benchmark.halfDuplicateEightLabels()).isEqualTo(256));

        benchmark.tearDown();
    }
}
