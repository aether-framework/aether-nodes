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

package de.splatgames.aether.nodes.ide.internal;

import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;

import java.util.Objects;

/**
 * Holds the rule for texts that an editor shows in one line.
 *
 * <p>The rule is stricter than the line breaks of a document. A tab or another control character has no agreed look in
 * a menu, an input box or a hint, and U+2028 and U+2029 end a line in some editors only.
 *
 * @author Erik Pförtner
 * @since 0.2.0
 */
@ApiStatus.Internal
public final class OneLine {

    /**
     * Prevents construction of the static helper.
     */
    private OneLine() {
        throw new AssertionError("no instances");
    }

    /**
     * Accepts a text that a language chose.
     *
     * <p>The message of the exception leaves the text out, because it can repeat text of the file.
     *
     * @param what words that name the text at the start of the message, such as {@code the title of a code action}
     * @param value the text to check
     * @return the same text
     * @throws NullPointerException if an argument is {@code null}
     * @throws IllegalArgumentException if the text is blank or has a character that {@link #breaksLine(char)} names
     */
    @NotNull
    @Contract("_, _ -> param2")
    public static String require(@NotNull final String what, @NotNull final String value) {
        Objects.requireNonNull(what, "what");
        Objects.requireNonNull(value, "value");
        if (value.isBlank()) {
            throw new IllegalArgumentException(what + " is not blank");
        }
        return requireNoBreak(what, value);
    }

    /**
     * Accepts a text that may be blank or empty, such as a quoted name.
     *
     * <p>The message of the exception leaves the text out, because it can repeat text of the file.
     *
     * @param what words that name the text at the start of the message
     * @param value the text to check
     * @return the same text
     * @throws NullPointerException if an argument is {@code null}
     * @throws IllegalArgumentException if the text has a character that {@link #breaksLine(char)} names
     */
    @NotNull
    @Contract("_, _ -> param2")
    public static String requireNoBreak(@NotNull final String what, @NotNull final String value) {
        Objects.requireNonNull(what, "what");
        final int found = indexOfBreak(value);
        if (found >= 0) {
            throw new IllegalArgumentException(
                    what + " is one line without control characters, found one at " + found);
        }
        return value;
    }

    /**
     * Turns a text of several lines into one line.
     *
     * <p>This is for a text that comes from the file and not from the language, so that nobody can be blamed for it.
     *
     * @param value the text to join
     * @return the text with each run of characters that {@link #breaksLine(char)} names as one space, without a run at
     *         the end; the same text when it has none
     * @throws NullPointerException if {@code value} is {@code null}
     */
    @NotNull
    @Contract(pure = true)
    public static String joined(@NotNull final String value) {
        final int first = indexOfBreak(value);
        if (first < 0) {
            return value;
        }
        final StringBuilder line = new StringBuilder(value.length()).append(value, 0, first);
        boolean gap = false;
        for (int index = first; index < value.length(); index++) {
            final char character = value.charAt(index);
            if (breaksLine(character)) {
                gap = true;
            } else {
                if (gap) {
                    line.append(' ');
                    gap = false;
                }
                line.append(character);
            }
        }
        return line.toString();
    }

    /**
     * Finds the first character that may not stand in a text of one line.
     *
     * @param value the text to search
     * @return its offset, or {@code -1} when the text has none
     * @throws NullPointerException if {@code value} is {@code null}
     */
    @Contract(pure = true)
    public static int indexOfBreak(@NotNull final String value) {
        Objects.requireNonNull(value, "value");
        for (int index = 0; index < value.length(); index++) {
            if (breaksLine(value.charAt(index))) {
                return index;
            }
        }
        return -1;
    }

    /**
     * Reports whether a character may not stand in a text of one line.
     *
     * @param character the UTF-16 unit
     * @return whether it is a control character or a Unicode line or paragraph separator
     */
    @Contract(pure = true)
    public static boolean breaksLine(final char character) {
        return Character.isISOControl(character) || character == '\u2028' || character == '\u2029';
    }
}
