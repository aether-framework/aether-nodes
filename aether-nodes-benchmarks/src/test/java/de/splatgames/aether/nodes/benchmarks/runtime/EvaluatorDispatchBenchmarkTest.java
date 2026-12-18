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

package de.splatgames.aether.nodes.benchmarks.runtime;

import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies literal direct and dispatched values for both benchmark modes.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class EvaluatorDispatchBenchmarkTest {

    @ParameterizedTest(name = "mode {0}")
    @ValueSource(strings = {"pool", "callerThread"})
    @Timeout(60)
    @DisplayName("direct and evaluator paths charge exactly one hundred steps")
    void returnsLiteralStepCounts(@NotNull final String mode) {
        final EvaluatorDispatchBenchmark benchmark = new EvaluatorDispatchBenchmark();
        benchmark.mode = mode;
        benchmark.setUp();
        try {
            assertAll(
                    () -> assertThat(benchmark.direct()).isEqualTo(100L),
                    () -> assertThat(benchmark.run()).isEqualTo(100L));
        } finally {
            benchmark.tearDown();
        }
    }
}
