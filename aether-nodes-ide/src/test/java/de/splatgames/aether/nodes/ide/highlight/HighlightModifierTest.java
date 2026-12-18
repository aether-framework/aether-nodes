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

package de.splatgames.aether.nodes.ide.highlight;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;

/**
 * Verifies the closed standard highlight-modifier set.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class HighlightModifierTest {

    @Test
    @DisplayName("assigns stable names, bits and masks")
    void assignsStableBits() {
        assertThat(HighlightModifier.standard()).extracting(HighlightModifier::name).containsExactly(
                "declaration", "definition", "readonly", "static", "deprecated", "abstract", "async",
                "modification", "documentation", "defaultLibrary");
        assertThat(HighlightModifier.standard()).extracting(HighlightModifier::bit)
                .containsExactly(0, 1, 2, 3, 4, 5, 6, 7, 8, 9);
        assertThat(HighlightModifier.ALL_MASK).isEqualTo(1_023);
        assertThat(HighlightModifier.combine(HighlightModifier.DECLARATION, HighlightModifier.READONLY)).isEqualTo(5);
        assertThat(HighlightModifier.combine()).isZero();
        assertThat(HighlightModifier.READONLY.hashCode()).isEqualTo(2);
        assertThat(HighlightModifier.READONLY.toString()).isEqualTo("HighlightModifier[readonly]");
        assertThat(HighlightModifier.standard()).isUnmodifiable();
    }

    @Test
    @DisplayName("rejects null arrays and elements")
    void rejectsNulls() {
        assertThatNullPointerException()
                .isThrownBy(() -> HighlightModifier.combine((HighlightModifier[]) null))
                .withMessage("modifiers");
        assertThatNullPointerException()
                .isThrownBy(() -> HighlightModifier.combine(HighlightModifier.STATIC, null))
                .withMessage("modifiers[1]");
    }
}
