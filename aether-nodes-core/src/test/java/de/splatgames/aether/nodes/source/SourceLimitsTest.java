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

package de.splatgames.aether.nodes.source;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies finite source-limit defaults, validation and copy operations.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class SourceLimitsTest {

    @Test
    @DisplayName("defaults use the documented finite values and one shared instance")
    void returnsSharedDefaults() {
        final SourceLimits limits = SourceLimits.defaults();

        assertAll(
                () -> assertThat(SourceLimits.defaults()).isSameAs(limits),
                () -> assertThat(limits.maxUnits()).isEqualTo(1_048_576),
                () -> assertThat(limits.maxAllocatedIds()).isEqualTo(1_073_741_824),
                () -> assertThat(limits.maxUnitLength()).isEqualTo(134_217_728),
                () -> assertThat(limits.maxTotalLength()).isEqualTo(1_073_741_824L),
                () -> assertThat(limits.maxIncludeDepth()).isEqualTo(200),
                () -> assertThat(limits.maxExpansionDepth()).isEqualTo(256));
    }

    @Test
    @DisplayName("withers replace exactly one validated component")
    void copiesOneComponentAtATime() {
        final SourceLimits base = new SourceLimits(1, 2, 3, 4L, 5, 6);

        assertAll(
                () -> assertThat(base.withMaxUnits(7)).isEqualTo(new SourceLimits(7, 2, 3, 4L, 5, 6)),
                () -> assertThat(base.withMaxAllocatedIds(7)).isEqualTo(new SourceLimits(1, 7, 3, 4L, 5, 6)),
                () -> assertThat(base.withMaxUnitLength(7)).isEqualTo(new SourceLimits(1, 2, 7, 4L, 5, 6)),
                () -> assertThat(base.withMaxTotalLength(7L)).isEqualTo(new SourceLimits(1, 2, 3, 7L, 5, 6)),
                () -> assertThat(base.withMaxIncludeDepth(7)).isEqualTo(new SourceLimits(1, 2, 3, 4L, 7, 6)),
                () -> assertThat(base.withMaxExpansionDepth(7)).isEqualTo(new SourceLimits(1, 2, 3, 4L, 5, 7)));
    }

    @Test
    @DisplayName("non-positive scalar limits are rejected in component order")
    void rejectsNonPositiveLimits() {
        assertAll(
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> SourceLimits.defaults().withMaxUnits(0))
                        .withMessage("maxUnits must be at least 1: 0"),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> SourceLimits.defaults().withMaxAllocatedIds(0))
                        .withMessage("maxAllocatedIds must be at least 1: 0"),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> SourceLimits.defaults().withMaxUnitLength(0))
                        .withMessage("maxUnitLength must be at least 1: 0"),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> SourceLimits.defaults().withMaxTotalLength(0))
                        .withMessage("maxTotalLength must be at least 1: 0"));
    }

    @Test
    @DisplayName("depth limits accept endpoints and reject values outside one through 4096")
    void validatesDepthRange() {
        assertAll(
                () -> assertThat(SourceLimits.defaults().withMaxIncludeDepth(1).maxIncludeDepth()).isOne(),
                () -> assertThat(SourceLimits.defaults().withMaxExpansionDepth(4_096).maxExpansionDepth())
                        .isEqualTo(4_096),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> SourceLimits.defaults().withMaxIncludeDepth(4_097))
                        .withMessage("maxIncludeDepth must be in [1, 4096]: 4097"),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> SourceLimits.defaults().withMaxExpansionDepth(0))
                        .withMessage("maxExpansionDepth must be in [1, 4096]: 0"),
                () -> assertThat(SourceLimits.defaults().withMaxTotalLength(Long.MAX_VALUE).maxTotalLength())
                        .isEqualTo(Long.MAX_VALUE));
    }
}
