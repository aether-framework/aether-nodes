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

import java.util.Locale;

/**
 * Defines the stable bit layout stored for each token.
 *
 * <p>Lexers may set only {@link #LEXER_SETTABLE}. {@link TokenBuffer.Builder#build(int)} derives adjacency and line
 * information and adds the other bits. Bit 7 ({@code 0x80}) is reserved and is never present in {@link #ALL}.
 *
 * <p>The constants are independent bits and may be combined with bitwise OR. {@link #describe(int)} renders a valid
 * combination in ascending bit order, providing one canonical representation for dumps and inspection tools.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see TokenBuffer#flags(int)
 */
public final class TokenFlags {

    /**
     * Indicates that the lexer reached the end of its range before the token was complete.
     */
    public static final int UNTERMINATED = 1;

    /**
     * Indicates that the token spelling violates the language's lexical rules.
     */
    public static final int MALFORMED = 1 << 1;

    /**
     * Indicates that the next significant token follows without intervening trivia.
     */
    public static final int JOINT_WITH_NEXT = 1 << 2;

    /**
     * Indicates that intervening trivia contains a carriage return or line feed.
     */
    public static final int PRECEDED_BY_NEWLINE = 1 << 3;

    /**
     * Indicates that the token begins at a logical line start after optional trivia.
     */
    public static final int AT_LINE_START = 1 << 4;

    /**
     * Reserves one language-defined lexer flag.
     */
    public static final int USER_1 = 1 << 5;

    /**
     * Reserves a second language-defined lexer flag.
     */
    public static final int USER_2 = 1 << 6;

    /**
     * Combines every flag that a lexer may pass to {@link TokenBuffer.Builder#add}.
     */
    public static final int LEXER_SETTABLE = UNTERMINATED | MALFORMED | USER_1 | USER_2;

    /**
     * Combines every currently defined flag; bit 7 remains reserved.
     */
    public static final int ALL = LEXER_SETTABLE | JOINT_WITH_NEXT | PRECEDED_BY_NEWLINE | AT_LINE_START;

    /**
     * Prevents construction of the constants holder.
     */
    private TokenFlags() {
        throw new AssertionError("no instances");
    }

    /**
     * Describes a valid combination using constant names in ascending bit order.
     *
     * <p>The empty combination produces the empty string. Names are separated by commas without spaces.
     *
     * @param flags the combination to describe
     * @return the canonical comma-separated names, or the empty string for zero
     * @throws IllegalArgumentException if {@code flags} contains a bit outside {@link #ALL}
     */
    @NotNull
    @Contract(pure = true)
    public static String describe(final int flags) {
        final int invalid = flags & ~ALL;
        if (invalid != 0) {
            throw new IllegalArgumentException("token flags contain unsupported bits: 0x"
                    + Integer.toHexString(invalid).toUpperCase(Locale.ROOT));
        }
        final StringBuilder result = new StringBuilder(96);
        append(result, flags, UNTERMINATED, "UNTERMINATED");
        append(result, flags, MALFORMED, "MALFORMED");
        append(result, flags, JOINT_WITH_NEXT, "JOINT_WITH_NEXT");
        append(result, flags, PRECEDED_BY_NEWLINE, "PRECEDED_BY_NEWLINE");
        append(result, flags, AT_LINE_START, "AT_LINE_START");
        append(result, flags, USER_1, "USER_1");
        append(result, flags, USER_2, "USER_2");
        return result.toString();
    }

    /**
     * Appends one selected name with the canonical separator.
     *
     * @param result the destination
     * @param flags the complete flag combination
     * @param bit the bit represented by {@code name}
     * @param name the public constant name
     */
    private static void append(@NotNull final StringBuilder result, final int flags, final int bit,
                               @NotNull final String name) {
        if ((flags & bit) != 0) {
            if (!result.isEmpty()) {
                result.append(',');
            }
            result.append(name);
        }
    }
}
