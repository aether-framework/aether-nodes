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

package de.splatgames.aether.nodes.benchmarks.query;

import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Verifies bounded cancellation-latency benchmark smoke invocations.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@Timeout(value = 60, unit = TimeUnit.SECONDS)
class CancellationLatencyBenchmarkTest {

    @Test
    @DisplayName("virtual cancellation reader advances revisions and stops")
    void virtualReaderCompletes() {
        verify("virtual");
    }

    @Test
    @DisplayName("platform cancellation reader advances revisions and stops")
    void platformReaderCompletes() {
        verify("platform");
    }

    /**
     * Runs two measured updates with the selected reader implementation.
     *
     * @param readerThread the benchmark reader parameter
     */
    private static void verify(@NotNull final String readerThread) {
        final CancellationLatencyBenchmark benchmark = new CancellationLatencyBenchmark();
        benchmark.pollInterval = 64;
        benchmark.readerThread = readerThread;
        benchmark.setUp();
        try {
            benchmark.awaitReader();
            assertThat(benchmark.acquireWriter()).isEqualTo(2L);
            benchmark.awaitReader();
            assertThat(benchmark.acquireWriter()).isEqualTo(3L);
        } finally {
            benchmark.tearDown();
        }
    }
}
