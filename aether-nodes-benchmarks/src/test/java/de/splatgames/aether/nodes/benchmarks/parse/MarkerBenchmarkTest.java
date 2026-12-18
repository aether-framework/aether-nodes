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

package de.splatgames.aether.nodes.benchmarks.parse;

import de.splatgames.aether.nodes.parse.ParseEvents;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Smoke-tests every marker lifecycle benchmark against literal event-count oracles.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class MarkerBenchmarkTest {

    @Test
    @DisplayName("completion preceding and abandonment produce their exact event counts")
    void benchmarkMethodsProduceValidEvents() {
        final MarkerBenchmark benchmark = new MarkerBenchmark();
        benchmark.setUp();
        final ParseEvents completed = benchmark.openComplete();
        final ParseEvents preceded = benchmark.precedeComplete();
        final ParseEvents abandoned = benchmark.abandonTrailing();

        assertAll(
                () -> assertThat(completed.size()).isEqualTo(2 * MarkerBenchmark.NODE_COUNT + 3),
                () -> assertThat(preceded.size()).isEqualTo(2 * MarkerBenchmark.NODE_COUNT + 3),
                () -> assertThat(abandoned.size()).isEqualTo(3),
                () -> assertThat(completed.dump()).startsWith("ROOT@0..0\n  EXPR@0..0\n"),
                () -> assertThat(preceded.dump()).startsWith("ROOT@0..0\n  EXPR@0..0\n"),
                () -> assertThat(abandoned.dump()).isEqualTo("ROOT@0..0\n  EOF@0..0 \"\"\n"));
    }
}
