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

import java.util.Objects;

/**
 * Creates inert, single-line block comments from untrusted descriptive text.
 *
 * <p>ASCII letters, digits, spaces, underscore, period and hyphen are retained. Every other Unicode code point,
 * including lone surrogates, becomes one underscore. Consequently generated content contains no slash, asterisk,
 * backslash, question mark or line terminator and cannot close the comment, continue a source line or form a trigraph.
 * The operation is linear in the input length, rejects output above 2,147,483,639 characters, and is stateless and
 * thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class CComments {

    /**
     * Prevents construction of the comment utility.
     */
    private CComments() {
        throw new AssertionError("no instances");
    }

    /**
     * Sanitizes text into one inert C block comment.
     *
     * @param text the arbitrary descriptive text
     * @return {@code /* }, one safe character per input code point, and {@code  *&#47;}
     * @throws NullPointerException if {@code text} is {@code null}
     * @throws IllegalArgumentException if the output would exceed 2,147,483,639 characters
     */
    @NotNull
    @Contract(pure = true)
    public static String block(@NotNull final String text) {
        Objects.requireNonNull(text, "text");
        final int codePoints = text.codePointCount(0, text.length());
        final StringBuilder result = new StringBuilder(CEscapes.checkedLength(6L + codePoints, "C comment"));
        result.append("/* ");
        for (int index = 0; index < text.length();) {
            final int codePoint = text.codePointAt(index);
            result.append(isSafe(codePoint) ? (char) codePoint : '_');
            index += Character.charCount(codePoint);
        }
        return result.append(" */").toString();
    }

    /**
     * Reports whether a code point may appear verbatim inside a generated comment.
     *
     * @param codePoint the Unicode code point or lone-surrogate value
     * @return whether the value is one of the deliberately narrow safe ASCII characters
     */
    @Contract(pure = true)
    private static boolean isSafe(final int codePoint) {
        return codePoint >= 'A' && codePoint <= 'Z'
                || codePoint >= 'a' && codePoint <= 'z'
                || codePoint >= '0' && codePoint <= '9'
                || codePoint == ' ' || codePoint == '_' || codePoint == '.' || codePoint == '-';
    }
}
