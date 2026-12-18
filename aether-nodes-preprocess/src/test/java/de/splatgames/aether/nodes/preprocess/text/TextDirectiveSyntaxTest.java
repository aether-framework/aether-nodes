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

package de.splatgames.aether.nodes.preprocess.text;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies directive syntax validation and immutable value semantics.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class TextDirectiveSyntaxTest {

    @Test
    @DisplayName("factories distinguish line-start and column-zero recognition")
    void createsBothPrefixModes() {
        final TextDirectiveSyntax line = TextDirectiveSyntax.lineStart("@");
        final TextDirectiveSyntax zero = TextDirectiveSyntax.columnZero("@");

        assertAll(
                () -> assertThat(line.prefix()).isEqualTo("@"),
                () -> assertThat(line.isColumnZero()).isFalse(),
                () -> assertThat(zero.isColumnZero()).isTrue(),
                () -> assertThat(line).isNotEqualTo(zero),
                () -> assertThat(line.hashCode()).isNotEqualTo(zero.hashCode()));
    }

    @Test
    @DisplayName("opaque regions append in declaration order without mutating the original")
    void appendsOpaqueRegions() {
        final TextDirectiveSyntax original = TextDirectiveSyntax.lineStart("@");
        final TextDirectiveSyntax syntax = original
                .withOpaqueRegion("/*", "*/")
                .withOpaqueRegion("\"", "\"");

        assertAll(
                () -> assertThat(original.opaqueRegions()).isEmpty(),
                () -> assertThat(syntax.opaqueRegions())
                        .containsExactly(
                                new TextDirectiveSyntax.OpaqueRegion("/*", "*/"),
                                new TextDirectiveSyntax.OpaqueRegion("\"", "\"")),
                () -> assertThat(syntax.toString()).doesNotContain("/*"));
    }

    @Test
    @DisplayName("prefixes reject blanks, line terminators, and unpaired surrogates")
    void rejectsInvalidPrefixes() {
        for (final String value : new String[]{"", " #", "\t#", "#\n", "\uDC00x", "x\uD800", "a\uD800b"}) {
            assertThatIllegalArgumentException()
                    .as("prefix %s", value)
                    .isThrownBy(() -> TextDirectiveSyntax.lineStart(value));
        }
        assertThatNullPointerException().isThrownBy(() -> TextDirectiveSyntax.lineStart(null));
        assertThat(TextDirectiveSyntax.lineStart("𝄞{").prefix()).isEqualTo("𝄞{");
    }
}
