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

package de.splatgames.aether.nodes.maven.plugin;

import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.Objects;

/**
 * Classifies one short-format driver line for Maven logging without parsing source paths.
 *
 * <p>The scanner recognizes ASCII severity labels in locationless, path-line-column, invalid-span, and unknown-source
 * forms. A path may contain colons and label words. The line-and-column pass therefore runs before the broader
 * path-label fallback. Work is linear in line length and uses no regular expression. The stateless classifier is
 * thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class DiagnosticLines {

    /**
     * Prevents construction of the stateless classifier.
     */
    private DiagnosticLines() {
    }

    /**
     * Defines the three Maven logging levels produced by short-format classification.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    enum Level {

        /**
         * Logs compiler errors and internal errors through Maven's error channel.
         */
        ERROR,

        /**
         * Logs compiler warnings through Maven's warning channel.
         */
        WARN,

        /**
         * Logs informational, hint, note, help, and unrecognized lines through Maven's information channel.
         */
        INFO
    }

    /**
     * Classifies a complete driver line by its short-format severity label.
     *
     * <p>Labels and position digits are ASCII and case-sensitive. Fallback labels require a non-empty prefix;
     * unrecognized lines are informational.
     *
     * @param line complete line without a terminator
     * @return Maven logging level
     * @throws NullPointerException if {@code line} is {@code null}
     */
    @NotNull
    static Level classify(@NotNull final String line) {
        Objects.requireNonNull(line, "line");
        final Level locationless = labelAt(line, 0);
        if (locationless != null) {
            return locationless;
        }

        int separator = line.indexOf(": ");
        while (separator >= 0) {
            final Level level = labelAt(line, separator + 2);
            if (level != null && hasLineAndColumn(line, separator)) {
                return level;
            }
            separator = line.indexOf(": ", separator + 2);
        }

        separator = line.indexOf(": ");
        while (separator >= 0) {
            final Level level = labelAt(line, separator + 2);
            if (separator > 0 && level != null) {
                return level;
            }
            separator = line.indexOf(": ", separator + 2);
        }
        return Level.INFO;
    }

    /**
     * Matches a recognized label whose following character proves a short-format field boundary.
     *
     * @param line complete line
     * @param index candidate label start
     * @return matched level, or {@code null} when no label starts at the index
     */
    @Nullable
    private static Level labelAt(@NotNull final String line, final int index) {
        if (matches(line, index, "internal error")) {
            return Level.ERROR;
        }
        if (matches(line, index, "error")) {
            return Level.ERROR;
        }
        if (matches(line, index, "warning")) {
            return Level.WARN;
        }
        if (matches(line, index, "info")
                || matches(line, index, "hint")
                || matches(line, index, "note")
                || matches(line, index, "help")) {
            return Level.INFO;
        }
        return null;
    }

    /**
     * Tests one exact label plus its required {@code '['} or {@code ':'} delimiter.
     *
     * @param line complete line
     * @param index candidate label start
     * @param label ASCII label
     * @return whether the delimited label starts at the index
     */
    private static boolean matches(@NotNull final String line,
            final int index,
            @NotNull final String label) {
        if (!line.startsWith(label, index)) {
            return false;
        }
        final int following = index + label.length();
        if (following >= line.length()) {
            return false;
        }
        final char delimiter = line.charAt(following);
        return delimiter == '[' || delimiter == ':';
    }

    /**
     * Tests whether the text before a label separator ends in {@code :<line>:<column>} with ASCII digits.
     *
     * @param line complete line
     * @param separator colon of the {@code ": "} before a label
     * @return whether a non-empty path and two non-empty decimal fields precede the separator
     */
    private static boolean hasLineAndColumn(@NotNull final String line, final int separator) {
        int cursor = separator - 1;
        final int columnEnd = cursor;
        while (cursor >= 0 && isAsciiDigit(line.charAt(cursor))) {
            cursor--;
        }
        if (cursor == columnEnd || cursor < 0 || line.charAt(cursor) != ':') {
            return false;
        }
        cursor--;
        final int lineEnd = cursor;
        while (cursor >= 0 && isAsciiDigit(line.charAt(cursor))) {
            cursor--;
        }
        return cursor != lineEnd && cursor > 0 && line.charAt(cursor) == ':';
    }

    /**
     * Tests the deliberately narrow position-digit grammar.
     *
     * @param value candidate character
     * @return whether the character lies between {@code '0'} and {@code '9'}
     */
    private static boolean isAsciiDigit(final char value) {
        return value >= '0' && value <= '9';
    }
}
