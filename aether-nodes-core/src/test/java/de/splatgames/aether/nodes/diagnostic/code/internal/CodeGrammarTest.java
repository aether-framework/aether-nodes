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

package de.splatgames.aether.nodes.diagnostic.code.internal;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies each hand-written ASCII code and lint grammar.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class CodeGrammarTest {

    @Test
    @DisplayName("prefixes contain two to four upper-case ASCII letters")
    void validatesPrefixes() {
        assertAll(
                () -> assertThat(CodeGrammar.isPrefix("MC")).isTrue(),
                () -> assertThat(CodeGrammar.isPrefix("ABCD")).isTrue(),
                () -> assertThat(CodeGrammar.isPrefix("A")).isFalse(),
                () -> assertThat(CodeGrammar.isPrefix("ABCDE")).isFalse(),
                () -> assertThat(CodeGrammar.isPrefix("M1")).isFalse(),
                () -> assertThat(CodeGrammar.isPrefix("ÄC")).isFalse(),
                () -> assertThat(CodeGrammar.isReservedPrefix("AN")).isTrue(),
                () -> assertThat(CodeGrammar.isReservedPrefix("MC")).isFalse());
    }

    @Test
    @DisplayName("namespaces and lint names use bounded lower-case hyphenated ASCII")
    void validatesLowerCaseNames() {
        assertAll(
                () -> assertThat(CodeGrammar.isNamespace("net-kit")).isTrue(),
                () -> assertThat(CodeGrammar.isNamespace("n")).isTrue(),
                () -> assertThat(CodeGrammar.isNamespace("a".repeat(32))).isTrue(),
                () -> assertThat(CodeGrammar.isNamespace("Net")).isFalse(),
                () -> assertThat(CodeGrammar.isNamespace("net_kit")).isFalse(),
                () -> assertThat(CodeGrammar.isNamespace("net-")).isFalse(),
                () -> assertThat(CodeGrammar.isNamespace("a".repeat(33))).isFalse(),
                () -> assertThat(CodeGrammar.isLintName("a1-b2")).isTrue(),
                () -> assertThat(CodeGrammar.isLintName("a".repeat(65))).isFalse(),
                () -> assertThat(CodeGrammar.isReservedNamespace("an")).isTrue(),
                () -> assertThat(CodeGrammar.isReservedNamespace("aether")).isTrue(),
                () -> assertThat(CodeGrammar.isReservedNamespace("aether-plugin")).isTrue(),
                () -> assertThat(CodeGrammar.isReservedNamespace("other")).isFalse());
    }

    @Test
    @DisplayName("identifier parts use bounded upper-case underscore-separated ASCII")
    void validatesIdentifierParts() {
        assertAll(
                () -> assertThat(CodeGrammar.isIdentifierPart("BAD_PORT2")).isTrue(),
                () -> assertThat(CodeGrammar.isIdentifierPart("A".repeat(64))).isTrue(),
                () -> assertThat(CodeGrammar.isIdentifierPart("A".repeat(65))).isFalse(),
                () -> assertThat(CodeGrammar.isIdentifier("net-kit:BAD_PORT", "net-kit")).isTrue(),
                () -> assertThat(CodeGrammar.isIdentifier("net-kit:" + "A".repeat(64), "net-kit")).isTrue(),
                () -> assertThat(CodeGrammar.isIdentifier("net-kit:" + "A".repeat(65), "net-kit")).isFalse(),
                () -> assertThat(CodeGrammar.isIdentifierPart("bad_PORT")).isFalse(),
                () -> assertThat(CodeGrammar.isIdentifierPart("BAD__PORT")).isFalse(),
                () -> assertThat(CodeGrammar.isIdentifierPart("BAD_")).isFalse(),
                () -> assertThat(CodeGrammar.isIdentifier("other:BAD_PORT", "net-kit")).isFalse());
    }

    @Test
    @DisplayName("numeric lookup ids fold only two to four ASCII prefix letters")
    void foldsNumericLookupIds() {
        assertAll(
                () -> assertThat(CodeGrammar.upperCaseNumericId("zz0001")).isEqualTo("ZZ0001"),
                () -> assertThat(CodeGrammar.upperCaseNumericId("ZZ0001")).isEqualTo("ZZ0001"),
                () -> assertThat(CodeGrammar.upperCaseNumericId("aBcD1234")).isEqualTo("ABCD1234"),
                () -> assertThat(CodeGrammar.upperCaseNumericId("zz00001")).isNull(),
                () -> assertThat(CodeGrammar.upperCaseNumericId("z0001")).isNull(),
                () -> assertThat(CodeGrammar.upperCaseNumericId("zzzzz0001")).isNull(),
                () -> assertThat(CodeGrammar.upperCaseNumericId("zz001")).isNull(),
                () -> assertThat(CodeGrammar.upperCaseNumericId("zz-kit:X")).isNull(),
                () -> assertThat(CodeGrammar.upperCaseNumericId("")).isNull(),
                () -> assertThat(CodeGrammar.upperCaseNumericId("ZZ000a")).isNull(),
                () -> assertThat(CodeGrammar.upperCaseNumericId("ZZ0O01")).isNull(),
                () -> assertThatNullPointerException().isThrownBy(() -> CodeGrammar.upperCaseNumericId(null))
                        .withMessage("value"));
    }

    @Test
    @DisplayName("numeric suffix parsing accepts only exact ASCII non-zero digits")
    void parsesNumericSuffixes() {
        assertAll(
                () -> assertThat(CodeGrammar.numericSuffix("MC0001", "MC")).isEqualTo(1),
                () -> assertThat(CodeGrammar.numericSuffix("MC9999", "MC")).isEqualTo(9_999),
                () -> assertThat(CodeGrammar.numericSuffix("MC0000", "MC")).isEqualTo(-1),
                () -> assertThat(CodeGrammar.numericSuffix("MC+123", "MC")).isEqualTo(-1),
                () -> assertThat(CodeGrammar.numericSuffix("MC٠٠٠١", "MC")).isEqualTo(-1),
                () -> assertThat(CodeGrammar.numericSuffix("mc0001", "MC")).isEqualTo(-1));
    }
}
