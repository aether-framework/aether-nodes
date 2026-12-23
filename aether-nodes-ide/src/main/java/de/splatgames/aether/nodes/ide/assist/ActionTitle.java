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

import de.splatgames.aether.nodes.diagnostic.suggest.Suggestion;
import de.splatgames.aether.nodes.diagnostic.suggest.TextEdit;
import de.splatgames.aether.nodes.ide.internal.OneLine;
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
     * Title of a fix without a message whose edit has no short name either.
     */
    @NotNull
    private static final String FALLBACK = "Apply the suggested fix";

    /**
     * Longest replacement that a title repeats, in UTF-16 units.
     */
    private static final int MAX_SHOWN = 80;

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
     * @throws IllegalArgumentException if the title is blank or not one line
     */
    @NotNull
    @Contract("_ -> param1")
    static String require(@NotNull final String title) {
        return OneLine.require("the title of a code action", title);
    }

    /**
     * Finds the title of a suggestion.
     *
     * <p>The message of the language always wins, because only the language knows what a change means. It often says
     * why a change makes sense and not what it is, so a short text that replaces another follows it, unless the message
     * has it in backquotes already. The form is the one of the compact help in a terminal. Two fixes with one message
     * and different texts therefore have different titles.
     *
     * <p>An insertion or a deletion shows only in the text around it, and several edits have no name in common. Such a
     * fix has the message alone, or a general title without one.
     *
     * <p>A message may have several lines or none; neither is a mistake of the language, so nothing is rejected here.
     *
     * @param suggestion the suggestion of a diagnostic
     * @return one line: the message with each run of line breaks and control characters as one space, possibly followed
     *         by the new text, such as {@code a key with a similar name exists: `port`}; when nothing is left of the
     *         message, a title such as {@code Change to `port`} or a general one
     */
    @NotNull
    @Contract(pure = true)
    static String of(@NotNull final Suggestion suggestion) {
        final String message = OneLine.joined(suggestion.message().toPlainString()).strip();
        final TextEdit edit = suggestion.edits().size() == 1 ? suggestion.edits().getFirst() : null;
        if (edit == null || edit.isInsertion() || !isShown(edit.replacement())) {
            return message.isEmpty() ? FALLBACK : message;
        }
        final String shown = "`" + edit.replacement() + "`";
        if (message.isEmpty()) {
            return "Change to " + shown;
        }
        return message.contains(shown) ? message : message + ": " + shown;
    }

    /**
     * Reports whether a title can repeat a replacement as it is.
     *
     * @param replacement the new text
     * @return whether it is short, visible, on one line and free of the character that marks code in a title
     */
    private static boolean isShown(@NotNull final String replacement) {
        return !replacement.isBlank() && replacement.length() <= MAX_SHOWN
                && replacement.indexOf('`') < 0 && OneLine.indexOfBreak(replacement) < 0;
    }
}
