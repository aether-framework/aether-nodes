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

package de.splatgames.aether.nodes.wasm.internal;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.Locale;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies bounded debug-name rendering and the complete invisible-code-unit escape set.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class DebugNamesTest {

    @Test
    @DisplayName("render escapes the complete control and invisible set")
    void escapesCompleteInvisibleSet() {
        assertEscapedRange(0x0000, 0x001F);
        assertEscaped(0x007F);
        assertEscaped(0x005C);
        assertEscapedRange(0x200B, 0x200F);
        assertEscaped(0x2028);
        assertEscaped(0x2029);
        assertEscapedRange(0x202A, 0x202E);
        assertEscapedRange(0x2060, 0x2069);
        assertEscaped(0xFEFF);
    }

    @Test
    @DisplayName("render keeps visible text and spaces")
    void keepsVisibleText() {
        assertAll(
                () -> assertThat(DebugNames.render("")).isEqualTo("$"),
                () -> assertThat(DebugNames.render("add one")).isEqualTo("$add one"),
                () -> assertThat(DebugNames.render("a b")).isEqualTo("$a b"),
                () -> assertThat(DebugNames.render("𝄞")).isEqualTo("$𝄞"));
    }

    @Test
    @DisplayName("render escapes unpaired surrogates but keeps a complete pair")
    void handlesSurrogates() {
        assertAll(
                () -> assertThat(DebugNames.render("\uD800")).isEqualTo("$\\u{D800}"),
                () -> assertThat(DebugNames.render("\uDC00")).isEqualTo("$\\u{DC00}"),
                () -> assertThat(DebugNames.render("a\uD800b")).isEqualTo("$a\\u{D800}b"),
                () -> assertThat(DebugNames.render("a𝄞b")).isEqualTo("$a𝄞b"));
    }

    @Test
    @DisplayName("render truncates after 64 UTF-16 units without splitting a pair")
    void truncatesWithoutSplittingPair() {
        final String ascii = "a".repeat(100);
        final String boundaryPair = "a".repeat(63) + "𝄞";
        final String fittingPair = "a".repeat(62) + "𝄞";

        assertAll(
                () -> assertThat(DebugNames.render(ascii)).isEqualTo("$" + "a".repeat(64) + "..."),
                () -> assertThat(DebugNames.render(boundaryPair)).isEqualTo("$" + "a".repeat(63) + "..."),
                () -> assertThat(DebugNames.render(fittingPair)).isEqualTo("$" + fittingPair));
    }

    @Test
    @DisplayName("render escapes the retained prefix before appending the ellipsis")
    void escapesTruncatedPrefix() {
        final String value = "\n" + "a".repeat(80);

        assertThat(DebugNames.render(value)).isEqualTo("$\\u{000A}" + "a".repeat(63) + "...");
    }

    @Test
    @DisplayName("render rejects a null debug name")
    @SuppressWarnings("NullAway")
    void rejectsNull() {
        assertThatNullPointerException()
                .isThrownBy(() -> DebugNames.render(null))
                .withMessage("debugName");
    }

    /**
     * Asserts the escape for every code unit in one inclusive range.
     *
     * @param first the first code unit
     * @param last the last code unit
     */
    private static void assertEscapedRange(final int first, final int last) {
        for (int codeUnit = first; codeUnit <= last; codeUnit++) {
            assertEscaped(codeUnit);
        }
    }

    /**
     * Asserts one exact upper-case four-digit escape.
     *
     * @param codeUnit the code unit to render
     */
    private static void assertEscaped(final int codeUnit) {
        final String value = String.valueOf((char) codeUnit);
        final String expected = String.format(Locale.ROOT, "$\\u{%04X}", codeUnit);
        assertThat(DebugNames.render(value)).isEqualTo(expected);
    }
}
