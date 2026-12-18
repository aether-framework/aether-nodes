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

package de.splatgames.aether.nodes.ide.structure;

import de.splatgames.aether.nodes.source.text.TextRange;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;

/**
 * Verifies closed-caret and strictly growing selection-chain validation.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class SelectionChainTest {

    @Test
    @DisplayName("copies valid innermost-to-outermost ranges with closed end containment")
    void copiesValidRanges() {
        final ArrayList<TextRange> source = new ArrayList<>(List.of(
                TextRange.of(1, 2), TextRange.of(0, 2), TextRange.of(0, 4)));
        final SelectionChain chain = new SelectionChain(2, source);
        source.clear();

        assertThat(chain.ranges()).containsExactly(
                TextRange.of(1, 2), TextRange.of(0, 2), TextRange.of(0, 4)).isUnmodifiable();
        assertThat(new SelectionChain(0, List.of(TextRange.of(0, 0))).ranges())
                .containsExactly(TextRange.of(0, 0));
    }

    @Test
    @DisplayName("rejects empty, excluding, duplicate and shrinking chains")
    void rejectsInvalidChains() {
        assertThatIllegalArgumentException().isThrownBy(() -> new SelectionChain(-1, List.of(TextRange.of(0, 0))));
        assertThatNullPointerException().isThrownBy(() -> new SelectionChain(0, null)).withMessage("ranges");
        assertThatIllegalArgumentException().isThrownBy(() -> new SelectionChain(0, List.of()));
        assertThatIllegalArgumentException().isThrownBy(() ->
                new SelectionChain(2, List.of(TextRange.of(0, 1))));
        assertThatIllegalArgumentException().isThrownBy(() ->
                new SelectionChain(1, List.of(TextRange.of(0, 2), TextRange.of(0, 2))));
        assertThatIllegalArgumentException().isThrownBy(() ->
                new SelectionChain(1, List.of(TextRange.of(0, 2), TextRange.of(0, 1))));
    }
}
