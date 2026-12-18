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

package de.splatgames.aether.nodes.benchmarks.control;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies live uncancelled polling and idempotent benchmark teardown.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class CancellationBenchmarkTest {

    @Test
    @DisplayName("all measured token shapes remain uncancelled and teardown is idempotent")
    void pollsAndCloses() {
        final CancellationBenchmark benchmark = new CancellationBenchmark();
        benchmark.setUp();

        assertAll(
                () -> assertThat(benchmark.pollNone()).isZero(),
                () -> assertThat(benchmark.pollSingle()).isZero(),
                () -> assertThat(benchmark.pollAnyOfTwo()).isZero(),
                () -> assertThat(benchmark.pollAnyOfFour()).isZero());

        benchmark.tearDown();
        benchmark.tearDown();
    }
}
