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

import de.splatgames.aether.nodes.driver.input.UnitId;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies unit-report validation and immutable reason snapshots.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class UnitReportTest {

    @Test
    @DisplayName("snapshots ordered rebuild reasons")
    void snapshotsReasons() {
        final List<RebuildReason> reasons = new ArrayList<>();
        reasons.add(new RebuildReason.SourceChanged());
        final UnitReport report = new UnitReport(
                new UnitId("r", "a"), UnitStatus.COMPILED, reasons, Duration.ofMillis(3L));
        reasons.clear();

        assertThat(report.reasons()).containsExactly(new RebuildReason.SourceChanged());
    }

    @Test
    @DisplayName("rejects null components and negative durations")
    void rejectsInvalidValues() {
        final UnitId unit = new UnitId("r", "a");

        assertAll(
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> new UnitReport(null, UnitStatus.COMPILED, List.of(), Duration.ZERO))
                        .withMessage("unit"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> new UnitReport(unit, null, List.of(), Duration.ZERO))
                        .withMessage("status"),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> new UnitReport(
                                unit, UnitStatus.COMPILED, List.of(), Duration.ofNanos(-1L)))
                        .withMessageContaining("negative"));
    }
}
