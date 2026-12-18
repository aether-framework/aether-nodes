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

import de.splatgames.aether.nodes.json.JsonValue;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Verifies the eight-request JSON-RPC benchmark path outside the JMH harness.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class RpcRoundTripBenchmarkTest {

    @Test
    @Timeout(value = 60, unit = TimeUnit.SECONDS)
    @DisplayName("eight concurrent calls complete with the prepared payload")
    void completesEightRoundTrips() throws Exception {
        final RpcRoundTripBenchmark benchmark = new RpcRoundTripBenchmark();
        benchmark.concurrency = 8;
        benchmark.setUp();
        try {
            final JsonValue result = benchmark.roundTrip();

            assertThat(result).isEqualTo(benchmark.params());
        } finally {
            benchmark.tearDown();
        }
    }
}
