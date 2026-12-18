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

package de.splatgames.aether.nodes.lsp.protocol.internal;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies bounded protocol-value rendering.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class TextsTest {

    @Test
    @DisplayName("text rendering is escaped, bounded, and null aware")
    void textIsBounded() {
        final String rendered = Texts.text("x".repeat(1_000));

        assertAll(
                () -> assertThat(Texts.text(null)).isEqualTo("null"),
                () -> assertThat(Texts.text("a \ud800")).isEqualTo("\"a\u2028\\ud800\""),
                () -> assertThat(rendered).hasSize(259));
    }

    @Test
    @DisplayName("list rendering includes at most three elements")
    void listShowsAtMostThreeElements() {
        assertAll(
                () -> assertThat(Texts.list(List.of())).isEqualTo("[]"),
                () -> assertThat(Texts.list(List.of(1, 2, 3))).isEqualTo("[1, 2, 3]"),
                () -> assertThat(Texts.list(List.of(1, 2, 3, 4))).isEqualTo("[1, 2, 3, ...(4 items)]"),
                () -> assertThatNullPointerException().isThrownBy(() -> Texts.list(null)).withMessage("values"));
    }
}
