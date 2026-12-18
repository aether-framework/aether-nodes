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

package de.splatgames.aether.nodes.emit.c;

import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies exact C spellings for bytes, integers and floating-point values.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class CLiteralsTest {

    @Test
    @DisplayName("string literals disable trigraphs and keep octal escapes bounded")
    void escapesStrings() {
        assertAll(
                () -> assertThat(CLiterals.string("??/\"")).isEqualTo("\"\\?\\?/\\\"\""),
                () -> assertThat(CLiterals.string("\0A")).isEqualTo("\"\\000A\""),
                () -> assertThat(CLiterals.string(new byte[] {'A', 'B', 'C'})).isEqualTo("\"ABC\""),
                () -> assertThat(CLiterals.string(new byte[0])).isEqualTo("\"\""));
    }

    @Test
    @DisplayName("every byte follows the literal escape table")
    void escapesEveryByte() {
        for (int value = 0; value <= 0xFF; value++) {
            final int current = value;
            assertThat(CLiterals.string(new byte[] {(byte) current}))
                    .as("byte 0x%02X", current)
                    .isEqualTo("\"" + expectedEscape(current, false) + "\"");
        }
    }

    @Test
    @DisplayName("character constants distinguish quote contexts and preserve every byte")
    void escapesCharacters() {
        assertAll(
                () -> assertThat(CLiterals.character((byte) 'a')).isEqualTo("'a'"),
                () -> assertThat(CLiterals.character((byte) '\'')).isEqualTo("'\\\''"),
                () -> assertThat(CLiterals.character((byte) '"')).isEqualTo("'\"'"),
                () -> assertThat(CLiterals.character((byte) '\\')).isEqualTo("'\\\\'"),
                () -> assertThat(CLiterals.character((byte) '?')).isEqualTo("'\\?'"),
                () -> assertThat(CLiterals.character((byte) 0)).isEqualTo("'\\000'"),
                () -> assertThat(CLiterals.character((byte) 0x7F)).isEqualTo("'\\177'"),
                () -> assertThat(CLiterals.character((byte) 0xFF)).isEqualTo("'\\377'"));
    }

    @Test
    @DisplayName("adjacent pieces stay within the 512-character escaped-content limit")
    void splitsStringPieces() {
        final String fiveHundredTwelve = "a".repeat(512);
        final String fiveHundredThirteen = "a".repeat(513);
        final String prefix = "a".repeat(511);
        final String zeros128 = "\0".repeat(128);
        final String zeros129 = "\0".repeat(129);

        assertAll(
                () -> assertThat(CLiterals.string(fiveHundredTwelve))
                        .isEqualTo("\"" + fiveHundredTwelve + "\""),
                () -> assertThat(CLiterals.string(fiveHundredThirteen))
                        .isEqualTo("\"" + fiveHundredTwelve + "\" \"a\""),
                () -> assertThat(CLiterals.string(prefix + "é"))
                        .isEqualTo("\"" + prefix + "\" \"\\303\\251\""),
                () -> assertThat(CLiterals.string(zeros128))
                        .isEqualTo("\"" + "\\000".repeat(128) + "\""),
                () -> assertThat(CLiterals.string(zeros129))
                        .isEqualTo("\"" + "\\000".repeat(128) + "\" \"\\000\""));
    }

    @Test
    @DisplayName("Java strings encode as strict UTF-8 and reject lone surrogates")
    void encodesStrictUtf8() {
        assertAll(
                () -> assertThat(CLiterals.string("😀"))
                        .isEqualTo("\"\\360\\237\\230\\200\""),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> CLiterals.string("abc\uD800"))
                        .withMessage("value contains a lone surrogate U+D800 at index 3"));
    }

    @Test
    @DisplayName("integer spellings avoid oversized signed tokens and preserve UINT64 patterns")
    void spellsIntegers() {
        assertAll(
                () -> assertThat(CLiterals.integer(CIntType.INT32, Integer.MIN_VALUE))
                        .isEqualTo("(-2147483647 - 1)"),
                () -> assertThat(CLiterals.integer(CIntType.INT64, Long.MIN_VALUE))
                        .isEqualTo("(-INT64_C(9223372036854775807) - 1)"),
                () -> assertThat(CLiterals.integer(CIntType.INT64, -1)).isEqualTo("(-INT64_C(1))"),
                () -> assertThat(CLiterals.integer(CIntType.UINT64, -1))
                        .isEqualTo("UINT64_C(18446744073709551615)"),
                () -> assertThat(CLiterals.integer(CIntType.UINT32, 4_294_967_295L))
                        .isEqualTo("UINT32_C(4294967295)"),
                () -> assertThat(CLiterals.integer(CIntType.INT8, -128)).isEqualTo("(-128)"),
                () -> assertThat(CLiterals.integer(CIntType.INT16, 0)).isEqualTo("0"));
    }

    @Test
    @DisplayName("out-of-range integer values are rejected with the selected C type")
    void rejectsOutOfRangeIntegers() {
        assertAll(
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> CLiterals.integer(CIntType.UINT32, -1))
                        .withMessage("-1 is out of range for uint32_t"),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> CLiterals.integer(CIntType.INT8, 128))
                        .withMessage("128 is out of range for int8_t"),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> CLiterals.integer(CIntType.UINT8, 256))
                        .withMessage("256 is out of range for uint8_t"));
    }

    @Test
    @DisplayName("double spellings preserve finite edges, infinities and NaN payloads")
    void spellsDoubles() {
        assertAll(
                () -> assertThat(CLiterals.doubleLiteral(-0.0)).isEqualTo("(-0x0.0p0)"),
                () -> assertThat(CLiterals.doubleLiteral(Double.MIN_VALUE))
                        .isEqualTo("0x0.0000000000001p-1022"),
                () -> assertThat(CLiterals.doubleLiteral(3.0)).isEqualTo("0x1.8p1"),
                () -> assertThat(CLiterals.doubleLiteral(Double.NaN)).isEqualTo("((double)NAN)"),
                () -> assertThat(CLiterals.doubleLiteral(Double.longBitsToDouble(0xFFF8_0000_0000_0000L)))
                        .isEqualTo("an_f64_from_bits(UINT64_C(0xFFF8000000000000))"),
                () -> assertThat(CLiterals.doubleLiteral(Double.NEGATIVE_INFINITY))
                        .isEqualTo("(-(double)INFINITY)"),
                () -> assertThat(CLiterals.doubleLiteral(Double.POSITIVE_INFINITY))
                        .isEqualTo("((double)INFINITY)"));
    }

    @Test
    @DisplayName("float spellings preserve finite edges, infinities and NaN payloads")
    void spellsFloats() {
        assertAll(
                () -> assertThat(CLiterals.floatLiteral(Float.MIN_VALUE)).isEqualTo("0x0.000002p-126f"),
                () -> assertThat(CLiterals.floatLiteral(-1.5f)).isEqualTo("(-0x1.8p0f)"),
                () -> assertThat(CLiterals.floatLiteral(Float.intBitsToFloat(0x7F80_0001)))
                        .isEqualTo("an_f32_from_bits(UINT32_C(0x7F800001))"),
                () -> assertThat(CLiterals.floatLiteral(Float.NaN)).isEqualTo("NAN"),
                () -> assertThat(CLiterals.floatLiteral(Float.POSITIVE_INFINITY)).isEqualTo("INFINITY"),
                () -> assertThat(CLiterals.floatLiteral(Float.NEGATIVE_INFINITY)).isEqualTo("(-INFINITY)"));
    }

    @Test
    @DisplayName("literal output is ASCII for arbitrary bytes and representative numbers")
    void emitsAsciiOnly() {
        final byte[] bytes = new byte[256];
        for (int index = 0; index < bytes.length; index++) {
            bytes[index] = (byte) index;
        }
        final String output = CLiterals.string(bytes) + CLiterals.integer(CIntType.UINT64, -1)
                + CLiterals.doubleLiteral(Double.longBitsToDouble(0x7FF8_0000_0000_0001L));

        assertThat(output.chars()).allMatch(character -> character >= 0x20 && character <= 0x7E);
    }

    @Test
    @DisplayName("reference arguments are rejected by name")
    void rejectsNulls() {
        assertAll(
                () -> assertThatNullPointerException().isThrownBy(() -> CLiterals.string((String) null))
                        .withMessage("value"),
                () -> assertThatNullPointerException().isThrownBy(() -> CLiterals.string((byte[]) null))
                        .withMessage("bytes"),
                () -> assertThatNullPointerException().isThrownBy(() -> CLiterals.integer(null, 0))
                        .withMessage("type"));
    }

    /**
     * Applies the specification table independently for one byte.
     *
     * @param value the unsigned byte
     * @param character whether the context is a character constant
     * @return the literal expected escape spelling
     */
    @NotNull
    private static String expectedEscape(final int value, final boolean character) {
        return switch (value) {
            case '\t' -> "\\t";
            case '\n' -> "\\n";
            case '\r' -> "\\r";
            case '"' -> character ? "\"" : "\\\"";
            case '\'' -> character ? "\\'" : "'";
            case '\\' -> "\\\\";
            case '?' -> "\\?";
            default -> {
                if (value >= 0x20 && value <= 0x7E) {
                    yield Character.toString(value);
                }
                final byte[] octal = {
                        (byte) ('0' + (value >>> 6 & 0x7)),
                        (byte) ('0' + (value >>> 3 & 0x7)),
                        (byte) ('0' + (value & 0x7))};
                yield "\\" + new String(octal, StandardCharsets.US_ASCII);
            }
        };
    }
}
