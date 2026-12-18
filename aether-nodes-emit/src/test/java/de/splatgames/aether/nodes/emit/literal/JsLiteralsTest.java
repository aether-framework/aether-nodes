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

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies JavaScript literal safety, numeric spellings and reserved-name escaping.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class JsLiteralsTest {

    /**
     * Complete ordinary plus strict-mode reserved word set.
     */
    private static final List<String> RESERVED = List.of(
            "await", "break", "case", "catch", "class", "const", "continue", "debugger", "default", "delete", "do",
            "else", "enum", "export", "extends", "false", "finally", "for", "function", "if", "import", "in",
            "instanceof", "new", "null", "return", "super", "switch", "this", "throw", "true", "try", "typeof",
            "var", "void", "while", "with", "yield", "let", "static", "implements", "interface", "package",
            "private", "protected", "public");

    @Test
    @DisplayName("strings escape strict-mode and HTML script hazards without legacy octal syntax")
    void escapesStrings() {
        assertAll(
                () -> assertThat(JsLiterals.string("</script>")).isEqualTo("\"<\\/script>\""),
                () -> assertThat(JsLiterals.string("<!-- x")).isEqualTo("\"\\x3C!-- x\""),
                () -> assertThat(JsLiterals.string("<")).isEqualTo("\"<\""),
                () -> assertThat(JsLiterals.string("<!-")).isEqualTo("\"<!-\""),
                () -> assertThat(JsLiterals.string("\u0000" + "1")).isEqualTo("\"\\x001\""),
                () -> assertThat(JsLiterals.string("\u000B")).isEqualTo("\"\\v\""),
                () -> assertThat(JsLiterals.string("\u2028\u2029"))
                        .isEqualTo("\"\\u2028\\u2029\""),
                () -> assertThat(JsLiterals.string("'`")).isEqualTo("\"'`\""),
                () -> assertThat(JsLiterals.string("😀", true))
                        .isEqualTo("\"\\uD83D\\uDE00\""),
                () -> assertThat(JsLiterals.string("\uD800")).isEqualTo("\"\\uD800\""));
    }

    @Test
    @DisplayName("numbers and big integers preserve signs and exact edge values")
    void spellsNumbers() {
        assertAll(
                () -> assertThat(JsLiterals.number(Double.NaN)).isEqualTo("NaN"),
                () -> assertThat(JsLiterals.number(Double.POSITIVE_INFINITY)).isEqualTo("Infinity"),
                () -> assertThat(JsLiterals.number(Double.NEGATIVE_INFINITY)).isEqualTo("(-Infinity)"),
                () -> assertThat(JsLiterals.number(-0.0)).isEqualTo("(-0.0)"),
                () -> assertThat(JsLiterals.number(Double.MIN_VALUE)).isEqualTo("4.9E-324"),
                () -> assertThat(JsLiterals.number(0.1)).isEqualTo("0.1"),
                () -> assertThat(JsLiterals.bigInt(0)).isEqualTo("0n"),
                () -> assertThat(JsLiterals.bigInt(-5)).isEqualTo("(-5n)"),
                () -> assertThat(JsLiterals.bigInt(Long.MIN_VALUE))
                        .isEqualTo("(-9223372036854775808n)"));
    }

    @Test
    @DisplayName("reserved-word table contains all 46 words and leaves contextual names ordinary")
    void recognizesReservedWords() {
        for (final String word : RESERVED) {
            assertThat(JsLiterals.isReservedWord(word)).as(word).isTrue();
        }
        assertAll(
                () -> assertThat(JsLiterals.isReservedWord("async")).isFalse(),
                () -> assertThat(JsLiterals.isReservedWord("of")).isFalse(),
                () -> assertThat(JsLiterals.isReservedWord("get")).isFalse());
    }

    @Test
    @DisplayName("identifiers escape reserved globals invisibles and invalid starts injectively")
    void escapesIdentifiers() {
        final String unchanged = new String("async");
        assertAll(
                () -> assertThat(JsLiterals.identifier(unchanged)).isSameAs(unchanged),
                () -> assertThat(JsLiterals.identifier("NaN")).isEqualTo("NaN$"),
                () -> assertThat(JsLiterals.identifier("Infinity")).isEqualTo("Infinity$"),
                () -> assertThat(JsLiterals.identifier("undefined")).isEqualTo("undefined$"),
                () -> assertThat(JsLiterals.identifier("arguments")).isEqualTo("arguments$"),
                () -> assertThat(JsLiterals.identifier("eval")).isEqualTo("eval$"),
                () -> assertThat(JsLiterals.identifier("let")).isEqualTo("let$"),
                () -> assertThat(JsLiterals.identifier("a\u200Db")).isEqualTo("a$200D$b"),
                () -> assertThat(JsLiterals.identifier("2nd")).isEqualTo("$32$nd"),
                () -> assertThat(JsLiterals.identifier("$")).isEqualTo("$$"));
    }

    @Test
    @DisplayName("string and name methods reject null values by name")
    @SuppressWarnings("NullAway")
    void rejectsNulls() {
        assertAll(
                () -> assertThatNullPointerException().isThrownBy(() -> JsLiterals.string(null))
                        .withMessage("value"),
                () -> assertThatNullPointerException().isThrownBy(() -> JsLiterals.string(null, true))
                        .withMessage("value"),
                () -> assertThatNullPointerException().isThrownBy(() -> JsLiterals.isReservedWord(null))
                        .withMessage("word"),
                () -> assertThatNullPointerException().isThrownBy(() -> JsLiterals.identifier(null))
                        .withMessage("name"));
    }
}
