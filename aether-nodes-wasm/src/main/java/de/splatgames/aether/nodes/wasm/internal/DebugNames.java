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

package de.splatgames.aether.nodes.wasm.internal;

import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;

import java.util.Objects;

/**
 * Renders symbolic WebAssembly debug names as bounded, single-line text.
 *
 * <p>Control, zero-width, bidirectional and line-separator code units are written as {@code \\u{XXXX}} escapes. The
 * result never contains more than 64 input UTF-16 units and never splits a surrogate pair at the truncation boundary.
 * The utility is stateless and thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@ApiStatus.Internal
public final class DebugNames {

    /**
     * Maximum number of source UTF-16 units considered for one rendered name.
     */
    public static final int MAX_RENDERED_UNITS = 64;

    /**
     * Upper-case hexadecimal alphabet for escaped UTF-16 units.
     */
    @NotNull
    private static final char[] HEX = "0123456789ABCDEF".toCharArray();

    /**
     * Prevents construction of the rendering utility.
     */
    private DebugNames() {
        throw new AssertionError("no instances");
    }

    /**
     * Renders a debug name with a dollar prefix, invisible-unit escapes and bounded length.
     *
     * <p>An unpaired surrogate is escaped as its UTF-16 code unit. A well-formed pair is retained. When truncation
     * would separate a pair, both units are omitted, so a 63-unit prefix may precede the ellipsis.
     *
     * @param debugName the arbitrary debug name to render
     * @return a bounded single-line rendering beginning with {@code $}
     * @throws NullPointerException if {@code debugName} is {@code null}
     */
    @NotNull
    @Contract(pure = true)
    public static String render(@NotNull final String debugName) {
        Objects.requireNonNull(debugName, "debugName");
        int kept = Math.min(debugName.length(), MAX_RENDERED_UNITS);
        final boolean truncated = debugName.length() > MAX_RENDERED_UNITS;
        if (truncated && kept > 0 && Character.isHighSurrogate(debugName.charAt(kept - 1))
                && Character.isLowSurrogate(debugName.charAt(kept))) {
            kept--;
        }

        final StringBuilder result = new StringBuilder(kept + 4);
        result.append('$');
        for (int index = 0; index < kept; index++) {
            final char character = debugName.charAt(index);
            if (Character.isHighSurrogate(character) && index + 1 < kept
                    && Character.isLowSurrogate(debugName.charAt(index + 1))) {
                result.append(character).append(debugName.charAt(++index));
            } else if (Character.isSurrogate(character) || mustEscape(character)) {
                appendEscape(result, character);
            } else {
                result.append(character);
            }
        }
        if (truncated) {
            result.append("...");
        }
        return result.toString();
    }

    /**
     * Reports whether a code unit can make compact debug output invisible or multi-line.
     *
     * @param character the UTF-16 code unit
     * @return {@code true} when the code unit must be escaped
     */
    private static boolean mustEscape(final char character) {
        return character <= 0x001F
                || character == 0x007F
                || character == '\\'
                || character >= 0x200B && character <= 0x200F
                || character == 0x2028
                || character == 0x2029
                || character >= 0x202A && character <= 0x202E
                || character >= 0x2060 && character <= 0x2069
                || character == 0xFEFF;
    }

    /**
     * Appends one upper-case, four-digit {@code \\u{XXXX}} escape.
     *
     * @param target the rendering under construction
     * @param character the code unit to escape
     */
    private static void appendEscape(@NotNull final StringBuilder target, final char character) {
        target.append("\\u{");
        for (int shift = 12; shift >= 0; shift -= 4) {
            target.append(HEX[character >>> shift & 0xF]);
        }
        target.append('}');
    }
}
