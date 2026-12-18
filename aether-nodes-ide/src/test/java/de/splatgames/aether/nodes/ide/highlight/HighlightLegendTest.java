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

import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;

/**
 * Verifies highlight-legend ordering, closure and lookup.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class HighlightLegendTest {

    @Test
    @DisplayName("places custom kinds after the complete standard legend")
    void indexesKindsInRegistrationOrder() {
        final HighlightKind first = HighlightKind.custom("domain", HighlightKind.TYPE);
        final HighlightKind second = HighlightKind.custom("entity", first);
        final HighlightLegend legend = HighlightLegend.of(List.of(first, second));

        assertThat(HighlightLegend.standard().kinds()).hasSize(24);
        assertThat(HighlightLegend.standard().modifiers()).hasSize(10);
        assertThat(legend.indexOf(HighlightKind.LABEL)).isEqualTo(23);
        assertThat(legend.indexOf(first)).isEqualTo(24);
        assertThat(legend.indexOf(second)).isEqualTo(25);
        assertThat(legend.contains(HighlightKind.custom("domain", HighlightKind.TYPE))).isTrue();
        assertThat(legend.kinds()).isUnmodifiable();
        assertThat(legend.toString()).isEqualTo("HighlightLegend[24 standard kinds, 2 custom]");
        assertThat(HighlightLegend.of(List.of(first, second))).isEqualTo(legend).hasSameHashCodeAs(legend);
    }

    @Test
    @DisplayName("rejects standard, duplicate and forward-referenced custom kinds")
    void validatesCustomKinds() {
        final HighlightKind first = HighlightKind.custom("domain", HighlightKind.TYPE);
        final HighlightKind duplicate = HighlightKind.custom("domain", HighlightKind.COMMENT);
        final HighlightKind second = HighlightKind.custom("entity", first);

        assertThatNullPointerException().isThrownBy(() -> HighlightLegend.of(null)).withMessage("customKinds");
        assertThatNullPointerException().isThrownBy(() -> HighlightLegend.of(List.of(first, null)));
        assertThatIllegalArgumentException().isThrownBy(() -> HighlightLegend.of(List.of(HighlightKind.COMMENT)))
                .withMessageContaining("standard kinds");
        assertThatIllegalArgumentException().isThrownBy(() -> HighlightLegend.of(List.of(first, duplicate)))
                .withMessageContaining("duplicate");
        assertThatIllegalArgumentException().isThrownBy(() -> HighlightLegend.of(List.of(second, first)))
                .withMessageContaining("registered earlier");
        assertThatIllegalArgumentException().isThrownBy(() -> HighlightLegend.standard().indexOf(first))
                .withMessageContaining("customHighlightKinds");
        assertThatNullPointerException().isThrownBy(() -> HighlightLegend.standard().contains(null))
                .withMessage("kind");
    }

    @Test
    @DisplayName("caps the complete legend at 65536 kinds")
    void capsLegendSize() {
        final ArrayList<HighlightKind> maximum = new ArrayList<>(65_512);
        for (int index = 0; index < 65_512; index++) {
            maximum.add(HighlightKind.custom("k" + index, HighlightKind.TYPE));
        }
        final HighlightLegend legend = HighlightLegend.of(maximum);
        final ArrayList<HighlightKind> tooMany = new ArrayList<>(maximum);
        tooMany.add(HighlightKind.custom("overflow", HighlightKind.TYPE));

        assertThat(legend.kinds()).hasSize(65_536);
        assertThatIllegalArgumentException().isThrownBy(() -> HighlightLegend.of(tooMany))
                .withMessageContaining("too many");
    }
}
