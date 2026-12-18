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

package de.splatgames.aether.nodes.benchmarks.driver;

import de.splatgames.aether.nodes.driver.DriverResult;
import de.splatgames.aether.nodes.driver.ExitCode;
import de.splatgames.aether.nodes.driver.build.UnitStatus;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

import java.io.IOException;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Smoke-tests warm-build benchmark setup and cache status.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class DriverWarmBuildBenchmarkTest {

    @Test
    @Timeout(60)
    @DisplayName("warm driver benchmark replays every unit from cache")
    void replaysWarmUnits() throws IOException {
        final DriverWarmBuildBenchmark benchmark = new DriverWarmBuildBenchmark();
        benchmark.units = 20;
        try {
            benchmark.setUp();
            final DriverResult result = benchmark.warmBuild();

            assertAll(
                    () -> assertThat(result.exitCode()).isEqualTo(ExitCode.SUCCESS),
                    () -> assertThat(result.report().units()).hasSize(20),
                    () -> assertThat(result.report().units())
                            .allMatch(unit -> unit.status() == UnitStatus.CACHED));
        } finally {
            benchmark.tearDown();
        }
    }
}
