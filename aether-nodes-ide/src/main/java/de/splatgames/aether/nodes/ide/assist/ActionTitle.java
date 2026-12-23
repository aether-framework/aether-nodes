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

package de.splatgames.aether.nodes.ide.assist;

import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;

/**
 * Holds the rule for titles that an editor shows as one entry of a list.
 *
 * @author Erik Pförtner
 * @since 0.2.0
 */
final class ActionTitle {

    /**
     * Title of a fix whose message has no visible text.
     */
    @NotNull
    private static final String FALLBACK = "Apply the suggested fix";

    /**
     * Prevents construction of the static helper.
     */
    private ActionTitle() {
        throw new AssertionError("no instances");
    }

    /**
     * Accepts a title that a language chose.
     *
     * <p>The message of the exception leaves the title out, because it can repeat text of the file.
     *
     * @param title the title to check
     * @return the same title
     * @throws IllegalArgumentException if the title is blank or has more than one line
     */
    @NotNull
    @Contract("_ -> param1")
    static String require(@NotNull final String title) {
        if (title.isBlank()) {
            throw new IllegalArgumentException("the title of a code action is not blank");
        }
        for (int index = 0; index < title.length(); index++) {
            if (breaksLine(title.charAt(index))) {
                throw new IllegalArgumentException(
                        "the title of a code action is one line without control characters, found one at " + index);
            }
        }
        return title;
    }

    /**
     * Turns the message of a suggestion into a title.
     *
     * <p>A message may have several lines or none; neither is a mistake of the language, so nothing is rejected here.
     *
     * @param message the plain message
     * @return the message with each run of line breaks and control characters as one space, or a general title when
     *         nothing is left
     */
    @NotNull
    @Contract(pure = true)
    static String fromMessage(@NotNull final String message) {
        final StringBuilder title = new StringBuilder(message.length());
        boolean gap = false;
        for (int index = 0; index < message.length(); index++) {
            final char character = message.charAt(index);
            if (breaksLine(character)) {
                gap = true;
            } else {
                if (gap) {
                    title.append(' ');
                    gap = false;
                }
                title.append(character);
            }
        }
        final String stripped = title.toString().strip();
        return stripped.isEmpty() ? FALLBACK : stripped;
    }

    /**
     * Reports whether a character may not stand in a one-line title.
     *
     * @param character the UTF-16 unit
     * @return whether it is a control character or a Unicode line or paragraph separator
     */
    private static boolean breaksLine(final char character) {
        return Character.isISOControl(character) || character == '\u2028' || character == '\u2029';
    }
}
