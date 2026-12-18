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

import com.code_intelligence.jazzer.api.FuzzedDataProvider;
import com.code_intelligence.jazzer.junit.FuzzTest;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Fuzzes Java string spelling against an independent escape decoder.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class JavaLiteralsFuzzTest {

    @FuzzTest
    @DisplayName("Java string and split-expression spellings round-trip arbitrary UTF-16")
    void stringRoundTrips(@NotNull final FuzzedDataProvider data) {
        final boolean asciiOnly = data.consumeBoolean();
        final String value = data.consumeRemainingAsString();
        final String literal = JavaLiterals.string(value, asciiOnly);
        final String decoded = decodeLiteral(literal);
        if (!decoded.equals(value)) {
            throw new AssertionError("Java string spelling did not round-trip");
        }
        if (literal.indexOf('\n') >= 0 || literal.indexOf('\r') >= 0) {
            throw new AssertionError("Java string spelling contains a raw line terminator");
        }
        if (asciiOnly && !isAscii(literal)) {
            throw new AssertionError("ASCII-only Java spelling contains a non-ASCII unit");
        }

        final String expression = JavaLiterals.stringExpression(value, asciiOnly);
        if (!decodeExpression(expression).equals(value)) {
            throw new AssertionError("Java split expression did not round-trip");
        }
    }

    @Test
    @DisplayName("the test decoder applies Unicode translation and rejects lexical hazards it creates")
    void decoderAppliesPrelexicalUnicodeEscapes() {
        final String unicodeA = "\"\\" + "u0041\"";
        final String lineEscape = "\"\\" + "u000A\"";
        final String quoteEscape = "\"\\" + "u0022\"";

        assertThat(decodeLiteral(unicodeA)).isEqualTo("A");
        assertThat(decodeLiteral(JavaLiterals.string("\\u0041"))).isEqualTo("\\u0041");
        assertThatThrownBy(() -> decodeLiteral(lineEscape))
                .isInstanceOf(AssertionError.class)
                .hasMessage("pre-lexical Unicode escape created a raw line terminator");
        assertThatThrownBy(() -> decodeLiteral(quoteEscape))
                .isInstanceOf(AssertionError.class)
                .hasMessage("pre-lexical Unicode escape created an unescaped quotation mark");
    }

    /**
     * Decodes either one literal or all literal arguments of the fixed join expression.
     *
     * @param expression the production spelling
     * @return the concatenated UTF-16 value
     */
    @NotNull
    static String decodeExpression(@NotNull final String expression) {
        if (expression.startsWith("\"")) {
            return decodeLiteral(expression);
        }
        final String prefix = "java.lang.String.join(\"\", ";
        if (!expression.startsWith(prefix) || !expression.endsWith(")")) {
            throw new AssertionError("unexpected Java expression shape");
        }
        final StringBuilder result = new StringBuilder();
        int index = prefix.length();
        while (index < expression.length() - 1) {
            final int end = literalEnd(expression, index);
            final String sourcePart = expression.substring(index, end);
            final String part = decodeLiteral(sourcePart);
            if (!JavaLiterals.fitsConstant(part)) {
                throw new AssertionError("split expression contains an oversized part");
            }
            result.append(part);
            index = end;
            if (index < expression.length() - 1) {
                if (!expression.startsWith(", ", index)) {
                    throw new AssertionError("unexpected Java expression separator");
                }
                index += 2;
            }
        }
        return result.toString();
    }

    /**
     * Finds the exclusive end of one generated Java literal.
     *
     * @param source the containing expression
     * @param start the opening quotation mark
     * @return the index after the closing quotation mark
     */
    private static int literalEnd(@NotNull final String source, final int start) {
        if (source.charAt(start) != '"') {
            throw new AssertionError("literal does not start with a quotation mark");
        }
        for (int index = start + 1; index < source.length(); index++) {
            if (source.charAt(index) == '\\') {
                final char escape = source.charAt(index + 1);
                index += switch (escape) {
                    case 'u' -> 5;
                    case '1' -> 3;
                    default -> 1;
                };
            } else if (source.charAt(index) == '"') {
                return index + 1;
            }
        }
        throw new AssertionError("unterminated generated Java literal");
    }

    /**
     * Decodes the restricted Java escape vocabulary emitted by production code after the Java pre-lexical pass.
     *
     * @param literal one complete double-quoted literal
     * @return the represented UTF-16 value
     */
    @NotNull
    static String decodeLiteral(@NotNull final String literal) {
        final String source = translateUnicodeEscapes(literal);
        if (source.indexOf('\n') >= 0 || source.indexOf('\r') >= 0) {
            throw new AssertionError("pre-lexical Unicode escape created a raw line terminator");
        }
        if (source.length() < 2 || source.charAt(0) != '"' || source.charAt(source.length() - 1) != '"') {
            throw new AssertionError("invalid generated Java literal delimiters");
        }
        final StringBuilder result = new StringBuilder(source.length());
        for (int index = 1; index < source.length() - 1; index++) {
            final char character = source.charAt(index);
            if (character == '"') {
                throw new AssertionError("pre-lexical Unicode escape created an unescaped quotation mark");
            }
            if (character != '\\') {
                result.append(character);
                continue;
            }
            if (index + 1 >= source.length() - 1) {
                throw new AssertionError("escape runs into the closing quotation mark");
            }
            final char escape = source.charAt(++index);
            switch (escape) {
                case 'b' -> result.append('\b');
                case 't' -> result.append('\t');
                case 'n' -> result.append('\n');
                case 'f' -> result.append('\f');
                case 'r' -> result.append('\r');
                case '"' -> result.append('"');
                case '\'' -> result.append('\'');
                case '\\' -> result.append('\\');
                case '1' -> {
                    if (!source.startsWith("34", index + 1)) {
                        throw new AssertionError("unexpected Java octal escape");
                    }
                    result.append('\\');
                    index += 2;
                }
                case 'u' -> {
                    final int codeUnit = Integer.parseInt(source, index + 1, index + 5, 16);
                    result.append((char) codeUnit);
                    index += 4;
                }
                default -> throw new AssertionError("unexpected Java escape: " + escape);
            }
        }
        return result.toString();
    }

    /**
     * Applies Java's Unicode-escape translation, including the even-backslash eligibility rule.
     *
     * @param source raw Java source text
     * @return text after eligible Unicode escapes have been translated
     */
    @NotNull
    private static String translateUnicodeEscapes(@NotNull final String source) {
        final StringBuilder translated = new StringBuilder(source.length());
        int index = 0;
        int backslashRun = 0;
        while (index < source.length()) {
            final char character = source.charAt(index);
            if (character == '\\' && backslashRun % 2 == 0) {
                int firstHex = index + 1;
                while (firstHex < source.length() && source.charAt(firstHex) == 'u') {
                    firstHex++;
                }
                if (firstHex > index + 1 && hasFourHexDigits(source, firstHex)) {
                    final char translatedCharacter = (char) Integer.parseInt(source, firstHex, firstHex + 4, 16);
                    translated.append(translatedCharacter);
                    backslashRun = translatedCharacter == '\\' ? backslashRun + 1 : 0;
                    index = firstHex + 4;
                    continue;
                }
            }
            translated.append(character);
            backslashRun = character == '\\' ? backslashRun + 1 : 0;
            index++;
        }
        return translated.toString();
    }

    /**
     * Checks whether four UTF-16 units beginning at an index are hexadecimal digits.
     *
     * @param source raw Java source text
     * @param firstHex index of the first candidate digit
     * @return whether exactly four hexadecimal digits are available
     */
    private static boolean hasFourHexDigits(@NotNull final String source, final int firstHex) {
        if (firstHex + 4 > source.length()) {
            return false;
        }
        for (int index = firstHex; index < firstHex + 4; index++) {
            final char digit = source.charAt(index);
            if (!((digit >= '0' && digit <= '9')
                    || (digit >= 'a' && digit <= 'f')
                    || (digit >= 'A' && digit <= 'F'))) {
                return false;
            }
        }
        return true;
    }

    /**
     * Tests that every UTF-16 unit is ASCII.
     *
     * @param text the generated text
     * @return whether every unit is below U+0080
     */
    private static boolean isAscii(@NotNull final String text) {
        for (int index = 0; index < text.length(); index++) {
            if (text.charAt(index) >= 0x80) {
                return false;
            }
        }
        return true;
    }
}
