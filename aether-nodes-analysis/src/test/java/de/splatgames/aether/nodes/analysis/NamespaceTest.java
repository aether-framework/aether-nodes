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

import java.util.Locale;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies namespace overload and display-name defaults.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class NamespaceTest {

    @Test
    @DisplayName("namespaces reject overloads unless they opt in")
    void usesTheOverloadDefault() {
        assertAll(
                () -> assertThat(TestNamespace.VALUE.allowsOverloads()).isFalse(),
                () -> assertThat(TestNamespace.FUNCTION.allowsOverloads()).isTrue());
    }

    @Test
    @DisplayName("display names are lower-case phrases")
    void derivesDisplayNames() {
        assertAll(
                () -> assertThat(TestNamespace.VALUE.displayName()).isEqualTo("value"),
                () -> assertThat(TestNamespace.TYPE_ALIAS.displayName()).isEqualTo("type alias"));
    }

    @Test
    @DisplayName("display names are independent of the default locale")
    void derivesDisplayNamesWithRootLocale() {
        final Locale previous = Locale.getDefault();
        try {
            Locale.setDefault(Locale.forLanguageTag("tr"));
            assertThat(TestNamespace.ITEM.displayName()).isEqualTo("item");
        } finally {
            Locale.setDefault(previous);
        }
    }
}
