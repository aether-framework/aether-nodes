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

package de.splatgames.aether.nodes.ir.structure;

import de.splatgames.aether.nodes.control.Cancellation;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;

/**
 * Verifies immutable structuring options and their bounds.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class StructureOptionsTest {

    @Test
    @DisplayName("defaults disable splitting and cancellation")
    void defaultsDisableOptionalWork() {
        assertThat(StructureOptions.defaults().maxAddedBlocks()).isZero();
        assertThat(StructureOptions.defaults().cancellation()).isSameAs(Cancellation.NONE);
        assertThat(StructureOptions.defaults()).isSameAs(StructureOptions.defaults());
    }

    @Test
    @DisplayName("node splitting accepts both bounds and representative interior values")
    void acceptsSplitBounds() {
        assertThat(StructureOptions.defaults().withNodeSplitting(0).maxAddedBlocks()).isZero();
        assertThat(StructureOptions.defaults().withNodeSplitting(1).maxAddedBlocks()).isOne();
        assertThat(StructureOptions.defaults().withNodeSplitting(1_000_000).maxAddedBlocks())
                .isEqualTo(1_000_000);
    }

    @Test
    @DisplayName("node splitting rejects values outside its hard range")
    void rejectsSplitValuesOutsideRange() {
        assertThatIllegalArgumentException()
                .isThrownBy(() -> StructureOptions.defaults().withNodeSplitting(-1))
                .withMessageContaining("-1");
        assertThatIllegalArgumentException()
                .isThrownBy(() -> StructureOptions.defaults().withNodeSplitting(1_000_001))
                .withMessageContaining("1000001");
    }

    @Test
    @DisplayName("with methods always return distinct identity-equal-only values")
    void withMethodsAlwaysCopy() {
        final StructureOptions split = StructureOptions.defaults().withNodeSplitting(0);
        final StructureOptions cancelled = StructureOptions.defaults().withCancellation(Cancellation.NONE);
        assertThat(split).isNotSameAs(StructureOptions.defaults()).isNotEqualTo(StructureOptions.defaults());
        assertThat(cancelled).isNotSameAs(StructureOptions.defaults()).isNotEqualTo(StructureOptions.defaults());
    }

    @Test
    @DisplayName("cancellation rejects null and text names both dimensions")
    void validatesCancellationAndText() {
        assertThatNullPointerException()
                .isThrownBy(() -> StructureOptions.defaults().withCancellation(null))
                .withMessage("cancellation");
        assertThat(StructureOptions.defaults().toString())
                .contains("maxAddedBlocks=0", "cancellation=Cancellation.NONE");
    }
}
