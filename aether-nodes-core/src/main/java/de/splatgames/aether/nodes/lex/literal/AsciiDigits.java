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

package de.splatgames.aether.nodes.lex.literal;

import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;

import java.util.Objects;

/**
 * Centralizes the ASCII digit and separator rules shared by the numeric decoders.
 *
 * <p>JDK digit conversion accepts several non-ASCII scripts. Literal syntax remains deterministic across languages by
 * recognizing only the Latin letters and decimal digits named here.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class AsciiDigits {

    /**
     * Prevents construction of the shared rule container.
     */
    private AsciiDigits() {
    }

    /**
     * Converts one ASCII alphanumeric character to its base-36 digit value.
     *
     * @param character the UTF-16 code unit to inspect
     * @return a value from {@code 0} through {@code 35}, or {@code -1} for a non-ASCII-alphanumeric character
     */
    @Contract(pure = true)
    static int digit(final char character) {
        if (character >= '0' && character <= '9') {
            return character - '0';
        }
        if (character >= 'a' && character <= 'z') {
            return character - 'a' + 10;
        }
        if (character >= 'A' && character <= 'Z') {
            return character - 'A' + 10;
        }
        return -1;
    }

    /**
     * Reports whether one character is an ASCII digit in a radix.
     *
     * @param character the UTF-16 code unit to inspect
     * @param radix the radix against which to test the digit value
     * @return {@code true} when the character has a value less than {@code radix}
     */
    @Contract(pure = true)
    static boolean isDigit(final char character, final int radix) {
        final int value = digit(character);
        return value >= 0 && value < radix;
    }

    /**
     * Converts one ASCII hexadecimal digit.
     *
     * @param character the UTF-16 code unit to inspect
     * @return a value from {@code 0} through {@code 15}, or {@code -1} for any other character
     */
    @Contract(pure = true)
    static int hexDigit(final char character) {
        final int value = digit(character);
        return value >= 0 && value < 16 ? value : -1;
    }

    /**
     * Validates the radix before any input character is inspected.
     *
     * @param radix the proposed radix
     * @throws IllegalArgumentException if {@code radix} is outside {@code [2, 36]}
     */
    static void checkRadix(final int radix) {
        if (radix < 2 || radix > 36) {
            throw new IllegalArgumentException("radix must be between 2 and 36: " + radix);
        }
    }

    /**
     * Validates a separator sentinel or UTF-16 code unit for one numeric grammar.
     *
     * <p>The {@code -1} sentinel disables separators. Letters and digits cannot be separators because they would make
     * digit recognition ambiguous. Floating-point syntax additionally reserves dot and both sign characters.
     *
     * @param separator the separator character value, or {@code -1}
     * @param floatSyntax whether floating-point punctuation is reserved
     * @throws IllegalArgumentException if the value is not an available separator
     */
    static void checkSeparator(final int separator, final boolean floatSyntax) {
        if (separator == -1) {
            return;
        }
        final boolean invalidCodeUnit = separator < 0 || separator > Character.MAX_VALUE
                || Character.isSurrogate((char) separator);
        final boolean asciiAlphanumeric = (separator >= '0' && separator <= '9')
                || (separator >= 'A' && separator <= 'Z')
                || (separator >= 'a' && separator <= 'z');
        final boolean floatPunctuation = floatSyntax
                && (separator == '.' || separator == '+' || separator == '-');
        if (invalidCodeUnit || asciiAlphanumeric || floatPunctuation) {
            final String excluded = floatSyntax
                    ? "ASCII letter, ASCII digit, '.', '+', '-' or surrogate"
                    : "ASCII letter, ASCII digit or surrogate";
            throw new IllegalArgumentException("separator must be -1 or a character other than an "
                    + excluded + ": " + separator);
        }
    }

    /**
     * Applies the one-separator-between-digits rule without reading outside the current digit run.
     *
     * <p>A separator may have another separator to its right so that the second separator, rather than an unrelated
     * following character, is identified as the first problem in a repeated run.
     *
     * @param text the complete input string
     * @param index the absolute offset of the separator being inspected
     * @param runStart the absolute first offset of this digit run
     * @param end the exclusive absolute end of the containing literal range
     * @param radix the radix of this digit run
     * @param separator the configured separator character value
     * @return {@code true} if the separator is not positioned between digits according to the grammar
     * @throws NullPointerException if {@code text} is {@code null}
     */
    @Contract(pure = true)
    static boolean isMisplacedSeparator(@NotNull final String text, final int index, final int runStart,
                                        final int end, final int radix, final int separator) {
        Objects.requireNonNull(text, "text");
        if (index == runStart || !isDigit(text.charAt(index - 1), radix) || index + 1 == end) {
            return true;
        }
        final char next = text.charAt(index + 1);
        return !isDigit(next, radix) && next != separator;
    }
}
