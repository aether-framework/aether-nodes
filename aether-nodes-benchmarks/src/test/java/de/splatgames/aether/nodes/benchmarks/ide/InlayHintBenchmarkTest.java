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

import de.splatgames.aether.nodes.ide.hints.InlayHint;
import de.splatgames.aether.nodes.ide.navigation.Markup;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Verifies the smallest inlay-hint workload through its public API.
 *
 * @author Erik Pförtner
 * @since 0.2.0
 */
@Timeout(value = 60, unit = TimeUnit.SECONDS)
final class InlayHintBenchmarkTest {

    @Test
    @DisplayName("every line has two hints, in the visible part, in the whole file and after an edit")
    void showsTwoHintsPerLine() {
        final InlayHintBenchmark benchmark = new InlayHintBenchmark();
        benchmark.lines = 5_000;
        benchmark.setUp();
        try {
            assertThat(benchmark.wholeFile()).hasSize(10_000);
            assertThat(benchmark.visiblePart()).hasSize(400).startsWith(
                    InlayHint.type(62_512, ": int").withData("62506"),
                    InlayHint.parameter(62_519, "size:").withData("62519"));
            assertThat(benchmark.afterEdit()).isEqualTo(benchmark.visiblePart());
            assertThat(benchmark.resolve()).isEqualTo(Markup.markdown("**alpha**"));
        } finally {
            benchmark.tearDown();
        }
    }
}
