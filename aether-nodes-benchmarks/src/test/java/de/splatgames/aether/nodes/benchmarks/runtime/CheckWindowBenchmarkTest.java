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
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies that check-window benchmark variants preserve their work results.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class CheckWindowBenchmarkTest {

    @ParameterizedTest(name = "window {0}")
    @ValueSource(ints = {1, 4096})
    @DisplayName("loop and Fibonacci variants preserve literal results")
    void preservesWork(final int window) {
        final CheckWindowBenchmark benchmark = new CheckWindowBenchmark();
        benchmark.checkWindow = window;
        benchmark.setUp();

        assertAll(
                () -> assertThat(benchmark.loopBare()).isEqualTo(523_776L),
                () -> assertThat(benchmark.loopStep()).isEqualTo(523_776L),
                () -> assertThat(benchmark.fibBare()).isEqualTo(6_765L),
                () -> assertThat(benchmark.fibCalls()).isEqualTo(6_765L));
    }
}
