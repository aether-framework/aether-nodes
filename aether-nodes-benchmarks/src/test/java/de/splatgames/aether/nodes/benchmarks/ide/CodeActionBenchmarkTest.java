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

import de.splatgames.aether.nodes.ide.assist.CodeAction;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Verifies the smallest code-action workload through its public API.
 *
 * @author Erik Pförtner
 * @since 0.2.0
 */
@Timeout(value = 60, unit = TimeUnit.SECONDS)
final class CodeActionBenchmarkTest {

    @Test
    @DisplayName("five thousand lines give one fix at the caret, 256 for the file and one action for all 500")
    void returnsExpectedActions() {
        final CodeActionBenchmark benchmark = new CodeActionBenchmark();
        benchmark.lines = 5_000;
        benchmark.setUp();
        try {
            assertThat(benchmark.caret()).extracting(CodeAction::title).containsExactly("Change to `right`");
            assertThat(benchmark.wholeFile()).hasSize(256);
            assertThat(benchmark.fixAll()).singleElement().satisfies(action ->
                    assertThat(action.edit().edits(action.edit().files().getFirst())).hasSize(500));
            assertThat(benchmark.afterEdit()).hasSize(1);
        } finally {
            benchmark.tearDown();
        }
    }
}
