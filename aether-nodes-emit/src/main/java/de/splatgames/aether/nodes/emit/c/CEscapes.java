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

import org.jetbrains.annotations.NotNull;

import java.util.Objects;

/**
 * Implements the byte escape table shared by C strings, characters and line-directive names.
 *
 * <p>Three-digit octal escapes avoid consuming a following hexadecimal digit, while escaping every question mark
 * prevents a pair from becoming a trigraph in C11 translation. The utility is stateless and thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class CEscapes {

    /**
     * JVM soft array and string length limit used by all C textual helpers.
     */
    static final int MAX_RESULT_LENGTH = Integer.MAX_VALUE - 8;

    /**
     * Prevents construction of the shared escape utility.
     */
    private CEscapes() {
        throw new AssertionError("no instances");
    }

    /**
     * Appends one unsigned byte using the context-appropriate C escape.
     *
     * @param out the destination builder
     * @param unsignedByte the byte value from 0 through 255
     * @param inCharacter whether the result is inside a character constant rather than a string literal
     * @throws NullPointerException if {@code out} is {@code null}
     * @throws IllegalArgumentException if {@code unsignedByte} is outside 0 through 255
     */
    static void appendByte(@NotNull final StringBuilder out, final int unsignedByte, final boolean inCharacter) {
        Objects.requireNonNull(out, "out");
        checkByte(unsignedByte);
        switch (unsignedByte) {
            case '\t' -> out.append("\\t");
            case '\n' -> out.append("\\n");
            case '\r' -> out.append("\\r");
            case '"' -> out.append(inCharacter ? '"' : "\\\"");
            case '\'' -> out.append(inCharacter ? "\\'" : "'");
            case '\\' -> out.append("\\\\");
            case '?' -> out.append("\\?");
            default -> {
                if (unsignedByte >= 0x20 && unsignedByte <= 0x7E) {
                    out.append((char) unsignedByte);
                } else {
                    out.append('\\');
                    out.append((char) ('0' + (unsignedByte >>> 6 & 0x7)));
                    out.append((char) ('0' + (unsignedByte >>> 3 & 0x7)));
                    out.append((char) ('0' + (unsignedByte & 0x7)));
                }
            }
        }
    }

    /**
     * Returns the exact output length of one escaped byte.
     *
     * @param unsignedByte the byte value from 0 through 255
     * @param inCharacter whether the result is inside a character constant rather than a string literal
     * @return one, two or four characters
     * @throws IllegalArgumentException if {@code unsignedByte} is outside 0 through 255
     */
    static int escapedLength(final int unsignedByte, final boolean inCharacter) {
        checkByte(unsignedByte);
        return switch (unsignedByte) {
            case '\t', '\n', '\r', '\\', '?' -> 2;
            case '"' -> inCharacter ? 1 : 2;
            case '\'' -> inCharacter ? 2 : 1;
            default -> unsignedByte >= 0x20 && unsignedByte <= 0x7E ? 1 : 4;
        };
    }

    /**
     * Narrows a measured result length after enforcing the shared output limit.
     *
     * @param length the exact measured character count
     * @param kind the lower-case output kind used in the failure message
     * @return {@code length} narrowed to {@code int}
     * @throws NullPointerException if {@code kind} is {@code null}
     * @throws IllegalArgumentException if {@code length} is negative or exceeds 2,147,483,639
     */
    static int checkedLength(final long length, @NotNull final String kind) {
        Objects.requireNonNull(kind, "kind");
        if (length < 0 || length > MAX_RESULT_LENGTH) {
            throw new IllegalArgumentException(kind + " would need " + length
                    + " characters, more than " + MAX_RESULT_LENGTH);
        }
        return (int) length;
    }

    /**
     * Rejects values that cannot denote one byte.
     *
     * @param unsignedByte the candidate byte value
     * @throws IllegalArgumentException if the value is outside 0 through 255
     */
    private static void checkByte(final int unsignedByte) {
        if (unsignedByte < 0 || unsignedByte > 0xFF) {
            throw new IllegalArgumentException("unsignedByte must be between 0 and 255, got " + unsignedByte);
        }
    }
}
