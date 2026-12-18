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

package de.splatgames.aether.nodes.benchmarks.process;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * Verifies every worker round-trip benchmark path with bounded child-JVM lifetimes.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class WorkerRoundTripBenchmarkTest {

    @Test
    @Timeout(value = 120, unit = TimeUnit.SECONDS)
    @DisplayName("worker round-trip benchmarks return the echoed value")
    void echoesThroughEveryLaunchMode() throws Exception {
        final WorkerRoundTripBenchmark benchmark = new WorkerRoundTripBenchmark();
        benchmark.setUp();
        try {
            assertAll(
                    () -> assertEquals("x", benchmark.pooledRoundTrip()),
                    () -> assertEquals("x", benchmark.freshWorker()),
                    () -> assertEquals("x", benchmark.freshWorkerWithAotCache()));
        } finally {
            benchmark.tearDown();
        }
    }
}
