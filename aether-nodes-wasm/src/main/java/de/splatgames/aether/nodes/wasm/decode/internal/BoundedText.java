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

package de.splatgames.aether.nodes.wasm.decode.internal;

import org.jetbrains.annotations.NotNull;

import java.util.Objects;

/**
 * Produces bounded and single-line diagnostic text from untrusted binary names.
 *
 * <p>At most 64 input code points are retained. Control characters, line separators and unpaired surrogates are escaped
 * so a binary cannot inject formatting into a diagnostic.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class BoundedText {

    /**
     * Maximum number of input code points retained before an ellipsis.
     */
    private static final int MAX_CODE_POINTS = 64;

    /**
     * Prevents construction of the rendering utility.
     */
    private BoundedText() {
        throw new AssertionError("no instances");
    }

    /**
     * Escapes and truncates one input-derived string.
     *
     * @param text the untrusted text
     * @return a bounded single-line representation
     * @throws NullPointerException if {@code text} is {@code null}
     */
    @NotNull
    public static String of(@NotNull final String text) {
        Objects.requireNonNull(text, "text");
        final StringBuilder result = new StringBuilder(Math.min(text.length(), MAX_CODE_POINTS) + 8);
        int offset = 0;
        int count = 0;
        while (offset < text.length() && count < MAX_CODE_POINTS) {
            final int codePoint = text.codePointAt(offset);
            final int width = Character.charCount(codePoint);
            if (width == 1 && Character.isSurrogate(text.charAt(offset))) {
                appendEscape(result, codePoint);
            } else if (codePoint <= 0x1F || codePoint >= 0x7F && codePoint <= 0x9F
                    || codePoint == 0x2028 || codePoint == 0x2029) {
                appendEscape(result, codePoint);
            } else {
                result.appendCodePoint(codePoint);
            }
            offset += width;
            count++;
        }
        if (offset < text.length()) {
            result.append("...");
        }
        return result.toString();
    }

    /**
     * Appends one scalar as an explicit hexadecimal escape.
     *
     * @param target the destination builder
     * @param codePoint the code point or unpaired surrogate value
     */
    private static void appendEscape(@NotNull final StringBuilder target, final int codePoint) {
        target.append("\\u{").append(Integer.toHexString(codePoint)).append('}');
    }
}
