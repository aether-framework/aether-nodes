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

package de.splatgames.aether.nodes.benchmarks.preprocess;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies the smallest hygiene benchmark workload in both policy modes.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class HygieneLookupBenchmarkTest {

    @Test
    @DisplayName("small warm and cold workloads count definition contexts in both policy modes")
    void runsSmallWorkloadInBothModes() {
        final HygieneLookupBenchmark benchmark = new HygieneLookupBenchmark();
        benchmark.expansions = 8;
        benchmark.policy = "NONE";
        benchmark.setUp();
        final long noneWarm = benchmark.lookup();
        final long noneCold = benchmark.contextOfCold();

        benchmark.policy = "MARKS";
        benchmark.setUp();
        final long marksWarm = benchmark.lookup();
        final long marksCold = benchmark.contextOfCold();

        assertAll(
                () -> assertThat(noneWarm).isZero(),
                () -> assertThat(noneCold).isEqualTo(8L),
                () -> assertThat(marksWarm).isEqualTo(8L),
                () -> assertThat(marksCold).isEqualTo(8L));
    }
}
