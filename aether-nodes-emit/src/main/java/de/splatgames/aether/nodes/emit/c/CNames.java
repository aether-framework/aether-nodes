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

import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.Objects;
import java.util.Set;

/**
 * Validates portable C identifiers and maps arbitrary guest names to an injective generated namespace.
 *
 * <h2>Usage</h2>
 * <!-- @formatter:off -->
 * {@snippet lang=java id=cNames :
 * return Arrays.asList(
 *         CNames.mangle("main"),
 *         CNames.mangle("my_var"),
 *         CNames.mangle("größe"),
 *         CNames.demangle("an_my__var"),
 *         CNames.demangle("printf"));
 * }
 * <!-- @formatter:on -->
 *
 * <h2>Contract</h2>
 * Portable identifiers use only ASCII letters, digits and underscore. {@link #mangle(String)} is injective over every
 * Java string, including lone surrogates, and its image consists solely of valid, non-reserved identifiers beginning
 * with {@code an_}. {@link #demangle(String)} accepts only canonical strings in that image.
 *
 * <p>{@link #isReserved(String)} covers C11 and C23 keywords, {@code asm}, every leading-underscore name, prelude macro
 * names, prelude helper names outside the mangling image, and the C library names emitted by the C helpers. It does not
 * attempt to reserve every C library name; another collision is a compiler error rather than a silent name change.
 *
 * <h2>Performance</h2>
 * Each operation is linear in its input length. Mangling rejects output above 2,147,483,639 characters. The utility is
 * stateless and thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see CAtom#variable(String)
 */
public final class CNames {

    /**
     * C11, C23 and supported-extension keywords that generated locals must avoid.
     */
    @NotNull
    private static final Set<String> KEYWORDS = Set.of(
            "auto", "break", "case", "char", "const", "continue", "default", "do", "double", "else", "enum",
            "extern", "float", "for", "goto", "if", "inline", "int", "long", "register", "restrict", "return",
            "short", "signed", "sizeof", "static", "struct", "switch", "typedef", "union", "unsigned", "void",
            "volatile", "while", "alignas", "alignof", "bool", "constexpr", "false", "nullptr", "static_assert",
            "thread_local", "true", "typeof", "typeof_unqual", "asm");

    /**
     * Library and macro names emitted directly by package helpers.
     */
    @NotNull
    private static final Set<String> EMITTED_LIBRARY_NAMES = Set.of(
            "abort", "memcpy", "NAN", "INFINITY", "CHAR_BIT", "FLT_RADIX", "FLT_MANT_DIG", "DBL_MANT_DIG",
            "int8_t", "int16_t", "int32_t", "int64_t", "uint8_t", "uint16_t", "uint32_t", "uint64_t",
            "INT8_MIN", "INT16_MIN", "INT32_MIN", "INT64_MIN", "INT8_MAX", "INT16_MAX", "INT32_MAX", "INT64_MAX",
            "UINT8_MAX", "UINT16_MAX", "UINT32_MAX", "UINT64_MAX", "INT64_C", "UINT32_C", "UINT64_C");

    /**
     * Upper-case hexadecimal alphabet used in canonical guest-name escapes.
     */
    @NotNull
    private static final char[] HEX = "0123456789ABCDEF".toCharArray();

    /**
     * Prevents construction of the name utility.
     */
    private CNames() {
        throw new AssertionError("no instances");
    }

    /**
     * Reports whether a string is a portable ASCII C identifier.
     *
     * <p>The accepted grammar is {@code [A-Za-z_][A-Za-z0-9_]*}. Universal character names and extended identifier
     * characters are deliberately excluded for portability. Reserved identifiers still satisfy this lexical check;
     * use {@link #isReserved(String)} separately.
     *
     * @param identifier the candidate identifier
     * @return whether the candidate satisfies the portable lexical grammar
     * @throws NullPointerException if {@code identifier} is {@code null}
     */
    @Contract(pure = true)
    public static boolean isValidIdentifier(@NotNull final String identifier) {
        Objects.requireNonNull(identifier, "identifier");
        if (identifier.isEmpty() || !isIdentifierStart(identifier.charAt(0))) {
            return false;
        }
        for (int index = 1; index < identifier.length(); index++) {
            if (!isIdentifierPart(identifier.charAt(index))) {
                return false;
            }
        }
        return true;
    }

    /**
     * Reports whether a name belongs to a C, prelude or emitted-library reserved namespace.
     *
     * <p>The operation does not first require lexical validity. Canonical outputs of {@link #mangle(String)} are never
     * reserved, including {@code an_} itself; other names beginning with {@code an_} are reserved for present and
     * future prelude helpers.
     *
     * @param identifier the name to classify
     * @return whether generated user declarations must avoid the name
     * @throws NullPointerException if {@code identifier} is {@code null}
     */
    @Contract(pure = true)
    public static boolean isReserved(@NotNull final String identifier) {
        Objects.requireNonNull(identifier, "identifier");
        return KEYWORDS.contains(identifier)
                || identifier.startsWith("_")
                || identifier.startsWith("AN_")
                || EMITTED_LIBRARY_NAMES.contains(identifier)
                || identifier.startsWith("an_") && demangle(identifier) == null;
    }

