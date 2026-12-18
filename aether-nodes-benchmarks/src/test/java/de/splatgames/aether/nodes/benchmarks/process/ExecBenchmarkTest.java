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

package de.splatgames.aether.nodes.benchmarks.process;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies bounded single and concurrent process benchmark paths.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class ExecBenchmarkTest {

    @Test
    @Timeout(value = 60, unit = TimeUnit.SECONDS)
    @DisplayName("process benchmarks consume exact child output counts")
    void capturesExactOutput() {
        final ExecBenchmark benchmark = new ExecBenchmark(2);
        benchmark.outputBytes = 1_024;
        assertAll(
                () -> assertThat(benchmark.spawnAndCapture()).isEqualTo(1_024L),
                () -> assertThat(benchmark.concurrentSpawns()).isEqualTo(2_048L));
    }
}
