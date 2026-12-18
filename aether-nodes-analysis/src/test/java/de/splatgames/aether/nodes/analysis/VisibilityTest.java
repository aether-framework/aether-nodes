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

package de.splatgames.aether.nodes.analysis;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies the visibility policy's accessible and denied result convention.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class VisibilityTest {

    @Test
    @DisplayName("a visibility lambda returns null for access and a phrase for denial")
    void representsAccessAndDenial() {
        final Visibility<TestSymbol> visibility = symbol -> symbol.name().text().startsWith("_")
                ? "it is private" : null;
        final TestSymbol visible = new TestSymbol(Name.of("value"), TestNamespace.VALUE, 0);
        final TestSymbol hidden = new TestSymbol(Name.of("_value"), TestNamespace.VALUE, 0);

        assertAll(
                () -> assertThat(visibility.denial(visible)).isNull(),
                () -> assertThat(visibility.denial(hidden)).isEqualTo("it is private"));
    }
}
