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

import de.splatgames.aether.nodes.ide.completion.CompletionList;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Verifies the completion benchmark workload through its public API.
 *
 * @author Erik Pförtner
 * @since 0.2.0
 */
@Timeout(value = 60, unit = TimeUnit.SECONDS)
final class CompletionBenchmarkTest {

    @ParameterizedTest
    @CsvSource({"500, false", "20000, true"})
    @DisplayName("every method answers with the first five hundred names, and only a longer list is incomplete")
    void answersRequests(final int candidates, final boolean incomplete) {
        final CompletionBenchmark benchmark = new CompletionBenchmark();
        benchmark.lines = 5_000;
        benchmark.candidates = candidates;
        benchmark.setUp();
        try {
            final CompletionList warm = benchmark.warm();

            assertThat(warm.items()).hasSize(500);
            assertThat(warm.items().getLast().label()).isEqualTo("option499");
            assertThat(warm.isIncomplete()).isEqualTo(incomplete);
            assertThat(warm.range().length()).isEqualTo(3);
            assertThat(benchmark.afterEdit()).isEqualTo(warm);
            assertThat(benchmark.afterEdit()).isEqualTo(warm);
            assertThat(benchmark.resolve().documentation().value()).isEqualTo("option7");
        } finally {
            benchmark.tearDown();
        }
    }
}
