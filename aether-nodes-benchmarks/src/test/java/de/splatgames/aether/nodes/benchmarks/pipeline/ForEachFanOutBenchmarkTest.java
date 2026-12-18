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

import de.splatgames.aether.nodes.pipeline.PipelineStatus;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies both per-unit benchmark variants complete their 1,000-element phase.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class ForEachFanOutBenchmarkTest {

    @Test
    @DisplayName("inline and virtual-thread fan-out variants complete after setup")
    void variantsComplete() {
        final ForEachFanOutBenchmark benchmark = new ForEachFanOutBenchmark();
        benchmark.setUp();
        try {
            assertAll(
                    () -> assertThat(benchmark.inline()).isSameAs(PipelineStatus.COMPLETED),
                    () -> assertThat(benchmark.virtualThreads()).isSameAs(PipelineStatus.COMPLETED));
        } finally {
            benchmark.tearDown();
        }
    }
}
