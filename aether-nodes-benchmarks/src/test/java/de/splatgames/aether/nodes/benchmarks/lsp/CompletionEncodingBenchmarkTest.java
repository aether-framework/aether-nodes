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
package de.splatgames.aether.nodes.benchmarks.lsp;

import de.splatgames.aether.nodes.json.Json;
import de.splatgames.aether.nodes.lsp.protocol.completion.LspCompletionList;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Verifies the completion encoding workload.
 *
 * @author Erik Pförtner
 * @since 0.2.0
 */
@Timeout(value = 60, unit = TimeUnit.SECONDS)
final class CompletionEncodingBenchmarkTest {

    @Test
    @DisplayName("the answer has every item with insert and replace range, and encoding it gives the same text")
    void encodesAnswer() {
        final CompletionEncodingBenchmark benchmark = new CompletionEncodingBenchmark();
        benchmark.setUp();
        try {
            final LspCompletionList answer = LspCompletionList.CODEC.decode(benchmark.request());

            assertThat(answer.items()).hasSize(500).allMatch(item -> item.insertRange() != null);
            assertThat(benchmark.encode()).isEqualTo(Json.write(benchmark.request()));
        } finally {
            benchmark.tearDown();
        }
    }
}
