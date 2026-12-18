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

import de.splatgames.aether.nodes.source.text.TextRange;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;

/**
 * Verifies highlight-token range and modifier validation.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class HighlightTokenTest {

    @Test
    @DisplayName("exposes range and modifier membership")
    void exposesRangeAndModifiers() {
        final HighlightToken token = new HighlightToken(
                2, 7, HighlightKind.VARIABLE,
                HighlightModifier.combine(HighlightModifier.DECLARATION, HighlightModifier.READONLY));

        assertThat(token.range()).isEqualTo(TextRange.of(2, 7));
        assertThat(token.has(HighlightModifier.DECLARATION)).isTrue();
        assertThat(token.has(HighlightModifier.READONLY)).isTrue();
        assertThat(token.has(HighlightModifier.STATIC)).isFalse();
    }

    @Test
    @DisplayName("accepts empty ranges and rejects malformed values")
    void validatesValues() {
        assertThat(new HighlightToken(3, 3, HighlightKind.TYPE, 0).range()).isEqualTo(TextRange.of(3, 3));
        assertThatIllegalArgumentException()
                .isThrownBy(() -> new HighlightToken(-1, 0, HighlightKind.TYPE, 0))
                .withMessage("invalid range -1..0");
        assertThatIllegalArgumentException()
                .isThrownBy(() -> new HighlightToken(2, 1, HighlightKind.TYPE, 0))
                .withMessage("invalid range 2..1");
        assertThatNullPointerException()
                .isThrownBy(() -> new HighlightToken(0, 1, null, 0))
                .withMessage("kind");
        assertThatIllegalArgumentException()
                .isThrownBy(() -> new HighlightToken(0, 1, HighlightKind.TYPE, 1 << 10));
        assertThatNullPointerException().isThrownBy(() ->
                new HighlightToken(0, 1, HighlightKind.TYPE, 0).has(null)).withMessage("modifier");
    }
}
