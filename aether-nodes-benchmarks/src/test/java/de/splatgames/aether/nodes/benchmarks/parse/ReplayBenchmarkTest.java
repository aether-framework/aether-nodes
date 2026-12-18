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

package de.splatgames.aether.nodes.benchmarks.parse;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Smoke-tests counting, building and dumping replay benchmark destinations.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class ReplayBenchmarkTest {

    @Test
    @DisplayName("all replay destinations consume the complete prepared event stream")
    void benchmarkMethodsAgree() {
        final ReplayBenchmark benchmark = new ReplayBenchmark();
        benchmark.setUp();
        final int tokens = benchmark.replayCounting();
        final int values = benchmark.replayBuilding();
        final String dump = benchmark.dump();

        assertAll(
                () -> assertThat(tokens).isPositive(),
                () -> assertThat(values).isEqualTo(tokens + 1),
                () -> assertThat(dump).startsWith("ROOT@0.."),
                () -> assertThat(dump).endsWith("\n"),
                () -> assertThat(benchmark.events().size()).isEqualTo(tokens + 2));
    }
}
