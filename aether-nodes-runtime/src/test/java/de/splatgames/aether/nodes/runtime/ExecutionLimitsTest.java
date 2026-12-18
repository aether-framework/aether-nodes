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

package de.splatgames.aether.nodes.runtime;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies execution-limit presets, copies, validation and value semantics.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class ExecutionLimitsTest {

    @Test
    @DisplayName("presets expose every documented limit literally")
    void exposesPresets() {
        assertAll(
                () -> assertThat(ExecutionLimits.DEFAULTS.maxSteps()).isEqualTo(1_000_000_000L),
                () -> assertThat(ExecutionLimits.DEFAULTS.maxCallDepth()).isEqualTo(10_000),
                () -> assertThat(ExecutionLimits.DEFAULTS.maxAllocationUnits()).isEqualTo(1_073_741_824L),
                () -> assertThat(ExecutionLimits.DEFAULTS.maxOutputChars()).isEqualTo(104_857_600L),
                () -> assertThat(ExecutionLimits.DEFAULTS.deadline()).isNull(),
                () -> assertThat(ExecutionLimits.DEFAULTS.checkWindow()).isEqualTo(4_096),
                () -> assertThat(ExecutionLimits.DEFAULTS.heapGuardBytes()).isZero(),
                () -> assertThat(ExecutionLimits.RESTRICTIVE.maxSteps()).isEqualTo(10_000_000L),
                () -> assertThat(ExecutionLimits.RESTRICTIVE.maxCallDepth()).isEqualTo(1_000),
                () -> assertThat(ExecutionLimits.RESTRICTIVE.maxAllocationUnits()).isEqualTo(16_777_216L),
                () -> assertThat(ExecutionLimits.RESTRICTIVE.maxOutputChars()).isEqualTo(1_048_576L),
                () -> assertThat(ExecutionLimits.RESTRICTIVE.deadline()).isEqualTo(Duration.ofSeconds(5L)),
                () -> assertThat(ExecutionLimits.RESTRICTIVE.checkWindow()).isEqualTo(1_024),
                () -> assertThat(ExecutionLimits.UNLIMITED.maxSteps()).isEqualTo(Long.MAX_VALUE),
                () -> assertThat(ExecutionLimits.UNLIMITED.maxAllocationUnits()).isEqualTo(Long.MAX_VALUE),
                () -> assertThat(ExecutionLimits.UNLIMITED.maxOutputChars()).isEqualTo(Long.MAX_VALUE));
    }

    @Test
    @DisplayName("copy methods produce independent values and preserve their source")
    void copiesLimits() {
        final ExecutionLimits source = ExecutionLimits.DEFAULTS;
        final ExecutionLimits changed = source.withMaxSteps(7L)
                .withMaxCallDepth(8)
                .withMaxAllocationUnits(9L)
                .withMaxOutputChars(10L)
                .withDeadline(Duration.ofMillis(11L))
                .withCheckWindow(12)
                .withHeapGuardBytes(13L);

        assertAll(
                () -> assertThat(changed).isNotSameAs(source),
                () -> assertThat(changed.maxSteps()).isEqualTo(7L),
                () -> assertThat(changed.maxCallDepth()).isEqualTo(8),
                () -> assertThat(changed.maxAllocationUnits()).isEqualTo(9L),
                () -> assertThat(changed.maxOutputChars()).isEqualTo(10L),
                () -> assertThat(changed.deadline()).isEqualTo(Duration.ofMillis(11L)),
                () -> assertThat(changed.checkWindow()).isEqualTo(12),
                () -> assertThat(changed.heapGuardBytes()).isEqualTo(13L),
                () -> assertThat(source).isEqualTo(ExecutionLimits.DEFAULTS));
    }

    @Test
    @DisplayName("validation accepts bounds and rejects values outside them")
    void validatesBounds() {
        assertAll(
                () -> assertThat(ExecutionLimits.DEFAULTS.withMaxCallDepth(1).maxCallDepth()).isEqualTo(1),
                () -> assertThat(ExecutionLimits.DEFAULTS
                        .withMaxCallDepth(100_000_000).maxCallDepth()).isEqualTo(100_000_000),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> ExecutionLimits.DEFAULTS.withMaxCallDepth(0))
                        .withMessage("depth must be in [1, 100000000]: 0"),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> ExecutionLimits.DEFAULTS.withMaxCallDepth(100_000_001)),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> ExecutionLimits.DEFAULTS.withCheckWindow(0)),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> ExecutionLimits.DEFAULTS.withCheckWindow(1_048_577)),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> ExecutionLimits.DEFAULTS.withDeadline(Duration.ZERO)),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> ExecutionLimits.DEFAULTS.withDeadline(Duration.ofNanos(-1L))),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> ExecutionLimits.DEFAULTS.withMaxSteps(-1L))
                        .withMessage("steps must not be negative: -1"),
                () -> assertThat(ExecutionLimits.DEFAULTS.withDeadline(null).deadline()).isNull());
    }

    @Test
    @DisplayName("string and equality include all seven dimensions")
    void hasStructuralValueSemantics() {
        final ExecutionLimits equal = ExecutionLimits.DEFAULTS.withMaxSteps(1_000_000_000L);
        assertAll(
                () -> assertThat(equal).isEqualTo(ExecutionLimits.DEFAULTS),
                () -> assertThat(equal.hashCode()).isEqualTo(ExecutionLimits.DEFAULTS.hashCode()),
                () -> assertThat(ExecutionLimits.DEFAULTS.toString()).isEqualTo(
                        "ExecutionLimits[maxSteps=1000000000, maxCallDepth=10000, "
                                + "maxAllocationUnits=1073741824, maxOutputChars=104857600, deadline=none, "
                                + "checkWindow=4096, heapGuardBytes=0]"));
    }

    @Test
    @DisplayName("deadline, window and heap-guard variants retain hash spread")
    void spreadsHashesAcrossChangingFields() {
        final List<Integer> deadlines = new ArrayList<>();
        final List<Integer> windows = new ArrayList<>();
        final List<Integer> heaps = new ArrayList<>();
        for (int value = 1; value <= 100; value++) {
            deadlines.add(ExecutionLimits.DEFAULTS.withDeadline(Duration.ofMillis(value)).hashCode());
            windows.add(ExecutionLimits.DEFAULTS.withCheckWindow(value).hashCode());
            heaps.add(ExecutionLimits.DEFAULTS.withHeapGuardBytes(value).hashCode());
        }
        assertAll(
                () -> assertThat(deadlines).doesNotHaveDuplicates(),
                () -> assertThat(windows).doesNotHaveDuplicates(),
                () -> assertThat(heaps).doesNotHaveDuplicates());
    }
}
