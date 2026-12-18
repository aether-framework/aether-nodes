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

package de.splatgames.aether.nodes.testkit.internal;

import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Range;

import java.util.Objects;

/**
 * Recognizes UTF-16 and line-ending boundaries shared by testkit components.
 *
 * <p>Offsets outside the text return {@code false} from the predicates. Truncation preserves a complete surrogate pair
 * at the requested end and runs in constant time. All operations are stateless and thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@ApiStatus.Internal
public final class Utf16Boundaries {

    /**
     * Prevents construction of the boundary-operation container.
     *
     * @throws AssertionError always
     */
    private Utf16Boundaries() {
        throw new AssertionError("no instances");
    }

    /**
     * Reports whether an offset lies between the two UTF-16 units of a surrogate pair.
     *
     * @param text the text whose boundary is inspected
     * @param offset the boundary offset, which may lie outside the text
     * @return {@code true} exactly when a high surrogate precedes a low surrogate at {@code offset}
     * @throws NullPointerException if {@code text} is {@code null}
     */
    @Contract(pure = true)
    public static boolean splitsSurrogatePair(@NotNull final CharSequence text, final int offset) {
        Objects.requireNonNull(text, "text");
        if (offset <= 0 || offset >= text.length()) {
            return false;
        }
        // DiagnosticInvariants.checkBoundary retains the same private source-span boundary rule.
        return Character.isHighSurrogate(text.charAt(offset - 1))
                && Character.isLowSurrogate(text.charAt(offset));
    }

    /**
     * Reports whether an offset lies between carriage return and line feed in one CRLF sequence.
     *
     * @param text the text whose boundary is inspected
     * @param offset the boundary offset, which may lie outside the text
     * @return {@code true} exactly when carriage return precedes line feed at {@code offset}
     * @throws NullPointerException if {@code text} is {@code null}
     */
    @Contract(pure = true)
    public static boolean splitsCrlf(@NotNull final CharSequence text, final int offset) {
        Objects.requireNonNull(text, "text");
        return offset > 0 && offset < text.length()
                && text.charAt(offset - 1) == '\r' && text.charAt(offset) == '\n';
    }

    /**
     * Selects an end offset no greater than a maximum without ending inside a surrogate pair.
     *
     * <p>The complete length is returned when it is already within the maximum. Otherwise the requested maximum is
     * returned unless it splits a pair, in which case the offset immediately before the high surrogate is returned.
     *
     * @param text the text to cap
     * @param maxLength the maximum number of UTF-16 units
     * @return the safe end offset
     * @throws NullPointerException if {@code text} is {@code null}
     * @throws IllegalArgumentException if {@code maxLength} is negative
     */
    @Contract(pure = true)
    public static @Range(from = 0, to = Integer.MAX_VALUE) int capEnd(@NotNull final CharSequence text,
            @Range(from = 0, to = Integer.MAX_VALUE) final int maxLength) {
        Objects.requireNonNull(text, "text");
        if (maxLength < 0) {
            throw new IllegalArgumentException("maxLength must be non-negative: " + maxLength);
        }
        if (text.length() <= maxLength) {
            return text.length();
        }
        return splitsSurrogatePair(text, maxLength) ? maxLength - 1 : maxLength;
    }
}
