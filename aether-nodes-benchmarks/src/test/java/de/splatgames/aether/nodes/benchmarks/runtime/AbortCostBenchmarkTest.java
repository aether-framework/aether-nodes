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
import org.junit.jupiter.params.provider.CsvSource;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies literal depth and frame counts returned by abort-cost benchmarks.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class AbortCostBenchmarkTest {

    @ParameterizedTest(name = "depth {0}")
    @CsvSource({"10, 11", "1000, 1001"})
    @DisplayName("baseline, abort and direct capture report the selected depth and root frame")
    void reportsDepthAndFrames(final int depth, final int frames) {
        final AbortCostBenchmark benchmark = new AbortCostBenchmark();
        benchmark.depth = depth;
        benchmark.setUp();

        assertAll(
                () -> assertThat(benchmark.baseline()).isEqualTo(depth),
                () -> assertThat(benchmark.abortAtDepth()).isEqualTo(frames),
                () -> assertThat(benchmark.captureAtDepth()).isEqualTo(frames));
    }
}
