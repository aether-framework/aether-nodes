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
import de.splatgames.aether.nodes.json.JsonArray;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Verifies the largest answer with inlay hints.
 *
 * @author Erik Pförtner
 * @since 0.2.0
 */
@Timeout(value = 60, unit = TimeUnit.SECONDS)
final class InlayHintEncodingBenchmarkTest {

    @Test
    @DisplayName("the server answers with 10,000 hints, and encoding the decoded answer gives the same text")
    void answersEveryHint() {
        final InlayHintEncodingBenchmark benchmark = new InlayHintEncodingBenchmark();
        benchmark.lines = 5_000;
        benchmark.setUp();
        try {
            final JsonArray answer = (JsonArray) benchmark.hints();

            assertThat(answer.elements()).hasSize(10_000);
            assertThat(benchmark.encode()).isEqualTo(Json.write(answer));
        } finally {
            benchmark.tearDown();
        }
    }
}
