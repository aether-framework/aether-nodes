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

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Verifies both revalidation durability modes complete smoke invocations.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class IncrementalRevalidationBenchmarkTest {

    @Test
    @DisplayName("incremental revalidation benchmark returns the total for both durability modes")
    void revalidationCompletes() {
        for (final String durability : new String[]{"LOW", "HIGH"}) {
            final IncrementalRevalidationBenchmark benchmark = new IncrementalRevalidationBenchmark();
            benchmark.size = 1_000;
            benchmark.otherDurability = durability;
            benchmark.setUp();
            try {
                assertThat(benchmark.revalidateAfterBackdatingEdit()).isEqualTo(1_000);
                assertThat(benchmark.revalidateAfterBackdatingEdit()).isEqualTo(1_000);
            } finally {
                benchmark.tearDown();
            }
        }
    }
}
