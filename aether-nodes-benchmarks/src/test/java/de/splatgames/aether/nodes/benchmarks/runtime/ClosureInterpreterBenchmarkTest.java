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

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies that all closure-interpreter benchmark variants preserve literal workload results.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class ClosureInterpreterBenchmarkTest {

    @Test
    @DisplayName("typed, boxed and environment variants preserve loop and Fibonacci results")
    void preservesWorkResults() {
        final ClosureInterpreterBenchmark benchmark = new ClosureInterpreterBenchmark();
        benchmark.setUp();

        assertAll(
                () -> assertThat(benchmark.loopTyped()).isEqualTo(4_999_950_000L),
                () -> assertThat(benchmark.loopBoxed()).isEqualTo(4_999_950_000L),
                () -> assertThat(benchmark.loopEnvironment()).isEqualTo(4_999_950_000L),
                () -> assertThat(benchmark.fibTyped()).isEqualTo(6_765L),
                () -> assertThat(benchmark.fibBoxed()).isEqualTo(6_765L),
                () -> assertThat(benchmark.fibEnvironment()).isEqualTo(6_765L));
    }
}
