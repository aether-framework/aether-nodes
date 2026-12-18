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

import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.Objects;

/**
 * Centralizes allocation-free ASCII validation for code spaces, identifiers and lint names.
 *
 * <p>Unicode character predicates are deliberately avoided because the wire grammars are ASCII and Java's predicates
 * accept non-ASCII letters and digits.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@ApiStatus.Internal
public final class CodeGrammar {

    /**
     * Prevents construction of the stateless grammar.
     */
    private CodeGrammar() {
        throw new AssertionError("no instances");
    }

    /**
     * Reports whether a value consists of two to four upper-case ASCII letters.
     *
     * @param value the candidate prefix
     * @return {@code true} when the value is a valid numeric-space prefix
     * @throws NullPointerException if {@code value} is {@code null}
     */
    @Contract(pure = true)
    public static boolean isPrefix(@NotNull final String value) {
        Objects.requireNonNull(value, "value");
        if (value.length() < 2 || value.length() > 4) {
            return false;
        }
        for (int index = 0; index < value.length(); index++) {
            if (!isUpperAscii(value.charAt(index))) {
                return false;
            }
        }
        return true;
    }

    /**
     * Reports whether a valid prefix belongs to the framework.
     *
     * @param value the prefix to test
     * @return {@code true} only for {@code AN}
     * @throws NullPointerException if {@code value} is {@code null}
     */
    @Contract(pure = true)
    public static boolean isReservedPrefix(@NotNull final String value) {
        Objects.requireNonNull(value, "value");
        return value.equals("AN");
    }

    /**
     * Reports whether a value is a lower-case hyphenated namespace of at most 32 UTF-16 units.
     *
     * @param value the candidate namespace
     * @return {@code true} when the value follows the namespace grammar
     * @throws NullPointerException if {@code value} is {@code null}
     */
    @Contract(pure = true)
    public static boolean isNamespace(@NotNull final String value) {
        Objects.requireNonNull(value, "value");
        return isLowerHyphenated(value, 32);
    }

    /**
     * Reports whether a namespace is reserved for framework use.
     *
     * @param value the namespace to test
     * @return {@code true} for {@code an}, {@code aether} and names beginning with {@code aether-}
     * @throws NullPointerException if {@code value} is {@code null}
     */
    @Contract(pure = true)
    public static boolean isReservedNamespace(@NotNull final String value) {
        Objects.requireNonNull(value, "value");
        return value.equals("an") || value.equals("aether") || value.startsWith("aether-");
    }

    /**
     * Reports whether a complete id contains an exact namespace and a valid identifier part without allocating.
     *
     * @param id the complete identifier-form code
     * @param namespace the exact expected namespace
     * @return {@code true} when the prefix, separator and identifier part are valid
     * @throws NullPointerException if {@code id} or {@code namespace} is {@code null}
     */
    @Contract(pure = true)
    public static boolean isIdentifier(@NotNull final String id, @NotNull final String namespace) {
        Objects.requireNonNull(id, "id");
        Objects.requireNonNull(namespace, "namespace");
        final int start = namespace.length() + 1;
        if (id.length() <= start || !id.startsWith(namespace) || id.charAt(namespace.length()) != ':') {
            return false;
        }
        final int length = id.length() - start;
        if (length > 64 || !isUpperAscii(id.charAt(start))) {
            return false;
        }
        boolean afterSeparator = false;
        for (int index = start + 1; index < id.length(); index++) {
            final char character = id.charAt(index);
            if (character == '_') {
                if (afterSeparator) {
                    return false;
                }
                afterSeparator = true;
            } else if (isUpperAscii(character) || isDigitAscii(character)) {
                afterSeparator = false;
            } else {
                return false;
            }
        }
        return !afterSeparator;
    }

    /**
     * Reports whether a value is an upper-case underscore-separated identifier of at most 64 UTF-16 units.
     *
     * @param value the identifier part after a namespace separator
     * @return {@code true} when the value follows the identifier grammar
     * @throws NullPointerException if {@code value} is {@code null}
     */
    @Contract(pure = true)
    public static boolean isIdentifierPart(@NotNull final String value) {
        Objects.requireNonNull(value, "value");
        if (value.isEmpty() || value.length() > 64 || !isUpperAscii(value.charAt(0))) {
            return false;
        }
        boolean afterSeparator = false;
        for (int index = 1; index < value.length(); index++) {
            final char character = value.charAt(index);
            if (character == '_') {
                if (afterSeparator) {
                    return false;
                }
                afterSeparator = true;
            } else if (isUpperAscii(character) || isDigitAscii(character)) {
                afterSeparator = false;
            } else {
                return false;
            }
        }
        return !afterSeparator;
    }

    /**
     * Reports whether a value is a lower-case hyphenated lint name of at most 64 UTF-16 units.
     *
     * @param value the candidate lint name
     * @return {@code true} when the value follows the lint-name grammar
     * @throws NullPointerException if {@code value} is {@code null}
     */
    @Contract(pure = true)
    public static boolean isLintName(@NotNull final String value) {
        Objects.requireNonNull(value, "value");
        return isLowerHyphenated(value, 64);
    }

    /**
     * Parses a four-digit suffix after an exact prefix without accepting Unicode digits or signs.
     *
     * @param id the complete candidate numeric id
     * @param prefix the exact expected prefix
     * @return the number from 1 to 9999, or {@code -1} when the id is invalid
     * @throws NullPointerException if {@code id} or {@code prefix} is {@code null}
     */
    @Contract(pure = true)
    public static int numericSuffix(@NotNull final String id, @NotNull final String prefix) {
        Objects.requireNonNull(id, "id");
        Objects.requireNonNull(prefix, "prefix");
        if (id.length() != prefix.length() + 4 || !id.startsWith(prefix)) {
            return -1;
        }
        int number = 0;
        for (int index = prefix.length(); index < id.length(); index++) {
            final char character = id.charAt(index);
            if (!isDigitAscii(character)) {
                return -1;
            }
            number = number * 10 + character - '0';
        }
        return number == 0 ? -1 : number;
    }

    /**
     * Normalizes the ASCII letters of a numeric-form id for a case-insensitive registry lookup.
     *
     * <p>The value must contain two to four ASCII letters followed by exactly four ASCII digits. The numeric suffix
     * may be zero because shape recognition checks only the lookup grammar. The owning space decides whether an id is
     * valid. Rejection performs no allocation.
     *
     * @param value the candidate numeric id
     * @return the id with upper-case ASCII letters, or {@code null} when the value has another shape
     * @throws NullPointerException if {@code value} is {@code null}
     */
    @Nullable
    @Contract(pure = true)
    public static String upperCaseNumericId(@NotNull final String value) {
        Objects.requireNonNull(value, "value");
        if (value.length() < 6 || value.length() > 8) {
            return null;
        }
        final int prefixLength = value.length() - 4;
        for (int index = 0; index < prefixLength; index++) {
            final char character = value.charAt(index);
            if (!isUpperAscii(character) && !isLowerAscii(character)) {
                return null;
            }
        }
        for (int index = prefixLength; index < value.length(); index++) {
            if (!isDigitAscii(value.charAt(index))) {
                return null;
            }
        }
        for (int index = 0; index < prefixLength; index++) {
            if (isLowerAscii(value.charAt(index))) {
                final char[] normalized = value.toCharArray();
                for (int letter = index; letter < prefixLength; letter++) {
                    final char character = normalized[letter];
                    if (isLowerAscii(character)) {
                        normalized[letter] = (char) (character - ('a' - 'A'));
                    }
                }
                return new String(normalized);
            }
        }
        return value;
    }

    /**
     * Validates the shared lower-case hyphenated grammar without allocating.
     *
     * @param value the value to validate
     * @param maximumLength the maximum accepted UTF-16 length
     * @return {@code true} when the value follows the grammar
     */
    @Contract(pure = true)
    private static boolean isLowerHyphenated(@NotNull final String value, final int maximumLength) {
        if (value.isEmpty() || value.length() > maximumLength || !isLowerAscii(value.charAt(0))) {
            return false;
        }
        boolean afterHyphen = false;
        for (int index = 1; index < value.length(); index++) {
            final char character = value.charAt(index);
            if (character == '-') {
                if (afterHyphen) {
                    return false;
                }
                afterHyphen = true;
            } else if (isLowerAscii(character) || isDigitAscii(character)) {
                afterHyphen = false;
            } else {
                return false;
            }
        }
        return !afterHyphen;
    }

    /**
     * Reports whether one UTF-16 unit is an upper-case ASCII letter.
     *
     * @param character the unit to test
     * @return {@code true} for {@code A} through {@code Z}
     */
    @Contract(pure = true)
    private static boolean isUpperAscii(final char character) {
        return character >= 'A' && character <= 'Z';
    }

    /**
     * Reports whether one UTF-16 unit is a lower-case ASCII letter.
     *
     * @param character the unit to test
     * @return {@code true} for {@code a} through {@code z}
     */
    @Contract(pure = true)
    private static boolean isLowerAscii(final char character) {
        return character >= 'a' && character <= 'z';
    }

    /**
     * Reports whether one UTF-16 unit is an ASCII digit.
     *
     * @param character the unit to test
     * @return {@code true} for {@code 0} through {@code 9}
     */
    @Contract(pure = true)
    private static boolean isDigitAscii(final char character) {
        return character >= '0' && character <= '9';
    }
}
