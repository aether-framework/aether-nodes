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
 * Verifies literal traversal counts for the shared small syntax tree.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class RedWalkBenchmarkTest {

    @Test
    @DisplayName("all specialized and generic traversals retain their pinned counts")
    void countsPreparedTree() {
        final RedWalkBenchmark benchmark = new RedWalkBenchmark();
        benchmark.sourceChars = 4096;
        benchmark.setUp();

        assertAll(
                () -> assertThat(benchmark.preorder()).isEqualTo(654),
                () -> assertThat(benchmark.preorderWithTokens()).isEqualTo(1634),
                () -> assertThat(benchmark.descendants()).isEqualTo(326),
                () -> assertThat(benchmark.descendantTokens()).isEqualTo(490),
                () -> assertThat(benchmark.genericPreorder()).isEqualTo(327));
    }
}
