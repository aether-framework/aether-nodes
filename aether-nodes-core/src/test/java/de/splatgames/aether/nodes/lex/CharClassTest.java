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

package de.splatgames.aether.nodes.lex;

import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies exact character-class membership, composition and bounded descriptions.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class CharClassTest {

    @Test
    @DisplayName("ASCII constants contain exactly their literal members")
    void exposesExactAsciiMembership() {
        assertAll(
                () -> assertAsciiMembers(CharClass.ASCII_DIGIT, "0123456789"),
                () -> assertAsciiMembers(CharClass.ASCII_HEX_DIGIT, "0123456789ABCDEFabcdef"),
                () -> assertAsciiMembers(CharClass.ASCII_OCT_DIGIT, "01234567"),
                () -> assertAsciiMembers(CharClass.ASCII_BIN_DIGIT, "01"),
                () -> assertAsciiMembers(CharClass.ASCII_LETTER,
                        "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz"),
                () -> assertAsciiMembers(CharClass.ASCII_IDENT_START,
                        "ABCDEFGHIJKLMNOPQRSTUVWXYZ_abcdefghijklmnopqrstuvwxyz"),
                () -> assertAsciiMembers(CharClass.ASCII_IDENT_PART,
                        "0123456789ABCDEFGHIJKLMNOPQRSTUVWXYZ_abcdefghijklmnopqrstuvwxyz"),
                () -> assertAsciiMembers(CharClass.HORIZONTAL_SPACE, "\t "),
                () -> assertAsciiMembers(CharClass.LINE_TERMINATOR, "\n\r"));
    }

    @Test
    @DisplayName("Unicode and Java identifier classes exclude ignorable and vertical tilde profiles")
    void exposesExactIdentifierProfiles() {
        assertAll(
                () -> assertThat(CharClass.UNICODE_ID_START.contains('A')).isTrue(),
                () -> assertThat(CharClass.UNICODE_ID_START.contains('_')).isFalse(),
                () -> assertThat(CharClass.UNICODE_ID_START.contains(0x2E2F)).isFalse(),
                () -> assertThat(CharClass.UNICODE_ID_CONTINUE.contains('0')).isTrue(),
                () -> assertThat(CharClass.UNICODE_ID_CONTINUE.contains(0x0000)).isFalse(),
                () -> assertThat(CharClass.UNICODE_ID_CONTINUE.contains(0xFEFF)).isFalse(),
                () -> assertThat(CharClass.UNICODE_ID_CONTINUE.contains(0x2E2F)).isFalse(),
                () -> assertThat(CharClass.JAVA_IDENT_START.contains('$')).isTrue(),
                () -> assertThat(CharClass.JAVA_IDENT_PART.contains('$')).isTrue(),
                () -> assertThat(CharClass.JAVA_IDENT_PART.contains(0x200D)).isFalse());
    }

    @Test
    @DisplayName("Pattern whitespace follows the fixed Unicode eleven-code-point set")
    void exposesPatternWhiteSpace() {
        assertAll(
                () -> assertThat(CharClass.PATTERN_WHITE_SPACE.contains(0x0009)).isTrue(),
                () -> assertThat(CharClass.PATTERN_WHITE_SPACE.contains(0x000D)).isTrue(),
                () -> assertThat(CharClass.PATTERN_WHITE_SPACE.contains(0x0020)).isTrue(),
                () -> assertThat(CharClass.PATTERN_WHITE_SPACE.contains(0x0085)).isTrue(),
                () -> assertThat(CharClass.PATTERN_WHITE_SPACE.contains(0x2028)).isTrue(),
                () -> assertThat(CharClass.PATTERN_WHITE_SPACE.contains(0x00A0)).isFalse(),
                () -> assertThat(CharClass.PATTERN_WHITE_SPACE.contains(0x001C)).isFalse());
    }

    @Test
    @DisplayName("text flow controls include embedding override and isolate controls only")
    void exposesTextFlowControls() {
        assertAll(
                () -> assertThat(CharClass.TEXT_FLOW_CONTROL.contains(0x202A)).isTrue(),
                () -> assertThat(CharClass.TEXT_FLOW_CONTROL.contains(0x202E)).isTrue(),
                () -> assertThat(CharClass.TEXT_FLOW_CONTROL.contains(0x2066)).isTrue(),
                () -> assertThat(CharClass.TEXT_FLOW_CONTROL.contains(0x2069)).isTrue(),
                () -> assertThat(CharClass.TEXT_FLOW_CONTROL.contains(0x200E)).isFalse(),
                () -> assertThat(CharClass.TEXT_FLOW_CONTROL.contains(0x061C)).isFalse());
    }

    @Test
    @DisplayName("all classes reject EOF negative and out-of-Unicode values before predicates")
    void rejectsValuesOutsideUnicodeDomain() {
        final AtomicInteger calls = new AtomicInteger();
        final CharClass matching = CharClass.matching("counted", codePoint -> {
            calls.incrementAndGet();
            return true;
        });
        final int constructionCalls = calls.get();

        assertAll(
                () -> assertThat(matching.contains(-1)).isFalse(),
                () -> assertThat(matching.contains(Integer.MIN_VALUE)).isFalse(),
                () -> assertThat(matching.contains(0x110000)).isFalse(),
                () -> assertThat(matching.contains(Integer.MAX_VALUE)).isFalse(),
                () -> assertThat(calls).hasValue(constructionCalls),
                () -> assertThat(CharClass.UNICODE_ID_START.contains(-1)).isFalse(),
                () -> assertThat(CharClass.NONE.contains(Integer.MAX_VALUE)).isFalse());
    }

    @Test
    @DisplayName("finite factories handle empty strings lone surrogates and inclusive ranges")
    void buildsFiniteClasses() {
        final CharClass empty = CharClass.of("");
        final CharClass surrogate = CharClass.of(String.valueOf((char) 0xD800));
        final CharClass range = CharClass.range(0x41, 0x43);

        assertAll(
                () -> assertThat(empty).isNotSameAs(CharClass.NONE),
                () -> assertThat(empty.isAsciiOnly()).isTrue(),
                () -> assertThat(surrogate.contains(0xD800)).isTrue(),
                () -> assertThat(surrogate.isAsciiOnly()).isFalse(),
                () -> assertThat(range.contains('A')).isTrue(),
                () -> assertThat(range.contains('C')).isTrue(),
                () -> assertThat(range.contains('D')).isFalse(),
                () -> assertThat(range).hasToString("[U+0041..U+0043]"),
                () -> assertThatNullPointerException().isThrownBy(() -> CharClass.of(null))
                        .withMessage("chars"));
    }

    @Test
    @DisplayName("range factory rejects invalid endpoints")
    void rejectsInvalidRanges() {
        assertAll(
                () -> assertThatIllegalArgumentException().isThrownBy(() -> CharClass.range(-1, 5)),
                () -> assertThatIllegalArgumentException().isThrownBy(() -> CharClass.range(0x41, 0x40)),
                () -> assertThatIllegalArgumentException().isThrownBy(() -> CharClass.range(0, 0x110000)));
    }

    @Test
    @DisplayName("union and difference have literal set behavior")
    void composesClasses() {
        final CharClass letters = CharClass.of("abc");
        final CharClass suffix = CharClass.of("bcx");
        final CharClass union = letters.or(suffix);
        final CharClass difference = union.minus(suffix);

        assertAll(
                () -> assertThat(union.contains('a')).isTrue(),
                () -> assertThat(union.contains('x')).isTrue(),
                () -> assertThat(difference.contains('a')).isTrue(),
                () -> assertThat(difference.contains('b')).isFalse(),
                () -> assertThat(CharClass.NONE.or(letters).contains('c')).isTrue(),
                () -> assertThat(letters.minus(letters).contains('a')).isFalse(),
                () -> assertThatNullPointerException().isThrownBy(() -> letters.or(null))
                        .withMessage("other"),
                () -> assertThatNullPointerException().isThrownBy(() -> letters.minus(null))
                        .withMessage("other"));
    }

    @Test
    @DisplayName("composition combines predicate-backed non-ASCII membership")
    void composesNonAsciiPredicates() {
        final CharClass union = CharClass.UNICODE_ID_START.or(CharClass.TEXT_FLOW_CONTROL);
        final CharClass difference = CharClass.UNICODE_ID_CONTINUE.minus(CharClass.UNICODE_ID_START);
        final CharClass literalDifference = CharClass.of("é").minus(CharClass.UNICODE_ID_START);

        assertAll(
                () -> assertThat(union.contains(0x202A)).isTrue(),
                () -> assertThat(union.contains(0x00C0)).isTrue(),
                () -> assertThat(difference.contains(0x0660)).isTrue(),
                () -> assertThat(difference.contains(0x00C0)).isFalse(),
                () -> assertThat(literalDifference.contains(0x00E9)).isFalse());
    }

    @Test
    @DisplayName("matching validates inputs probes ASCII and propagates predicate failures")
    void wrapsUserPredicate() {
        final IllegalStateException failure = new IllegalStateException("predicate failed");
        final CharClass throwing = CharClass.matching("throwing", codePoint -> {
            if (codePoint >= 128) {
                throw failure;
            }
            return codePoint == 'x';
        });

        assertAll(
                () -> assertThat(throwing.contains('x')).isTrue(),
                () -> assertThatThrownBy(() -> throwing.contains(0x100)).isSameAs(failure),
                () -> assertThatIllegalArgumentException().isThrownBy(() -> CharClass.matching("  ", ignored -> true))
                        .withMessageContaining("blank"),
                () -> assertThatNullPointerException().isThrownBy(() -> CharClass.matching(null, ignored -> true))
                        .withMessage("name"),
                () -> assertThatNullPointerException().isThrownBy(() -> CharClass.matching("x", null))
                        .withMessage("codePoints"));
    }

    @Test
    @DisplayName("ASCII-only reporting distinguishes bitmap and predicate-backed classes")
    void reportsAsciiRepresentation() {
        assertAll(
                () -> assertThat(CharClass.NONE.isAsciiOnly()).isTrue(),
                () -> assertThat(CharClass.ASCII_DIGIT.isAsciiOnly()).isTrue(),
                () -> assertThat(CharClass.ASCII_HEX_DIGIT.isAsciiOnly()).isTrue(),
                () -> assertThat(CharClass.ASCII_OCT_DIGIT.isAsciiOnly()).isTrue(),
                () -> assertThat(CharClass.ASCII_BIN_DIGIT.isAsciiOnly()).isTrue(),
                () -> assertThat(CharClass.ASCII_LETTER.isAsciiOnly()).isTrue(),
                () -> assertThat(CharClass.ASCII_IDENT_START.isAsciiOnly()).isTrue(),
                () -> assertThat(CharClass.ASCII_IDENT_PART.isAsciiOnly()).isTrue(),
                () -> assertThat(CharClass.HORIZONTAL_SPACE.isAsciiOnly()).isTrue(),
                () -> assertThat(CharClass.LINE_TERMINATOR.isAsciiOnly()).isTrue(),
                () -> assertThat(CharClass.PATTERN_WHITE_SPACE.isAsciiOnly()).isFalse(),
                () -> assertThat(CharClass.UNICODE_ID_START.isAsciiOnly()).isFalse(),
                () -> assertThat(CharClass.UNICODE_ID_CONTINUE.isAsciiOnly()).isFalse(),
                () -> assertThat(CharClass.JAVA_IDENT_START.isAsciiOnly()).isFalse(),
                () -> assertThat(CharClass.JAVA_IDENT_PART.isAsciiOnly()).isFalse(),
                () -> assertThat(CharClass.TEXT_FLOW_CONTROL.isAsciiOnly()).isFalse(),
                () -> assertThat(CharClass.of("abc").isAsciiOnly()).isTrue(),
                () -> assertThat(CharClass.range('A', 'Z').isAsciiOnly()).isTrue(),
                () -> assertThat(CharClass.range(0x80, 0x81).isAsciiOnly()).isFalse(),
                () -> assertThat(CharClass.matching("none", ignored -> false).isAsciiOnly()).isFalse());
    }

    @Test
    @DisplayName("descriptions retain forms and cap opaque names at sixty-four units")
    void rendersBoundedNames() {
        final String longName = "x".repeat(80);
        final CharClass named = CharClass.matching(longName, ignored -> false);

        assertAll(
                () -> assertThat(CharClass.ASCII_DIGIT).hasToString("ASCII_DIGIT"),
                () -> assertThat(CharClass.of("ab")).hasToString("of(\"ab\")"),
                () -> assertThat(CharClass.of("\"")).hasToString("of(\"\\\"\")"),
                () -> assertThat(CharClass.of("a").or(CharClass.of("b"))).hasToString(
                        "(of(\"a\") | of(\"b\"))"),
                () -> assertThat(CharClass.of("ab").minus(CharClass.of("b"))).hasToString(
                        "(of(\"ab\") - of(\"b\"))"),
                () -> assertThat(named.toString()).hasSize(64).endsWith("..."));
    }

    /**
     * Asserts exact membership over all ASCII code points.
     *
     * @param chars the class under test
     * @param members the literal exact member string
     */
    private static void assertAsciiMembers(@NotNull final CharClass chars, @NotNull final String members) {
        for (int codePoint = 0; codePoint < 128; codePoint++) {
            assertThat(chars.contains(codePoint))
                    .as("U+%04X", codePoint)
                    .isEqualTo(members.indexOf(codePoint) >= 0);
        }
    }
}
