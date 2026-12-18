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
import java.util.function.IntPredicate;
import java.util.function.Predicate;

/**
 * Implements the shared injective dollar-delimited identifier escape.
 *
 * <p>Doubling literal dollar signs keeps them distinct from hexadecimal escapes. A trailing lone dollar sign marks an
 * empty or reserved input. The grammar is therefore decodable from left to right without side information.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class IdentifierEscaper {

    /**
     * Prevents construction of the package utility.
     */
    private IdentifierEscaper() {
        throw new AssertionError("no instances");
    }

    /**
     * Escapes one name under target-specific start, part and reservation predicates.
     *
     * @param name the guest name to encode
     * @param start the predicate for the first target code point
     * @param part the predicate for every later target code point
     * @param needsMarker the predicate for otherwise valid names that require a trailing marker
     * @return {@code name} itself when unchanged, otherwise an injective escaped identifier
     * @throws NullPointerException if an argument is {@code null}
     * @throws IllegalArgumentException if the result would exceed 2,147,483,639 characters
     */
    @NotNull
    static String escape(@NotNull final String name, @NotNull final IntPredicate start,
                         @NotNull final IntPredicate part, @NotNull final Predicate<String> needsMarker) {
        Objects.requireNonNull(name, "name");
        Objects.requireNonNull(start, "start");
        Objects.requireNonNull(part, "part");
        Objects.requireNonNull(needsMarker, "needsMarker");

        final boolean marker = name.isEmpty() || needsMarker.test(name);
        boolean changed = marker;
        long measured = marker ? 1 : 0;
        int codePointIndex = 0;
        for (int index = 0; index < name.length();) {
            final int codePoint = codePointAtIncludingLoneSurrogate(name, index);
            final int units = Character.charCount(codePoint);
            if (codePoint == '$') {
                measured += 2;
                changed = true;
            } else if ((codePointIndex == 0 ? start : part).test(codePoint)) {
                measured += units;
            } else {
                measured += hexadecimalDigits(codePoint) + 2L;
                changed = true;
            }
            index += units;
            codePointIndex++;
        }
        if (!changed) {
            return name;
        }

        final int capacity = TextEscapes.checkedLength(measured, "identifier");
        final StringBuilder result = new StringBuilder(capacity);
        codePointIndex = 0;
        for (int index = 0; index < name.length();) {
            final int codePoint = codePointAtIncludingLoneSurrogate(name, index);
            final int units = Character.charCount(codePoint);
            if (codePoint == '$') {
                result.append("$$");
            } else if ((codePointIndex == 0 ? start : part).test(codePoint)) {
                result.appendCodePoint(codePoint);
            } else {
                result.append('$');
                TextEscapes.appendHex(result, codePoint, hexadecimalDigits(codePoint), true);
                result.append('$');
            }
            index += units;
            codePointIndex++;
        }
        if (marker) {
            result.append('$');
        }
        return result.toString();
    }

    /**
     * Reads one code point while retaining an unmatched surrogate as its own value.
     *
     * @param value the UTF-16 input
     * @param index the current UTF-16 index
     * @return a scalar code point or lone-surrogate value
     */
    private static int codePointAtIncludingLoneSurrogate(@NotNull final String value, final int index) {
        final char first = value.charAt(index);
        if (Character.isHighSurrogate(first)
                && index + 1 < value.length()
                && Character.isLowSurrogate(value.charAt(index + 1))) {
            return Character.toCodePoint(first, value.charAt(index + 1));
        }
        return first;
    }

    /**
     * Counts the hexadecimal digits needed for one non-negative Unicode value.
     *
     * @param value the code point or UTF-16 unit
     * @return a count from one through six
     */
    private static int hexadecimalDigits(final int value) {
        if (value == 0) {
            return 1;
        }
        return (Integer.SIZE - Integer.numberOfLeadingZeros(value) + 3) / 4;
    }
}
