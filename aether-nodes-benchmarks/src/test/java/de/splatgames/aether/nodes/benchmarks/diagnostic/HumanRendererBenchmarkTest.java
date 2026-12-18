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

package de.splatgames.aether.nodes.benchmarks.diagnostic;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;

/**
 * Verifies that every human-rendering benchmark shape executes and unknown shapes fail explicitly.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class HumanRendererBenchmarkTest {

    @Test
    @DisplayName("all human renderer benchmark shapes produce non-empty output")
    void runsEveryShape() {
        for (final String shape : new String[]{"ASCII", "UNICODE", "COLOR", "MINIFIED", "PROSE"}) {
            final HumanRendererBenchmark benchmark = new HumanRendererBenchmark();
            benchmark.shape = shape;
            benchmark.setUp();

            assertThat(benchmark.render()).as(shape).isNotEmpty();
        }
    }

    @Test
    @DisplayName("unknown human renderer benchmark shapes are rejected")
    void rejectsUnknownShape() {
        final HumanRendererBenchmark benchmark = new HumanRendererBenchmark();
        benchmark.shape = "UNKNOWN";

        assertThatIllegalArgumentException()
                .isThrownBy(benchmark::setUp)
                .withMessage("unknown render shape: UNKNOWN");
    }
}
