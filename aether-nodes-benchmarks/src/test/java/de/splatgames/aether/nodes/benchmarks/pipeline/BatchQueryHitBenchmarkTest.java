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

package de.splatgames.aether.nodes.benchmarks.pipeline;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies the memo-hit benchmark completes one smoke invocation.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class BatchQueryHitBenchmarkTest {

    @Test
    @DisplayName("batch query hit benchmark returns the first precomputed value")
    void memoHitCompletes() {
        final BatchQueryHitBenchmark benchmark = new BatchQueryHitBenchmark();
        benchmark.setUp();
        try {
            final BatchQueryHitBenchmark.Cursor cursor = new BatchQueryHitBenchmark.Cursor();
            assertAll(
                    () -> assertThat(benchmark.memoHit()).isZero(),
                    () -> assertThat(benchmark.memoHitEightThreads(cursor)).isZero());
        } finally {
            benchmark.tearDown();
        }
    }
}
