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

import de.splatgames.aether.nodes.source.hygiene.HygieneMode;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Pins the closed source enum sets and their declaration order.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class EnumsTest {

    @Test
    @DisplayName("expansion kinds retain their closed declaration order")
    void pinsExpansionKinds() {
        assertThat(ExpansionKind.values()).containsExactly(
                ExpansionKind.OBJECT_MACRO,
                ExpansionKind.FUNCTION_MACRO,
                ExpansionKind.PROCEDURAL_MACRO,
                ExpansionKind.PATTERN_MACRO,
                ExpansionKind.BUILTIN,
                ExpansionKind.TEXT_SUBSTITUTION,
                ExpansionKind.TEXT_TRANSFORM,
                ExpansionKind.DIRECTIVE,
                ExpansionKind.PREPROCESSED_OUTPUT,
                ExpansionKind.DESUGARING,
                ExpansionKind.OTHER);
    }

    @Test
    @DisplayName("segment hygiene layout and detail enums retain their closed order")
    void pinsExpansionMetadataEnums() {
        assertAll(
                () -> assertThat(SegmentRole.values()).containsExactly(
                        SegmentRole.DEFINITION, SegmentRole.ARGUMENT, SegmentRole.SYNTHESIZED),
                () -> assertThat(HygieneMode.values()).containsExactly(
                        HygieneMode.NONE, HygieneMode.CALL_SITE, HygieneMode.MIXED_SITE, HygieneMode.DEF_SITE),
                () -> assertThat(ExpansionLayout.values()).containsExactly(
                        ExpansionLayout.TEXT, ExpansionLayout.VIRTUAL),
                () -> assertThat(ProvenanceDetail.values()).containsExactly(
                        ProvenanceDetail.FULL, ProvenanceDetail.FLATTENED, ProvenanceDetail.NONE));
    }

    @Test
    @DisplayName("source limits retain declaration-order priority")
    void pinsSourceLimitOrder() {
        assertThat(SourceLimit.values()).containsExactly(
                SourceLimit.UNITS,
                SourceLimit.ALLOCATED_IDS,
                SourceLimit.UNIT_LENGTH,
                SourceLimit.TOTAL_LENGTH,
                SourceLimit.INCLUDE_DEPTH,
                SourceLimit.EXPANSION_DEPTH);
    }
}
