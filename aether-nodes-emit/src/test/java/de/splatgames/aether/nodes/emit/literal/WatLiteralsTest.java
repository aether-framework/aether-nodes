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
 * Verifies WebAssembly text strings, identifiers and raw-bit floating spellings.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class WatLiteralsTest {

    @Test
    @DisplayName("name strings retain visible Unicode and escape controls and invisibles")
    void spellsNameStrings() {
        assertAll(
                () -> assertThat(WatLiterals.string("\u0000")).isEqualTo("\"\\00\""),
                () -> assertThat(WatLiterals.string("\t\n\r\"\\"))
                        .isEqualTo("\"\\t\\n\\r\\\"\\\\\""),
                () -> assertThat(WatLiterals.string("\u007F")).isEqualTo("\"\\7f\""),
                () -> assertThat(WatLiterals.string("\u0085")).isEqualTo("\"\\u{85}\""),
                () -> assertThat(WatLiterals.string("\u2028\uFEFF"))
                        .isEqualTo("\"\\u{2028}\\u{feff}\""),
                () -> assertThat(WatLiterals.string("é😀'")).isEqualTo("\"é😀'\""));
    }

    @Test
    @DisplayName("byte strings preserve all byte values with lower-case escapes")
    void spellsByteStrings() {
        assertAll(
                () -> assertThat(WatLiterals.string(new byte[] {0, 'h', 'i', (byte) 0xFF}))
                        .isEqualTo("\"\\00hi\\ff\""),
                () -> assertThat(WatLiterals.string(new byte[] {'\t', '\n', '\r', '"', '\\'}))
                        .isEqualTo("\"\\t\\n\\r\\\"\\\\\""));
    }

    @Test
    @DisplayName("identifiers choose the plain idchar form or WebAssembly 3.0 quoted form")
    void spellsIdentifiers() {
        assertAll(
                () -> assertThat(WatLiterals.identifier("counter")).isEqualTo("$counter"),
                () -> assertThat(WatLiterals.identifier("a.b!#$%&'*+-/:<=>?@\\^_`|~"))
                        .isEqualTo("$a.b!#$%&'*+-/:<=>?@\\^_`|~"),
                () -> assertThat(WatLiterals.identifier("a b")).isEqualTo("$\"a b\""),
                () -> assertThat(WatLiterals.identifier("x\"y")).isEqualTo("$\"x\\\"y\""),
                () -> assertThat(WatLiterals.identifier("é")).isEqualTo("$\"é\""));
    }

    @Test
    @DisplayName("name strings and identifiers reject empty or malformed Unicode where required")
    void rejectsInvalidNames() {
        assertAll(
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> WatLiterals.string("abc\uD800"))
                        .withMessage("value contains a lone surrogate U+D800 at index 3"),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> WatLiterals.identifier(""))
                        .withMessageContaining("must not be empty"),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> WatLiterals.identifier("\uDC00"))
                        .withMessage("value contains a lone surrogate U+DC00 at index 0"));
    }

    @Test
    @DisplayName("f32 preserves finite values infinities signs and NaN payloads")
    void spellsF32() {
        assertAll(
                () -> assertThat(WatLiterals.f32(0x00000000)).isEqualTo("0x0.0p0"),
                () -> assertThat(WatLiterals.f32(0x80000000)).isEqualTo("-0x0.0p0"),
                () -> assertThat(WatLiterals.f32(Float.floatToRawIntBits(1.5f))).isEqualTo("0x1.8p0"),
                () -> assertThat(WatLiterals.f32(0x00000001)).isEqualTo("0x0.000002p-126"),
                () -> assertThat(WatLiterals.f32(0x7F800000)).isEqualTo("inf"),
                () -> assertThat(WatLiterals.f32(0xFF800000)).isEqualTo("-inf"),
                () -> assertThat(WatLiterals.f32(0x7FC00000)).isEqualTo("nan"),
                () -> assertThat(WatLiterals.f32(0xFFC00000)).isEqualTo("-nan"),
                () -> assertThat(WatLiterals.f32(0x7FC00001)).isEqualTo("nan:0x400001"),
                () -> assertThat(WatLiterals.f32(0xFF800001)).isEqualTo("-nan:0x1"));
    }

    @Test
    @DisplayName("f64 preserves finite values infinities signs and NaN payloads")
    void spellsF64() {
        assertAll(
                () -> assertThat(WatLiterals.f64(0L)).isEqualTo("0x0.0p0"),
                () -> assertThat(WatLiterals.f64(Long.MIN_VALUE)).isEqualTo("-0x0.0p0"),
                () -> assertThat(WatLiterals.f64(1L)).isEqualTo("0x0.0000000000001p-1022"),
                () -> assertThat(WatLiterals.f64(Double.doubleToRawLongBits(1.5))).isEqualTo("0x1.8p0"),
                () -> assertThat(WatLiterals.f64(0x7FF0000000000000L)).isEqualTo("inf"),
                () -> assertThat(WatLiterals.f64(0xFFF0000000000000L)).isEqualTo("-inf"),
                () -> assertThat(WatLiterals.f64(0x7FF8000000000000L)).isEqualTo("nan"),
                () -> assertThat(WatLiterals.f64(0xFFF8000000000000L)).isEqualTo("-nan"),
                () -> assertThat(WatLiterals.f64(0x7FF8000000000001L))
                        .isEqualTo("nan:0x8000000000001"));
    }

    @Test
    @DisplayName("reference inputs reject null by name")
    @SuppressWarnings("NullAway")
    void rejectsNulls() {
        assertAll(
                () -> assertThatNullPointerException().isThrownBy(() -> WatLiterals.string((String) null))
                        .withMessage("value"),
                () -> assertThatNullPointerException().isThrownBy(() -> WatLiterals.string((byte[]) null))
                        .withMessage("bytes"),
                () -> assertThatNullPointerException().isThrownBy(() -> WatLiterals.identifier(null))
                        .withMessage("name"));
    }
}
