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

import de.splatgames.aether.nodes.json.JsonNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Smoke-tests the one-thousand-change benchmark with a smaller fixed-length document.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@Timeout(value = 60, unit = TimeUnit.SECONDS)
class DidChangeBenchmarkTest {

    @Test
    @DisplayName("one thousand alternating edits complete at the typed barrier")
    void runsEditBatch() {
        final DidChangeBenchmark benchmark = new DidChangeBenchmark();
        benchmark.length = 10_240;
        benchmark.setUp();
        try {
            assertThat(benchmark.didChange()).isSameAs(JsonNull.INSTANCE);
        } finally {
            benchmark.tearDown();
        }
    }
}
