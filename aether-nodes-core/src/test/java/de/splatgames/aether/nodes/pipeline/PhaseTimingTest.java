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

package de.splatgames.aether.nodes.pipeline;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.HashSet;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies timing validation, structural equality and representative hash distribution.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class PhaseTimingTest {

    @Test
    @DisplayName("timings retain valid components and compare structurally")
    void retainsAndComparesComponents() {
        final PhaseTiming first = new PhaseTiming("parse", 17L, 0);
        final PhaseTiming second = new PhaseTiming("parse", 17L, 0);

        assertAll(
                () -> assertThat(first.phase()).isEqualTo("parse"),
                () -> assertThat(first.nanos()).isEqualTo(17L),
                () -> assertThat(first.units()).isZero(),
                () -> assertThat(first).isEqualTo(second),
                () -> assertThat(first.hashCode()).isEqualTo(second.hashCode()));
    }

    @Test
    @DisplayName("timings reject null names and negative numeric components")
    void rejectsInvalidComponents() {
        assertAll(
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> new PhaseTiming(null, 0L, 0)).withMessage("phase"),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> new PhaseTiming("p", -1L, 0)).withMessage("nanos must not be negative: -1"),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> new PhaseTiming("p", 0L, -1)).withMessage("units must not be negative: -1"));
    }

    @Test
    @DisplayName("timing hashes spread when either names or durations differ")
    void hashesSpreadAcrossRepresentativeShapes() {
        final Set<Integer> names = new HashSet<>();
        final Set<Integer> durations = new HashSet<>();
        for (int index = 0; index < 64; index++) {
            names.add(new PhaseTiming(String.format(java.util.Locale.ROOT, "phase%02d", index), 0L, 0).hashCode());
            durations.add(new PhaseTiming("phase", index + 1L, 0).hashCode());
        }

        assertAll(
                () -> assertThat(names).hasSize(64),
                () -> assertThat(durations).hasSize(64));
    }
}
