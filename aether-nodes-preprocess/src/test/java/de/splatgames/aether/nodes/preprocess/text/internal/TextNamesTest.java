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

package de.splatgames.aether.nodes.preprocess.text.internal;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;

/**
 * Verifies the shared ASCII name and syntax-string grammars.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class TextNamesTest {

    @Test
    @DisplayName("macro names accept dotted and kebab continuations only after an ASCII start")
    void validatesMacroNames() {
        assertThat(new String[]{"a", "_x", "a.b-c_9"}).allMatch(TextNames::isMacroName);
        assertThat(new String[]{"", "9a", "-a", ".a", "a b", "ä"}).noneMatch(TextNames::isMacroName);
    }

    @Test
    @DisplayName("directive names reject macro-only punctuation")
    void validatesDirectiveNames() {
        assertThat(new String[]{"a", "_x", "a9_b"}).allMatch(TextNames::isDirectiveName);
        assertThat(new String[]{"a.b", "a-b", "9a"}).noneMatch(TextNames::isDirectiveName);
    }

    @Test
    @DisplayName("syntax strings reject line terminators and unpaired surrogates")
    void validatesSyntaxStrings() {
        for (final String value : new String[]{"", "\n", "a\rb", "\uDC00x", "x\uD800", "a\uD800b"}) {
            assertThatIllegalArgumentException()
                    .as("syntax %s", value)
                    .isThrownBy(() -> TextNames.requireSyntaxString("value", value));
        }
        assertThat(TextNames.requireSyntaxString("value", "𝄞{")).isEqualTo("𝄞{");
    }
}
