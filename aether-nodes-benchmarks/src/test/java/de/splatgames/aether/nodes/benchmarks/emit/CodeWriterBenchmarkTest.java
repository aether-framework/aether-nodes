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

package de.splatgames.aether.nodes.benchmarks.emit;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Smoke-tests the mapped writer benchmark at a bounded unit-test size.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class CodeWriterBenchmarkTest {

    @Test
    @DisplayName("one thousand mapped tokens have stable write snapshot and export sizes")
    void smallShapeHasStableSizes() {
        final CodeWriterBenchmark benchmark = new CodeWriterBenchmark(1_000);
        benchmark.setUp();

        assertAll(
                () -> assertThat(benchmark.write()).isEqualTo(10_000),
                () -> assertThat(benchmark.snapshot()).isEqualTo(1_000),
                () -> assertThat(benchmark.exportV3()).isEqualTo(7_086));
    }
}
