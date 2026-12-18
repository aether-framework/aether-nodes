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

import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;

import java.util.Objects;
import java.util.Set;

/**
 * Spells JavaScript strings, numbers, big integers and injective identifiers.
 *
 * <h2>Strings</h2>
 * Strings are double quoted, hide invisible formatting characters and are safe to embed directly inside an HTML
 * {@code script} element: neither {@code </} nor {@code <!--} occurs in the result. U+2028 and U+2029 are always
 * escaped so line mapping remains compatible with emitters that recognize only CR and LF as line breaks. ASCII-only
 * mode uses
 * ES5-compatible UTF-16 escapes rather than code-point escapes.
 * <!-- @formatter:off -->
 * {@snippet lang=java id=jsLiterals :
 * return JsLiterals.string("</script> ") + " "
 *         + JsLiterals.number(-0.0) + " "
 *         + JsLiterals.number(0.1) + " "
 *         + JsLiterals.bigInt(-5) + " "
 *         + JsLiterals.identifier("delete");
 * }
 * <!-- @formatter:on -->
 *
 * <h2>Names and numbers</h2>
 * Generated identifiers use the same injective dollar escape as {@link JavaNames}. Strict-mode reserved words,
 * {@code arguments}, {@code eval}, {@code undefined}, {@code NaN} and {@code Infinity} receive a marker, so names
 * created here cannot shadow numeric spellings. Negative numeric values are parenthesized to remain safe beside
 * subtraction.
 *
 * <p>Text operations are linear in UTF-16 length and numeric operations are constant time. Output is deterministic. The
 * utility is stateless and thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class JsLiterals {

    /**
     * Reserved words in ordinary or strict JavaScript source.
     */
    @NotNull
    private static final Set<String> RESERVED_WORDS = Set.of(
            "await", "break", "case", "catch", "class", "const", "continue", "debugger", "default", "delete", "do",
            "else", "enum", "export", "extends", "false", "finally", "for", "function", "if", "import", "in",
            "instanceof", "new", "null", "return", "super", "switch", "this", "throw", "true", "try", "typeof",
            "var", "void", "while", "with", "yield", "let", "static", "implements", "interface", "package",
            "private", "protected", "public");

    /**
     * Global or strict binding names that generated identifiers must not shadow.
     */
    @NotNull
    private static final Set<String> MARKED_NAMES = Set.of(
            "arguments", "eval", "undefined", "NaN", "Infinity");

    /**
     * Prevents construction of the literal utility.
     */
    private JsLiterals() {
        throw new AssertionError("no instances");
    }

    /**
     * Spells a JavaScript string literal while retaining visible Unicode text.
     *
     * @param value the UTF-16 value to spell; lone surrogates are accepted and escaped
     * @return one double-quoted JavaScript string literal safe inside an HTML script element
     * @throws NullPointerException if {@code value} is {@code null}
     * @throws IllegalArgumentException if the result would exceed 2,147,483,639 characters
     */
    @NotNull
    @Contract(pure = true)
    public static String string(@NotNull final String value) {
        return string(value, false);
    }

    /**
     * Spells a JavaScript string literal with optional ASCII-only output.
     *
     * <p>Invisible bytes through U+00FF use upper-case {@code \xHH} escapes except where JavaScript has a dedicated
     * short escape. Other invisible characters and lone surrogates use {@code \\uXXXX}. The spelling never uses legacy
     * octal
     * escapes or {@code \0}, avoiding strict-mode ambiguity before decimal digits.
     *
     * @param value the UTF-16 value to spell; lone surrogates are accepted and escaped
     * @param asciiOnly whether every non-ASCII UTF-16 unit must be escaped
     * @return one double-quoted JavaScript string literal safe inside an HTML script element
     * @throws NullPointerException if {@code value} is {@code null}
     * @throws IllegalArgumentException if the result would exceed 2,147,483,639 characters
     */
    @NotNull
    @Contract(pure = true)
    public static String string(@NotNull final String value, final boolean asciiOnly) {
        Objects.requireNonNull(value, "value");
        long measured = 2;
        for (int index = 0; index < value.length();) {
            measured += escapedLengthAt(value, index, asciiOnly);
            index += isPairAt(value, index) ? 2 : 1;
        }
        final int capacity = TextEscapes.checkedLength(measured, "JavaScript string");
        final StringBuilder result = new StringBuilder(capacity).append('"');
        for (int index = 0; index < value.length();) {
            final char character = value.charAt(index);
            if (isPairAt(value, index)) {
                final char low = value.charAt(index + 1);
                if (asciiOnly) {
                    appendUnicode(character, result);
                    appendUnicode(low, result);
                } else {
                    result.append(character).append(low);
                }
                index += 2;
                continue;
            }
            switch (character) {
                case '\b' -> result.append("\\b");
                case '\t' -> result.append("\\t");
                case '\n' -> result.append("\\n");
                case '\u000B' -> result.append("\\v");
                case '\f' -> result.append("\\f");
                case '\r' -> result.append("\\r");
                case '"' -> result.append("\\\"");
                case '\\' -> result.append("\\\\");
                default -> {
                    if (character == '<' && followsCommentOpener(value, index)) {
                        result.append("\\x3C");
                    } else if (character == '/' && index > 0 && value.charAt(index - 1) == '<') {
                        result.append("\\/");
                    } else if (TextEscapes.isInvisible(character)) {
                        if (character <= 0xFF) {
                            result.append("\\x");
                            TextEscapes.appendHex(result, character, 2, true);
                        } else {
                            appendUnicode(character, result);
                        }
                    } else if (asciiOnly && character >= 0x80) {
                        appendUnicode(character, result);
                    } else {
                        result.append(character);
                    }
                }
            }
            index++;
        }
        return result.append('"').toString();
    }

    /**
     * Spells an exact JavaScript {@code Number} expression.
     *
     * <p>{@code NaN} and infinities are global names that identifiers produced by {@link #identifier(String)} cannot
     * shadow. Finite decimal output round-trips to the original binary64 value.
     *
     * @param value the binary64 value
     * @return an exact JavaScript expression, parenthesized when negative
     */
    @NotNull
    @Contract(pure = true)
    public static String number(final double value) {
        if (Double.isNaN(value)) {
            return "NaN";
        }
        if (value == Double.POSITIVE_INFINITY) {
            return "Infinity";
        }
        if (value == Double.NEGATIVE_INFINITY) {
            return "(-Infinity)";
        }
        final long bits = Double.doubleToRawLongBits(value);
        final String magnitude = Double.toString(Math.abs(value));
        return bits < 0 ? "(-" + magnitude + ')' : magnitude;
    }

    /**
     * Spells a JavaScript {@code BigInt} expression for one signed 64-bit value.
     *
     * @param value the integer value
     * @return a decimal {@code n}-suffixed spelling, parenthesized when negative
     */
    @NotNull
    @Contract(pure = true)
    public static String bigInt(final long value) {
        final String digits = Long.toString(value) + 'n';
        return value < 0 ? '(' + digits + ')' : digits;
    }

    /**
     * Tests whether a word is reserved in ordinary or strict JavaScript source.
     *
     * @param word the exact, case-sensitive word to test
     * @return {@code true} for an ECMAScript or strict-mode reserved word
     * @throws NullPointerException if {@code word} is {@code null}
     */
    @Contract(pure = true)
    public static boolean isReservedWord(@NotNull final String word) {
        return RESERVED_WORDS.contains(Objects.requireNonNull(word, "word"));
    }

    /**
     * Encodes any guest name as an injective JavaScript identifier safe in strict code.
     *
     * <p>Dollar signs are doubled, invalid code points use dollar-delimited upper-case hexadecimal values, and reserved
     * names receive a trailing marker. Identifier-ignorable code points, including ZWNJ and ZWJ, are escaped even
     * though JavaScript permits those two characters. An unchanged input is returned as the same {@link String}
     * instance.
     *
     * @param name the arbitrary UTF-16 guest name
     * @return a valid non-reserved JavaScript identifier that uniquely represents {@code name}
     * @throws NullPointerException if {@code name} is {@code null}
     * @throws IllegalArgumentException if the result would exceed 2,147,483,639 characters
     */
    @NotNull
    @Contract(pure = true)
    public static String identifier(@NotNull final String name) {
        Objects.requireNonNull(name, "name");
        return IdentifierEscaper.escape(
                name,
                JsLiterals::isIdentifierStart,
                JsLiterals::isIdentifierPart,
                word -> isReservedWord(word) || MARKED_NAMES.contains(word));
    }

    /**
     * Measures the escape beginning at one UTF-16 index.
     *
     * @param value the complete value
     * @param index the UTF-16 index
     * @param asciiOnly whether non-ASCII units are escaped
     * @return the exact output width of the unit or pair
     */
    private static int escapedLengthAt(@NotNull final String value, final int index, final boolean asciiOnly) {
        final char character = value.charAt(index);
        if (isPairAt(value, index)) {
            return asciiOnly ? 12 : 2;
        }
        if (character == '\b' || character == '\t' || character == '\n' || character == '\u000B'
                || character == '\f' || character == '\r' || character == '"' || character == '\\') {
            return 2;
        }
        if (character == '<' && followsCommentOpener(value, index)) {
            return 4;
        }
        if (character == '/' && index > 0 && value.charAt(index - 1) == '<') {
            return 2;
        }
        if (TextEscapes.isInvisible(character)) {
            return character <= 0xFF ? 4 : 6;
        }
        return asciiOnly && character >= 0x80 ? 6 : 1;
    }

    /**
     * Tests whether a less-than sign begins the HTML escaped-script comment opener.
     *
     * @param value the complete input
     * @param index the index of the less-than sign
     * @return whether the following three units are {@code !--}
     */
    private static boolean followsCommentOpener(@NotNull final String value, final int index) {
        return index + 3 < value.length()
                && value.charAt(index + 1) == '!'
                && value.charAt(index + 2) == '-'
                && value.charAt(index + 3) == '-';
    }

    /**
     * Tests whether the index starts a well-formed surrogate pair.
     *
     * @param value the complete input
     * @param index the UTF-16 index to inspect
     * @return {@code true} when two units at the index form a pair
     */
    private static boolean isPairAt(@NotNull final String value, final int index) {
        return Character.isHighSurrogate(value.charAt(index))
                && index + 1 < value.length()
                && Character.isLowSurrogate(value.charAt(index + 1));
    }

    /**
     * Appends one upper-case four-digit Unicode escape.
     *
     * @param character the UTF-16 unit to escape
     * @param out the destination builder
     */
    private static void appendUnicode(final char character, @NotNull final StringBuilder out) {
        out.append("\\u");
        TextEscapes.appendHex(out, character, 4, true);
    }

    /**
     * Applies the JavaScript identifier-start rule while excluding invisible characters.
     *
     * @param codePoint the Unicode code point to test
     * @return whether it is safe as the first generated identifier code point
     */
    private static boolean isIdentifierStart(final int codePoint) {
        return codePoint == '$' || codePoint == '_'
                || (Character.isUnicodeIdentifierStart(codePoint) && !Character.isIdentifierIgnorable(codePoint));
    }

    /**
     * Applies the JavaScript identifier-part rule while excluding invisible characters.
     *
     * @param codePoint the Unicode code point to test
     * @return whether it is safe after the first generated identifier code point
     */
    private static boolean isIdentifierPart(final int codePoint) {
        return codePoint == '$'
                || (Character.isUnicodeIdentifierPart(codePoint) && !Character.isIdentifierIgnorable(codePoint));
    }
}
