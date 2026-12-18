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

package de.splatgames.aether.nodes.benchmarks.wasm;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Smoke-tests bounded WebAssembly decode and validation benchmark state.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class WasmDecodeValidateBenchmarkTest {

    @Test
    @Timeout(60)
    @DisplayName("decodes and validates the stable 100-function benchmark module")
    void decodesAndValidatesStableModule() {
        final WasmDecodeValidateBenchmark benchmark = new WasmDecodeValidateBenchmark(100);
        benchmark.setUp();

        assertAll(
                () -> assertThat(benchmark.moduleBytes()).hasSize(4_735),
                () -> assertThat(benchmark.decode()).isEqualTo(100),
                () -> assertThat(benchmark.validate()).isZero(),
                () -> assertThat(benchmark.decodeAndValidate()).isZero());
    }
}
