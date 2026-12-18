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

package de.splatgames.aether.nodes.preprocess;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.HashSet;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies finite preprocessing limits and their copy operations.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class PreprocessLimitsTest {

    @Test
    @DisplayName("defaults expose every finite literal limit")
    void exposesFiniteDefaults() {
        final PreprocessLimits limits = PreprocessLimits.defaults();

        assertAll(
                () -> assertThat(limits.maxSteps()).isEqualTo(10_000_000L),
                () -> assertThat(limits.maxOutputTokens()).isEqualTo(16_777_216L),
                () -> assertThat(limits.maxOutputChars()).isEqualTo(67_108_864),
                () -> assertThat(limits.maxOutputPerInvocation()).isEqualTo(2_097_152),
                () -> assertThat(limits.maxExpansionDepth()).isEqualTo(256),
                () -> assertThat(limits.maxIncludeDepth()).isEqualTo(200),
                () -> assertThat(limits.maxConditionalNesting()).isEqualTo(512),
                () -> assertThat(PreprocessLimits.defaults()).isSameAs(limits));
    }

    @Test
    @DisplayName("each wither changes only its selected component")
    void withersChangeOneComponent() {
        final PreprocessLimits base = PreprocessLimits.defaults();

        assertAll(
                () -> assertThat(base.withMaxSteps(11L))
                        .isEqualTo(new PreprocessLimits(11L, 16_777_216L, 67_108_864, 2_097_152, 256, 200, 512)),
                () -> assertThat(base.withMaxOutputTokens(12L))
                        .isEqualTo(new PreprocessLimits(10_000_000L, 12L, 67_108_864, 2_097_152, 256, 200, 512)),
                () -> assertThat(base.withMaxOutputChars(13))
                        .isEqualTo(new PreprocessLimits(10_000_000L, 16_777_216L, 13, 2_097_152, 256, 200, 512)),
                () -> assertThat(base.withMaxOutputPerInvocation(14))
                        .isEqualTo(new PreprocessLimits(10_000_000L, 16_777_216L, 67_108_864, 14, 256, 200, 512)),
                () -> assertThat(base.withMaxExpansionDepth(15))
                        .isEqualTo(new PreprocessLimits(10_000_000L, 16_777_216L, 67_108_864, 2_097_152, 15, 200, 512)),
                () -> assertThat(base.withMaxIncludeDepth(16))
                        .isEqualTo(new PreprocessLimits(10_000_000L, 16_777_216L, 67_108_864, 2_097_152, 256, 16, 512)),
                () -> assertThat(base.withMaxConditionalNesting(17))
                        .isEqualTo(new PreprocessLimits(
                                10_000_000L, 16_777_216L, 67_108_864, 2_097_152, 256, 200, 17)));
    }

    @Test
    @DisplayName("every component accepts one and its inclusive maximum")
    void acceptsBounds() {
        assertAll(
                () -> assertThat(new PreprocessLimits(1L, 1L, 1, 1, 1, 1, 1)).isNotNull(),
                () -> assertThat(new PreprocessLimits(
                        Long.MAX_VALUE,
                        Long.MAX_VALUE,
                        Integer.MAX_VALUE,
                        Integer.MAX_VALUE,
                        PreprocessLimits.MAX_EXPANSION_DEPTH,
                        PreprocessLimits.MAX_INCLUDE_DEPTH,
                        PreprocessLimits.MAX_CONDITIONAL_NESTING)).isNotNull());
    }

    @Test
    @DisplayName("components reject values outside their finite ranges with named messages")
    void rejectsOutOfRangeValues() {
        assertAll(
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> new PreprocessLimits(0L, 1L, 1, 1, 1, 1, 1))
                        .withMessage("maxSteps must be between 1 and 9223372036854775807, got 0"),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> new PreprocessLimits(1L, 0L, 1, 1, 1, 1, 1))
                        .withMessage("maxOutputTokens must be between 1 and 9223372036854775807, got 0"),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> new PreprocessLimits(1L, 1L, 0, 1, 1, 1, 1))
                        .withMessage("maxOutputChars must be between 1 and 2147483647, got 0"),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> new PreprocessLimits(1L, 1L, 1, 0, 1, 1, 1))
                        .withMessage("maxOutputPerInvocation must be between 1 and 2147483647, got 0"),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> new PreprocessLimits(1L, 1L, 1, 1, 4_097, 1, 1))
                        .withMessage("maxExpansionDepth must be between 1 and 4096, got 4097"),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> new PreprocessLimits(1L, 1L, 1, 1, 1, 4_097, 1))
                        .withMessage("maxIncludeDepth must be between 1 and 4096, got 4097"),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> new PreprocessLimits(1L, 1L, 1, 1, 1, 1, 65_537))
                        .withMessage("maxConditionalNesting must be between 1 and 65536, got 65537"));
    }

    @Test
    @DisplayName("single-component limit variants hash apart")
    void hashesSingleComponentVariantsApart() {
        final PreprocessLimits base = new PreprocessLimits(2L, 2L, 2, 2, 2, 2, 2);
        final List<PreprocessLimits> variants = List.of(
                base.withMaxSteps(3L),
                base.withMaxOutputTokens(3L),
                base.withMaxOutputChars(3),
                base.withMaxOutputPerInvocation(3),
                base.withMaxExpansionDepth(3),
                base.withMaxIncludeDepth(3),
                base.withMaxConditionalNesting(3));

        assertThat(new HashSet<>(variants)).hasSize(7);
        assertThat(variants.stream().map(PreprocessLimits::hashCode).distinct()).hasSize(7);
    }
}
