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
 * Verifies the smallest token-preprocessor benchmark workloads in all provenance modes.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class TokenPreprocessorBenchmarkTest {

    @Test
    @DisplayName("small invocation and bomb workloads have equal literal sizes in all detail modes")
    void runsSmallWorkloadsInAllModes() {
        final int[] invocations = new int[3];
        final int[] bombs = new int[3];
        final String[] details = {"FULL", "FLATTENED", "NONE"};
        for (int index = 0; index < details.length; index++) {
            final TokenPreprocessorBenchmark benchmark = new TokenPreprocessorBenchmark();
            benchmark.lines = 8;
            benchmark.bombDepth = 8;
            benchmark.detail = details[index];
            benchmark.setUp();
            invocations[index] = benchmark.invocations();
            bombs[index] = benchmark.doublingBomb();
        }

        assertAll(
                () -> assertThat(invocations).containsExactly(56, 56, 56),
                () -> assertThat(bombs).containsExactly(256, 256, 256));
    }
}
