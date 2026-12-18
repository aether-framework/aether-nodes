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

package de.splatgames.aether.nodes.driver.build;

import de.splatgames.aether.nodes.driver.cache.CacheStats;
import de.splatgames.aether.nodes.driver.input.UnitId;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies build-report snapshots, elapsed-time validation, and bounded rendering.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class BuildReportTest {

    @Test
    @DisplayName("snapshots unit reports and renders counts")
    void snapshotsAndRenders() {
        final BuildPlan plan = new BuildPlan(List.of());
        final List<UnitReport> units = new ArrayList<>();
        units.add(new UnitReport(
                new UnitId("r", "a"), UnitStatus.CACHED, List.of(), Duration.ZERO));
        final CacheStats cache = new CacheStats(1L, 2L, 3L, 4L);
        final BuildReport report = new BuildReport(plan, units, Duration.ofMillis(5L), cache);
        units.clear();

        assertAll(
                () -> assertThat(report.units()).hasSize(1),
                () -> assertThat(report.toString()).isEqualTo(
                        "BuildReport[jobs=0, units=1, elapsed=PT0.005S, cache=" + cache + ']'),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> new BuildReport(
                                plan, List.of(), Duration.ofNanos(-1L), cache))
                        .withMessageContaining("negative"));
    }
}
