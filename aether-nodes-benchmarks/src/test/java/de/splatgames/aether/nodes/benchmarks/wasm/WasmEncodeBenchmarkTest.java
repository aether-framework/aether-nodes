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

import java.util.HexFormat;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Smoke-tests WebAssembly encoding at bounded function counts.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class WasmEncodeBenchmarkTest {

    @Test
    @Timeout(60)
    @DisplayName("sequential and parallel encoding produce the stable benchmark module")
    void encodingStrategiesProduceStableBytes() {
        final WasmEncodeBenchmark benchmark = new WasmEncodeBenchmark(100);
        benchmark.setUp();
        try {
            assertAll(
                    () -> assertThat(benchmark.buildSequential()).isEqualTo(4_735),
                    () -> assertThat(benchmark.buildDeferredParallel()).isEqualTo(4_735),
                    () -> assertThat(benchmark.parallelBytes()).containsExactly(benchmark.sequentialBytes()));
        } finally {
            benchmark.tearDown();
        }
    }

    @Test
    @Timeout(60)
    @DisplayName("two functions produce the byte-exact reference module")
    void twoFunctionsProduceReferenceBytes() {
        final byte[] expected = HexFormat.ofDelimiter(" ").parseHex(
                "00 61 73 6d 01 00 00 00 01 06 01 60 01 7f 01 7f 03 03 02 00 00 05 03 01 00 01 07 07 01 03 "
                        + "72 75 6e 00 01 0a 5b 02 2b 01 01 7f 02 40 03 40 20 00 45 0d 01 20 01 20 00 6a 21 01 "
                        + "20 00 41 01 6b 21 00 0c 00 0b 0b 41 00 20 01 36 02 00 41 00 28 02 00 0b 2d 01 01 7f "
                        + "02 40 03 40 20 00 45 0d 01 20 01 20 00 6a 21 01 20 00 41 01 6b 21 00 0c 00 0b 0b 41 "
                        + "00 20 01 36 02 00 41 00 28 02 00 10 00 0b");

        assertThat(new WasmEncodeBenchmark(2).sequentialBytes()).containsExactly(expected);
    }
}
