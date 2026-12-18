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

package de.splatgames.aether.nodes.benchmarks.syntax;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies pinned editor-shaped lookup sums over the shared small tree.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class TokenAtOffsetBenchmarkTest {

    @Test
    @DisplayName("token and covering-element lookups retain their pinned offset sum")
    void locatesPreparedOffsets() {
        final TokenAtOffsetBenchmark benchmark = new TokenAtOffsetBenchmark();
        benchmark.sourceChars = 4096;
        benchmark.setUp();

        assertAll(
                () -> assertThat(benchmark.tokenAtOffset()).isEqualTo(2_050_636L),
                () -> assertThat(benchmark.coveringElement()).isEqualTo(2_050_636L));
    }
}
