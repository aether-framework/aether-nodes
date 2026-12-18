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

package de.splatgames.aether.nodes.ir.ssa;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.HashSet;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies immutable SSA construction counters and their validation.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class SsaStatisticsTest {

    @Test
    @DisplayName("components and textual form retain all three counters")
    void retainsComponents() {
        final SsaStatistics statistics = new SsaStatistics(7, 3, 2);

        assertAll(
                () -> assertThat(statistics.parametersCreated()).isEqualTo(7),
                () -> assertThat(statistics.parametersRemoved()).isEqualTo(3),
                () -> assertThat(statistics.undefinedReads()).isEqualTo(2),
                () -> assertThat(statistics.toString()).contains("7", "3", "2"));
    }

    @Test
    @DisplayName("negative counters are rejected by component name")
    void rejectsNegativeComponents() {
        assertAll(
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> new SsaStatistics(-1, 0, 0))
                        .withMessageContaining("parametersCreated"),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> new SsaStatistics(0, -1, 0))
                        .withMessageContaining("parametersRemoved"),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> new SsaStatistics(0, 0, -1))
                        .withMessageContaining("undefinedReads"));
    }

    @Test
    @DisplayName("equality compares all three counters")
    void comparesAllComponents() {
        final SsaStatistics statistics = new SsaStatistics(1, 2, 3);

        assertAll(
                () -> assertThat(statistics).isEqualTo(new SsaStatistics(1, 2, 3)),
                () -> assertThat(statistics).isNotEqualTo(new SsaStatistics(9, 2, 3)),
                () -> assertThat(statistics).isNotEqualTo(new SsaStatistics(1, 9, 3)),
                () -> assertThat(statistics).isNotEqualTo(new SsaStatistics(1, 2, 9)));
    }

    @Test
    @DisplayName("each independently varying counter contributes distinct hashes")
    void distributesSingleComponentHashes() {
        final HashSet<Integer> created = new HashSet<>();
        final HashSet<Integer> removed = new HashSet<>();
        final HashSet<Integer> undefined = new HashSet<>();
        for (int value = 0; value < 256; value++) {
            created.add(new SsaStatistics(value, 0, 0).hashCode());
            removed.add(new SsaStatistics(0, value, 0).hashCode());
            undefined.add(new SsaStatistics(0, 0, value).hashCode());
        }

        // Record hashing mixes adjacent components with 31, so varying two components can legitimately collide.
        assertAll(
                () -> assertThat(created).hasSize(256),
                () -> assertThat(removed).hasSize(256),
                () -> assertThat(undefined).hasSize(256));
    }
}
