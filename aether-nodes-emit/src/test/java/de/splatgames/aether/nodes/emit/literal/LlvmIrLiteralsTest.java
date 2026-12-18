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

package de.splatgames.aether.nodes.emit.literal;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies LLVM IR byte strings, names, metadata and raw floating constants.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class LlvmIrLiteralsTest {

    @Test
    @DisplayName("C strings encode strict UTF-8 with a consistent typed length")
    void spellsCStringConstants() {
        assertAll(
                () -> assertThat(LlvmIrLiterals.cString("", false)).isEqualTo("[0 x i8] c\"\""),
                () -> assertThat(LlvmIrLiterals.cString("", true)).isEqualTo("[1 x i8] c\"\\00\""),
                () -> assertThat(LlvmIrLiterals.cString("é", false)).isEqualTo("[2 x i8] c\"\\C3\\A9\""),
                () -> assertThat(LlvmIrLiterals.cString("Hi \"you\"\n", true))
                        .isEqualTo("[10 x i8] c\"Hi \\22you\\22\\0A\\00\""),
                () -> assertThat(LlvmIrLiterals.bytes(new byte[] {'"', '\\', 0, (byte) 0xFF}))
                        .isEqualTo("[4 x i8] c\"\\22\\5C\\00\\FF\""));
    }

    @Test
    @DisplayName("byte-oriented string methods reject lone surrogates with their UTF-16 index")
    void rejectsLoneSurrogates() {
        assertAll(
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> LlvmIrLiterals.cString("\uD800", false))
                        .withMessage("value contains a lone surrogate U+D800 at index 0"),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> LlvmIrLiterals.metadataString("abc\uDC00"))
                        .withMessage("value contains a lone surrogate U+DC00 at index 3"));
    }

    @Test
    @DisplayName("identifiers use conservative unquoted names and UTF-8 quoted names")
    void spellsIdentifiers() {
        assertAll(
                () -> assertThat(LlvmIrLiterals.identifier('@', "main")).isEqualTo("@main"),
                () -> assertThat(LlvmIrLiterals.identifier('@', ".L")).isEqualTo("@.L"),
                () -> assertThat(LlvmIrLiterals.identifier('@', "12")).isEqualTo("@\"12\""),
                () -> assertThat(LlvmIrLiterals.identifier('%', "my var")).isEqualTo("%\"my var\""),
                () -> assertThat(LlvmIrLiterals.identifier('@', "x$y")).isEqualTo("@\"x$y\""),
                () -> assertThat(LlvmIrLiterals.identifier('@', "café"))
                        .isEqualTo("@\"caf\\C3\\A9\""));
    }

    @Test
    @DisplayName("identifiers reject invalid prefixes empty names NUL and malformed UTF-16")
    void rejectsInvalidIdentifiers() {
        assertAll(
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> LlvmIrLiterals.identifier('#', "x"))
                        .withMessageContaining("prefix"),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> LlvmIrLiterals.identifier('@', ""))
                        .withMessageContaining("must not be empty"),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> LlvmIrLiterals.identifier('@', "a\u0000"))
                        .withMessage("LLVM identifier name contains U+0000 at index 1"),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> LlvmIrLiterals.identifier('@', "a\uD800"))
                        .withMessage("value contains a lone surrogate U+D800 at index 1"));
    }

    @Test
    @DisplayName("floating hexadecimal constants preserve binary64 and widened binary32 bits")
    void spellsFloatingConstants() {
        assertAll(
                () -> assertThat(LlvmIrLiterals.floatingHex(1.0))
                        .isEqualTo("0x3FF0000000000000"),
                () -> assertThat(LlvmIrLiterals.floatingHex(-0.0))
                        .isEqualTo("0x8000000000000000"),
                () -> assertThat(LlvmIrLiterals.floatingHex(Double.longBitsToDouble(0x7FF8000000000001L)))
                        .isEqualTo("0x7FF8000000000001"),
                () -> assertThat(LlvmIrLiterals.floatingHex(0.1f))
                        .isEqualTo("0x3FB99999A0000000"),
                () -> assertThat(LlvmIrLiterals.floatingHex(Float.intBitsToFloat(0x7FC00001)))
                        .isEqualTo("0x7FF8000020000000"),
                () -> assertThat(LlvmIrLiterals.floatingHex(Float.intBitsToFloat(0x7F800001)))
                        .isEqualTo("0x7FF0000020000000"));
    }

    @Test
    @DisplayName("metadata strings use the same exact byte escapes")
    void spellsMetadataStrings() {
        assertThat(LlvmIrLiterals.metadataString("a\"\\\n"))
                .isEqualTo("!\"a\\22\\5C\\0A\"");
    }

    @Test
    @DisplayName("reference inputs reject null by name")
    @SuppressWarnings("NullAway")
    void rejectsNulls() {
        assertAll(
                () -> assertThatNullPointerException().isThrownBy(() -> LlvmIrLiterals.cString(null, false))
                        .withMessage("value"),
                () -> assertThatNullPointerException().isThrownBy(() -> LlvmIrLiterals.bytes(null))
                        .withMessage("value"),
                () -> assertThatNullPointerException().isThrownBy(() -> LlvmIrLiterals.identifier('@', null))
                        .withMessage("name"),
                () -> assertThatNullPointerException().isThrownBy(() -> LlvmIrLiterals.metadataString(null))
                        .withMessage("value"));
    }
}
