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

package de.splatgames.aether.nodes.process.isolation.pool;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies worker-pool statistic invariants, boundaries, value equality, and hashing.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class PoolStatisticsTest {

    @Test
    @DisplayName("zero values and an all-idle worker set are valid")
    void acceptsBoundaries() {
        assertAll(
                () -> assertThat(new PoolStatistics(0, 0, 0, 0, 0, 0).workers()).isZero(),
                () -> assertThat(new PoolStatistics(2, 2, 0, 3, 4, 5).idle()).isEqualTo(2));
    }

    @Test
    @DisplayName("worker and idle counts outside their annotated range are rejected")
    void rejectsCountsAboveWorkerBound() {
        assertAll(
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> new PoolStatistics(1_025, 0, 0, 0, 0, 0)),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> new PoolStatistics(1_025, 1_025, 0, 0, 0, 0)));
    }

    @Test
    @DisplayName("every negative component is rejected")
    void rejectsNegativeComponents() {
        assertAll(
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> new PoolStatistics(-1, 0, 0, 0, 0, 0)),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> new PoolStatistics(0, -1, 0, 0, 0, 0)),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> new PoolStatistics(0, 0, -1, 0, 0, 0)),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> new PoolStatistics(0, 0, 0, -1, 0, 0)),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> new PoolStatistics(0, 0, 0, 0, -1, 0)),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> new PoolStatistics(0, 0, 0, 0, 0, -1)));
    }

    @Test
    @DisplayName("idle workers cannot exceed worker slots")
    void rejectsIdleAboveWorkers() {
        assertThatIllegalArgumentException()
                .isThrownBy(() -> new PoolStatistics(1, 2, 0, 0, 0, 0))
                .withMessageContaining("2 > 1");
    }

    @Test
    @DisplayName("record hashing includes the failure counter")
    void hashesFailureCounter() {
        final PoolStatistics first = new PoolStatistics(1, 1, 0, 2, 3, 4);
        final PoolStatistics second = new PoolStatistics(1, 1, 0, 2, 3, 5);

        assertAll(
                () -> assertThat(first).isNotEqualTo(second),
                () -> assertThat(first.hashCode()).isNotEqualTo(second.hashCode()));
    }
}
