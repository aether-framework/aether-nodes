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

package de.splatgames.aether.nodes.benchmarks.ide;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Verifies the smallest highlight benchmark workload through its public API.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@Timeout(value = 60, unit = TimeUnit.SECONDS)
final class HighlightBenchmarkTest {

    @Test
    @DisplayName("the filter leaves nine of ten words, or only semantic tokens when it covers every word")
    void filtersExpectedTokens() {
        assertThat(filteredTokenCount(100_000)).isEqualTo(90_000);
        assertThat(filteredTokenCount(10_000)).isEqualTo(1_000);
    }

    /**
     * Runs the filtered workload once.
     *
     * @param tokenCount the number of words
     * @return the number of highlight tokens
     */
    private static int filteredTokenCount(final int tokenCount) {
        final HighlightBenchmark benchmark = new HighlightBenchmark();
        benchmark.tokenCount = tokenCount;
        benchmark.setUp();
        try {
            return benchmark.filteredHighlights().size();
        } finally {
            benchmark.tearDown();
        }
    }

    @Test
    @DisplayName("ten-thousand-word workload returns one normalized token per word")
    void returnsExpectedTokenCount() {
        final HighlightBenchmark benchmark = new HighlightBenchmark();
        benchmark.tokenCount = 10_000;
        benchmark.setUp();
        try {
            assertThat(benchmark.highlights()).hasSize(10_000);
        } finally {
            benchmark.tearDown();
        }
    }
}
