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
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies Java literal spellings, constant limits and numeric raw-bit cases.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class JavaLiteralsTest {

    @Test
    @DisplayName("string escapes lexical hazards controls invisibles and lone surrogates")
    void escapesStrings() {
        final String surrogateBackslashU = "\uD800" + "\\u";
        assertAll(
                () -> assertThat(JavaLiterals.string("\\u0041")).isEqualTo("\"\\\\u0041\""),
                () -> assertThat(JavaLiterals.string("\n\r\"\\")).isEqualTo("\"\\n\\r\\\"\\\\\""),
                () -> assertThat(JavaLiterals.string("\u0000")).isEqualTo("\"\\u0000\""),
                () -> assertThat(JavaLiterals.string("\uD83D\uDE00")).isEqualTo("\"😀\""),
                () -> assertThat(JavaLiterals.string("\uD83D\uDE00", true))
                        .isEqualTo("\"\\uD83D\\uDE00\""),
                () -> assertThat(JavaLiterals.string("\uD800")).isEqualTo("\"\\uD800\""),
                () -> assertThat(JavaLiterals.string(surrogateBackslashU))
                        .isEqualTo("\"\\uD800\\134u\""),
                () -> assertThat(JavaLiterals.string("\uDE00\uD83D"))
                        .isEqualTo("\"\\uDE00\\uD83D\""),
                () -> assertThat(JavaLiterals.string("\\é", true)).isEqualTo("\"\\\\\\u00E9\""),
                () -> assertThat(JavaLiterals.string("\u2028\u202E\uFEFF"))
                        .isEqualTo("\"\\u2028\\u202E\\uFEFF\""));
    }

    @Test
    @DisplayName("character literals distinguish their quotation mark and accept surrogate code units")
    void escapesCharacters() {
        assertAll(
                () -> assertThat(JavaLiterals.character('\'')).isEqualTo("'\\\''"),
                () -> assertThat(JavaLiterals.character('"')).isEqualTo("'\"'"),
                () -> assertThat(JavaLiterals.character('\uD800')).isEqualTo("'\\uD800'"),
                () -> assertThat(JavaLiterals.character('é', true)).isEqualTo("'\\u00E9'"));
    }

    @Test
    @DisplayName("modified UTF-8 measurement follows the class-file encoding per UTF-16 unit")
    void measuresModifiedUtf8() {
        assertAll(
                () -> assertThat(JavaLiterals.modifiedUtf8Length("")).isZero(),
                () -> assertThat(JavaLiterals.modifiedUtf8Length("\u0000")).isEqualTo(2),
                () -> assertThat(JavaLiterals.modifiedUtf8Length("a")).isEqualTo(1),
                () -> assertThat(JavaLiterals.modifiedUtf8Length("é")).isEqualTo(2),
                () -> assertThat(JavaLiterals.modifiedUtf8Length("€")).isEqualTo(3),
                () -> assertThat(JavaLiterals.modifiedUtf8Length("😀")).isEqualTo(6),
                () -> assertThat(JavaLiterals.modifiedUtf8Length("\uD800")).isEqualTo(3));
    }

    @Test
    @DisplayName("fitsConstant enforces both javac source and class-file byte boundaries")
    void checksConstantBoundaries() {
        final String unitsAtLimit = "a".repeat(65_534);
        final String unitsOverLimit = "a".repeat(65_535);
        final String bytesAtLimit = "\u0000".repeat(32_767) + 'a';
        final String bytesOverLimit = "\u0000".repeat(32_768);

        assertAll(
                () -> assertThat(JavaLiterals.fitsConstant("")).isTrue(),
                () -> assertThat(JavaLiterals.fitsConstant(unitsAtLimit)).isTrue(),
                () -> assertThat(JavaLiterals.fitsConstant(unitsOverLimit)).isFalse(),
                () -> assertThat(JavaLiterals.fitsConstant(bytesAtLimit)).isTrue(),
                () -> assertThat(JavaLiterals.fitsConstant(bytesOverLimit)).isFalse());
    }

    @Test
    @DisplayName("stringExpression greedily splits on both constant bounds without splitting pairs")
    void splitsOversizedStrings() {
        final String ascii = "a".repeat(65_535);
        final String zeroes = "\u0000".repeat(32_768);
        final String accents = "é".repeat(70_000);
        final String faces = "😀".repeat(21_845);

        assertAll(
                () -> assertThat(JavaLiterals.stringExpression("")).isEqualTo("\"\""),
                () -> assertThat(JavaLiterals.stringExpression(ascii))
                        .isEqualTo("java.lang.String.join(\"\", \"" + "a".repeat(65_534) + "\", \"a\")"),
                () -> assertThat(JavaLiterals.stringExpression(zeroes))
                        .isEqualTo("java.lang.String.join(\"\", \"" + "\\u0000".repeat(32_767)
                                + "\", \"\\u0000\")"),
                () -> assertThat(JavaLiterals.stringExpression(accents))
                        .isEqualTo("java.lang.String.join(\"\", \"" + "é".repeat(32_767) + "\", \""
                                + "é".repeat(32_767) + "\", \"" + "é".repeat(4_466) + "\")"),
                () -> assertThat(JavaLiterals.stringExpression(faces))
                        .isEqualTo("java.lang.String.join(\"\", \"" + "😀".repeat(10_922) + "\", \""
                                + "😀".repeat(10_922) + "\", \"😀\")"));
    }

    @Test
    @DisplayName("ASCII-only split expressions preserve oversized non-ASCII values")
    void splitsOversizedAsciiOnlyStrings() {
        final String accents = "é".repeat(70_000);
        final String expression = JavaLiterals.stringExpression(accents, true);

        assertAll(
                () -> assertThat(expression).startsWith("java.lang.String.join(\"\", "),
                () -> assertThat(expression).doesNotContain("é"),
                () -> assertThat(JavaLiteralsFuzzTest.decodeExpression(expression)).isEqualTo(accents));
    }

    @Test
    @DisplayName("integral literals parenthesize every negative value")
    void spellsIntegralValues() {
        assertAll(
                () -> assertThat(JavaLiterals.intLiteral(0)).isEqualTo("0"),
                () -> assertThat(JavaLiterals.intLiteral(-1)).isEqualTo("(-1)"),
                () -> assertThat(JavaLiterals.intLiteral(Integer.MIN_VALUE)).isEqualTo("(-2147483648)"),
                () -> assertThat(JavaLiterals.longLiteral(0)).isEqualTo("0L"),
                () -> assertThat(JavaLiterals.longLiteral(-1)).isEqualTo("(-1L)"),
                () -> assertThat(JavaLiterals.longLiteral(Long.MIN_VALUE))
                        .isEqualTo("(-9223372036854775808L)"));
    }

    @Test
    @DisplayName("floating literals preserve finite signs infinities and NaN payloads")
    void spellsFloatingValues() {
        assertAll(
                () -> assertThat(JavaLiterals.doubleLiteral(-0.0)).isEqualTo("(-0.0)"),
                () -> assertThat(JavaLiterals.doubleLiteral(Double.MIN_VALUE)).isEqualTo("4.9E-324"),
                () -> assertThat(JavaLiterals.doubleLiteral(1.0E23)).isEqualTo("1.0E23"),
                () -> assertThat(JavaLiterals.doubleLiteral(Double.NaN)).isEqualTo("java.lang.Double.NaN"),
                () -> assertThat(JavaLiterals.doubleLiteral(Double.POSITIVE_INFINITY))
                        .isEqualTo("java.lang.Double.POSITIVE_INFINITY"),
                () -> assertThat(JavaLiterals.doubleLiteral(Double.longBitsToDouble(0xFFF8000000000000L)))
                        .isEqualTo("java.lang.Double.longBitsToDouble(0xFFF8000000000000L)"),
                () -> assertThat(JavaLiterals.floatLiteral(-0.0f)).isEqualTo("(-0.0F)"),
                () -> assertThat(JavaLiterals.floatLiteral(Float.NaN)).isEqualTo("java.lang.Float.NaN"),
                () -> assertThat(JavaLiterals.floatLiteral(Float.NEGATIVE_INFINITY))
                        .isEqualTo("java.lang.Float.NEGATIVE_INFINITY"),
                () -> assertThat(JavaLiterals.floatLiteral(Float.intBitsToFloat(0xFFC00001)))
                        .isEqualTo("java.lang.Float.intBitsToFloat(0xFFC00001)"));
    }

    @Test
    @DisplayName("string operations reject null values by name")
    @SuppressWarnings("NullAway")
    void rejectsNulls() {
        assertAll(
                () -> assertThatNullPointerException().isThrownBy(() -> JavaLiterals.string(null))
                        .withMessage("value"),
                () -> assertThatNullPointerException().isThrownBy(() -> JavaLiterals.string(null, true))
                        .withMessage("value"),
                () -> assertThatNullPointerException().isThrownBy(() -> JavaLiterals.stringExpression(null))
                        .withMessage("value"),
                () -> assertThatNullPointerException().isThrownBy(() -> JavaLiterals.stringExpression(null, true))
                        .withMessage("value"),
                () -> assertThatNullPointerException().isThrownBy(() -> JavaLiterals.fitsConstant(null))
                        .withMessage("value"),
                () -> assertThatNullPointerException().isThrownBy(() -> JavaLiterals.modifiedUtf8Length(null))
                        .withMessage("value"));
    }
}
