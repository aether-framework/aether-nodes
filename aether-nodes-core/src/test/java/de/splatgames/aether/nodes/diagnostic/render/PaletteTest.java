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

package de.splatgames.aether.nodes.diagnostic.render;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies supplied palette identity, complete role mappings and null rejection.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class PaletteTest {

    @Test
    @DisplayName("supplied palettes are shared immutable instances")
    void sharesSuppliedPalettes() {
        assertAll(
                () -> assertThat(Palette.standard()).isSameAs(Palette.standard()),
                () -> assertThat(Palette.plain()).isSameAs(Palette.plain()));
    }

    @Test
    @DisplayName("the standard palette exposes the complete literal role table")
    void exposesStandardRoleTable() {
        assertThat(StyleRole.values()).extracting(Palette.standard()::sgr).containsExactly(
                "1;31", "1;33", "1;36", "1;36", "1;35", "1;32", "1;36", "1", "36", "1", "1", "1",
                "1", "", "", "1;34", "1;34", "", "1;34", "7", "32", "31");
    }

    @Test
    @DisplayName("the plain palette leaves every role unstyled")
    void exposesPlainRoleTable() {
        assertThat(StyleRole.values()).extracting(Palette.plain()::sgr).containsOnly("");
    }

    @Test
    @DisplayName("supplied palettes reject a null role")
    void rejectsNullRole() {
        assertAll(
                () -> assertThatNullPointerException().isThrownBy(() -> Palette.standard().sgr(null))
                        .withMessage("role"),
                () -> assertThatNullPointerException().isThrownBy(() -> Palette.plain().sgr(null))
                        .withMessage("role"));
    }
}
