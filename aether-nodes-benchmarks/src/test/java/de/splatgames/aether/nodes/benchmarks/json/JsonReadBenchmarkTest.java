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

package de.splatgames.aether.nodes.benchmarks.json;

import de.splatgames.aether.nodes.json.Json;
import de.splatgames.aether.nodes.json.JsonValue;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies the smallest JSON reading benchmark input and both measured paths.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class JsonReadBenchmarkTest {

    @Test
    @DisplayName("smallest input has the exact size and deterministic pull-token count")
    void readsSmallestInput() {
        final JsonReadBenchmark benchmark = new JsonReadBenchmark();
        benchmark.size = 1024;
        benchmark.setUp();

        final JsonValue value = benchmark.tree();
        final String text = Json.write(value);

        assertAll(
                () -> assertThat(benchmark.pull()).isEqualTo(45),
                () -> assertThat(text).hasSize(1024),
                () -> assertThat(text).startsWith(
                        "{\"jsonrpc\":\"2.0\",\"method\":\"textDocument/didOpen\","),
                () -> assertThat(text).contains("\"text\":\"line\\nbeta\\t\\\"quoted\\\"\\\\path;"));
    }
}
