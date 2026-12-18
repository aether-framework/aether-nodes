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

import org.jetbrains.annotations.NotNull;

import java.util.Objects;

/**
 * Centralizes the fixed invisible-character set and locale-independent hexadecimal spelling.
 *
 * <p>The invisible set is deliberately independent of the running JDK's Unicode tables. Keeping one fixed set makes
 * generated text stable when a newer JDK learns about additional Unicode characters.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class TextEscapes {

    /**
     * Largest character-array length accepted by the text helpers.
     */
    static final int MAX_RESULT_LENGTH = Integer.MAX_VALUE - 8;

    /**
     * Upper-case hexadecimal alphabet used by Java, JavaScript and LLVM IR output.
     */
    @NotNull
    private static final char[] UPPER_HEX = "0123456789ABCDEF".toCharArray();

    /**
     * Lower-case hexadecimal alphabet used by WebAssembly text output.
     */
    @NotNull
    private static final char[] LOWER_HEX = "0123456789abcdef".toCharArray();

    /**
     * Prevents construction of the package utility.
     */
    private TextEscapes() {
        throw new AssertionError("no instances");
    }

    /**
     * Tests whether a code point belongs to the fixed set that generated text always makes visible.
     *
     * <p>A surrogate value denotes a lone surrogate here. Callers that process paired surrogates exclude the pair
     * before invoking this predicate.
     *
     * @param codePoint the Unicode code point or lone-surrogate value to test
     * @return {@code true} when the value belongs to the fixed invisible set
     */
    static boolean isInvisible(final int codePoint) {
        return codePoint <= 0x001F
                || (codePoint >= 0x007F && codePoint <= 0x009F)
                || codePoint == 0x00AD
                || codePoint == 0x061C
                || codePoint == 0x180E
                || (codePoint >= 0x200B && codePoint <= 0x200F)
                || (codePoint >= 0x2028 && codePoint <= 0x202E)
                || (codePoint >= 0x2060 && codePoint <= 0x2064)
                || (codePoint >= 0x2066 && codePoint <= 0x206F)
                || (codePoint >= 0xD800 && codePoint <= 0xDFFF)
                || codePoint == 0xFEFF
                || (codePoint >= 0xFFF9 && codePoint <= 0xFFFB);
    }

    /**
     * Appends the requested low-order hexadecimal digits without locale-sensitive formatting.
     *
     * @param out the destination builder
     * @param value the value whose low-order digits are written
     * @param digits the exact positive number of digits to append
     * @param upper whether letters use upper case
     * @throws NullPointerException if {@code out} is {@code null}
     * @throws IllegalArgumentException if {@code digits} is not positive
     */
    static void appendHex(@NotNull final StringBuilder out, final long value, final int digits, final boolean upper) {
        Objects.requireNonNull(out, "out");
        if (digits <= 0) {
            throw new IllegalArgumentException("digits must be positive: " + digits);
        }
        final char[] alphabet = upper ? UPPER_HEX : LOWER_HEX;
        for (int shift = (digits - 1) * 4; shift >= 0; shift -= 4) {
            out.append(alphabet[(int) (value >>> shift) & 0xF]);
        }
    }

    /**
     * Narrows a measured output length after enforcing the JVM array-size bound.
     *
     * @param length the exact measured character count
     * @param kind the human-readable output kind used in an actionable failure message
     * @return {@code length} narrowed to {@code int}
     * @throws NullPointerException if {@code kind} is {@code null}
     * @throws IllegalArgumentException if the result would exceed 2,147,483,639 characters
     */
    static int checkedLength(final long length, @NotNull final String kind) {
        Objects.requireNonNull(kind, "kind");
        if (length > MAX_RESULT_LENGTH) {
            throw new IllegalArgumentException(kind + " literal would need " + length
                    + " characters, more than " + MAX_RESULT_LENGTH);
        }
        if (length < 0) {
            throw new IllegalArgumentException(kind + " literal has a negative measured length: " + length);
        }
        return (int) length;
    }
}
