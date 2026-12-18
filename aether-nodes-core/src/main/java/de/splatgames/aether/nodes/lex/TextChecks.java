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

import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;

import java.util.Objects;

/**
 * Finds security-relevant invisible and text-flow code points in bounded text regions.
 *
 * <!-- @formatter:off -->
 * {@snippet lang=java id=textFlowCheck :
 * final String comment = "safe " + Character.toString(0x202E) + "hidden";
 * final int controlOffset = TextChecks.findTextFlowControl(comment, 5, comment.length());
 * final String spelling = comment.substring(controlOffset, controlOffset + 1);
 * return List.of(controlOffset, spelling.codePointAt(0));
 * }
 * <!-- @formatter:on -->
 *
 * <p>Both scans operate on code points, return UTF-16 offsets and allocate no intermediate strings. A lone surrogate is
 * traversed as one code point and matches neither scan. Work is linear in {@code end - start}; callers are expected to
 * bound the inspected lexical region.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see CharClass#TEXT_FLOW_CONTROL
 */
public final class TextChecks {

    /**
     * Prevents construction of the stateless utility.
     */
    private TextChecks() {
        throw new AssertionError("no instances");
    }

    /**
     * Finds the first explicit bidi embedding, override or isolate control in a region.
     *
     * @param text the text to inspect
     * @param start the inclusive UTF-16 offset
     * @param end the exclusive UTF-16 offset
     * @return the first matching UTF-16 offset, or {@code -1}
     * @throws NullPointerException if {@code text} is {@code null}
     * @throws IndexOutOfBoundsException if {@code 0 <= start <= end <= text.length()} does not hold
     */
    @Contract(pure = true)
    public static int findTextFlowControl(@NotNull final String text, final int start, final int end) {
        Objects.requireNonNull(text, "text");
        Objects.checkFromToIndex(start, end, text.length());
        return find(text, start, end, CharClass.TEXT_FLOW_CONTROL);
    }

    /**
     * Finds the first identifier-ignorable code point in a region.
     *
     * <p>The set includes format characters such as U+00AD, U+061C and U+FEFF. ASCII tab and line terminators are not
     * identifier-ignorable and therefore do not match.
     *
     * @param text the text to inspect
     * @param start the inclusive UTF-16 offset
     * @param end the exclusive UTF-16 offset
     * @return the first matching UTF-16 offset, or {@code -1}
     * @throws NullPointerException if {@code text} is {@code null}
     * @throws IndexOutOfBoundsException if {@code 0 <= start <= end <= text.length()} does not hold
     */
    @Contract(pure = true)
    public static int findInvisible(@NotNull final String text, final int start, final int end) {
        Objects.requireNonNull(text, "text");
        Objects.checkFromToIndex(start, end, text.length());
        int offset = start;
        while (offset < end) {
            final int codePoint = boundedCodePointAt(text, offset, end);
            if (Character.isIdentifierIgnorable(codePoint)) {
                return offset;
            }
            offset += Character.charCount(codePoint);
        }
        return -1;
    }

    /**
     * Returns the code point beginning at an offset without reading beyond a selected region.
     *
     * <p>A high surrogate combines with a following low surrogate only when both UTF-16 units are within the region.
     * Otherwise, the first unit is returned as a lone surrogate.
     *
     * @param text the text containing the validated region
     * @param offset the UTF-16 offset of the first unit in the region
     * @param end the exclusive UTF-16 offset of the region
     * @return the region-bounded code point beginning at {@code offset}
     */
    private static int boundedCodePointAt(@NotNull final String text, final int offset, final int end) {
        final char first = text.charAt(offset);
        if (Character.isHighSurrogate(first) && offset + 1 < end) {
            final char second = text.charAt(offset + 1);
            if (Character.isLowSurrogate(second)) {
                return Character.toCodePoint(first, second);
            }
        }
        return first;
    }

    /**
     * Scans for membership in a supplied fixed class.
     *
     * @param text the validated source text
     * @param start the validated inclusive offset
     * @param end the validated exclusive offset
     * @param chars the class to find
     * @return the first matching offset, or {@code -1}
     */
    private static int find(@NotNull final String text, final int start, final int end,
                            @NotNull final CharClass chars) {
        int offset = start;
        while (offset < end) {
            final int codePoint = boundedCodePointAt(text, offset, end);
            if (chars.contains(codePoint)) {
                return offset;
            }
            offset += Character.charCount(codePoint);
        }
        return -1;
    }
}