    /**
     * Maps an arbitrary guest name injectively into the non-reserved {@code an_} namespace.
     *
     * <p>ASCII letters and digits remain literal, underscore doubles, and every other Unicode code point becomes
     * {@code _uHEX_} with upper-case hexadecimal digits and no leading zero. A well-formed surrogate pair is one code
     * point; a lone surrogate is encoded by its individual UTF-16 value.
     *
     * @param guestName the arbitrary Java string to encode
     * @return a portable, non-reserved C identifier
     * @throws NullPointerException if {@code guestName} is {@code null}
     * @throws IllegalArgumentException if the output would exceed 2,147,483,639 characters
     */
    @NotNull
    @Contract(pure = true)
    public static String mangle(@NotNull final String guestName) {
        Objects.requireNonNull(guestName, "guestName");
        long length = 3;
        for (int index = 0; index < guestName.length();) {
            final int codePoint = guestName.codePointAt(index);
            if (isAsciiAlphanumeric(codePoint)) {
                length++;
            } else if (codePoint == '_') {
                length += 2;
            } else {
                length += 3L + hexadecimalLength(codePoint);
            }
            index += Character.charCount(codePoint);
        }

        final StringBuilder result = new StringBuilder(CEscapes.checkedLength(length, "mangled C name"));
        result.append("an_");
        for (int index = 0; index < guestName.length();) {
            final int codePoint = guestName.codePointAt(index);
            if (isAsciiAlphanumeric(codePoint)) {
                result.append((char) codePoint);
            } else if (codePoint == '_') {
                result.append("__");
            } else {
                appendHexEscape(result, codePoint);
            }
            index += Character.charCount(codePoint);
        }
        return result.toString();
    }

    /**
     * Decodes a canonical identifier produced by {@link #mangle(String)}.
     *
     * <p>Malformed escapes, lower-case hexadecimal digits, leading-zero escapes, values above U+10FFFF and a surrogate
     * pair written as two separate escapes are rejected. The final canonical re-encoding check enforces all spellings.
     *
     * @param identifier the candidate generated identifier
     * @return the original Java string, or {@code null} when the candidate is outside the mangling image
     * @throws NullPointerException if {@code identifier} is {@code null}
     */
    @Nullable
    @Contract(pure = true)
    public static String demangle(@NotNull final String identifier) {
        Objects.requireNonNull(identifier, "identifier");
        if (!identifier.startsWith("an_")) {
            return null;
        }
        final StringBuilder decoded = new StringBuilder(identifier.length() - 3);
        int index = 3;
        while (index < identifier.length()) {
            final char character = identifier.charAt(index);
            if (isAsciiAlphanumeric(character)) {
                decoded.append(character);
                index++;
            } else if (character == '_' && index + 1 < identifier.length()
                    && identifier.charAt(index + 1) == '_') {
                decoded.append('_');
                index += 2;
            } else if (character == '_' && index + 2 < identifier.length()
                    && identifier.charAt(index + 1) == 'u') {
                final int end = identifier.indexOf('_', index + 2);
                if (end < 0 || end == index + 2 || end - (index + 2) > 6) {
                    return null;
                }
                int codePoint = 0;
                for (int digit = index + 2; digit < end; digit++) {
                    final int value = hexadecimalValue(identifier.charAt(digit));
                    if (value < 0) {
                        return null;
                    }
                    codePoint = codePoint << 4 | value;
                }
                if (codePoint > Character.MAX_CODE_POINT) {
                    return null;
                }
                decoded.appendCodePoint(codePoint);
                index = end + 1;
            } else {
                return null;
            }
        }
        final String result = decoded.toString();
        return mangle(result).equals(identifier) ? result : null;
    }

    /**
     * Reports whether a character may begin the deliberately narrow identifier grammar.
     *
     * @param character the UTF-16 code unit to classify
     * @return whether the value is an ASCII letter or underscore
     */
    @Contract(pure = true)
    private static boolean isIdentifierStart(final char character) {
        return character == '_' || character >= 'A' && character <= 'Z' || character >= 'a' && character <= 'z';
    }

    /**
     * Reports whether a character may follow the first identifier position.
     *
     * @param character the UTF-16 code unit to classify
     * @return whether the value is an ASCII letter, digit or underscore
     */
    @Contract(pure = true)
    private static boolean isIdentifierPart(final char character) {
        return isIdentifierStart(character) || character >= '0' && character <= '9';
    }

    /**
     * Reports whether a code point is emitted without an escape after the {@code an_} prefix.
     *
     * @param codePoint the Unicode code point or lone-surrogate value
     * @return whether the value is an ASCII letter or digit
     */
    @Contract(pure = true)
    private static boolean isAsciiAlphanumeric(final int codePoint) {
        return codePoint >= 'A' && codePoint <= 'Z'
                || codePoint >= 'a' && codePoint <= 'z'
                || codePoint >= '0' && codePoint <= '9';
    }

    /**
     * Returns the number of hexadecimal digits in a non-negative code point.
     *
     * @param codePoint the Unicode code point or lone-surrogate value
     * @return one through six digits
     */
    @Contract(pure = true)
    private static int hexadecimalLength(final int codePoint) {
        return Math.max(1, (Integer.SIZE - Integer.numberOfLeadingZeros(codePoint) + 3) / 4);
    }

    /**
     * Appends one canonical guest-name escape.
     *
     * @param result the output builder
     * @param codePoint the Unicode code point or lone-surrogate value
     */
    private static void appendHexEscape(@NotNull final StringBuilder result, final int codePoint) {
        result.append("_u");
        final int digits = hexadecimalLength(codePoint);
        for (int shift = (digits - 1) * 4; shift >= 0; shift -= 4) {
            result.append(HEX[codePoint >>> shift & 0xF]);
        }
        result.append('_');
    }

    /**
     * Converts one canonical upper-case hexadecimal digit.
     *
     * @param character the candidate digit
     * @return its value, or {@code -1} when it is not canonical hexadecimal
     */
    @Contract(pure = true)
    private static int hexadecimalValue(final char character) {
        if (character >= '0' && character <= '9') {
            return character - '0';
        }
        if (character >= 'A' && character <= 'F') {
            return character - 'A' + 10;
        }
        return -1;
    }
}
