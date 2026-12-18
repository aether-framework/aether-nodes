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

package de.splatgames.aether.nodes.kit.lines;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies logical-line limit validation and defaults.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class LineLimitsTest {

    @Test
    @DisplayName("default limits expose the documented values through one shared instance")
    void exposesDefaults() {
        final LineLimits limits = LineLimits.defaults();

        assertAll(
                () -> assertThat(LineLimits.DEFAULT_MAX_LOGICAL_LINE_LENGTH).isEqualTo(1_048_576),
                () -> assertThat(LineLimits.DEFAULT_MAX_PIECES_PER_LINE).isEqualTo(65_536),
                () -> assertThat(limits).isEqualTo(new LineLimits(1_048_576, 65_536)),
                () -> assertThat(LineLimits.defaults()).isSameAs(limits));
    }

    @Test
    @DisplayName("the smallest positive limits are accepted")
    void acceptsPositiveLimits() {
        assertThat(new LineLimits(1, 1)).isEqualTo(new LineLimits(1, 1));
    }

    @Test
    @DisplayName("a non-positive logical length names the component and value")
    void rejectsNonPositiveLogicalLength() {
        assertAll(
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> new LineLimits(0, 1))
                        .withMessageContaining("maxLogicalLineLength")
                        .withMessageContaining("0"),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> new LineLimits(-1, 1))
                        .withMessageContaining("maxLogicalLineLength")
                        .withMessageContaining("-1"));
    }

    @Test
    @DisplayName("a non-positive piece count names the component and value")
    void rejectsNonPositivePieceCount() {
        assertThatIllegalArgumentException()
                .isThrownBy(() -> new LineLimits(1, 0))
                .withMessageContaining("maxPiecesPerLine")
                .withMessageContaining("0");
    }
}
