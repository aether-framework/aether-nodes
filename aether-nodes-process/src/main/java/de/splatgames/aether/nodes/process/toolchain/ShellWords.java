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

package de.splatgames.aether.nodes.process.toolchain;

import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/**
 * Splits a tool environment variable with shell-style quotes but without expansion.
 *
 * <p>The grammar is deliberately smaller than a shell: spaces, tabs, carriage returns and line feeds separate words;
 * single and double quotes group text; adjacent groups join. With backslash escapes enabled, unquoted backslashes quote
 * the next character, while double quotes recognise escapes for quote, backslash, backtick, dollar and line feed. No
 * variables, commands, globs or operators are expanded.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class ShellWords {

    /**
     * Prevents instantiation of the pure parser.
     */
    private ShellWords() {
    }

    /**
     * Splits one environment value into command words.
     *
     * <p>When {@code backslashEscapes} is false, backslash is ordinary in every state, preserving Windows paths.
     * An unterminated quote or trailing unquoted escape returns {@code null}. The operation is linear in
     * {@code value.length()} and never throws for non-null input.
     *
     * @param value environment-variable text
     * @param backslashEscapes whether POSIX-style backslash processing is enabled
     * @return an immutable word list, or {@code null} for incomplete quoting
     * @throws NullPointerException if {@code value} is {@code null}
     */
    @Nullable
    @Contract(pure = true)
    static List<String> split(@NotNull final String value, final boolean backslashEscapes) {
        Objects.requireNonNull(value, "value");
        final List<String> words = new ArrayList<>();
        final StringBuilder word = new StringBuilder();
        State state = State.UNQUOTED;
        boolean started = false;

        for (int index = 0; index < value.length(); index++) {
            final char character = value.charAt(index);
            if (state == State.SINGLE_QUOTED) {
                if (character == '\'') {
                    state = State.UNQUOTED;
                } else {
                    word.append(character);
                }
                continue;
            }
            if (state == State.DOUBLE_QUOTED) {
                if (character == '"') {
                    state = State.UNQUOTED;
                } else if (character == '\\' && backslashEscapes) {
                    if (index + 1 >= value.length()) {
                        return null;
                    }
                    final char next = value.charAt(index + 1);
                    if (next == '"' || next == '\\' || next == '`' || next == '$' || next == '\n') {
                        index++;
                        if (next != '\n') {
                            word.append(next);
                        }
                    } else {
                        word.append(character);
                    }
                } else {
                    word.append(character);
                }
                continue;
            }

            if (isSeparator(character)) {
                if (started) {
                    words.add(word.toString());
                    word.setLength(0);
                    started = false;
                }
            } else if (character == '\'') {
                state = State.SINGLE_QUOTED;
                started = true;
            } else if (character == '"') {
                state = State.DOUBLE_QUOTED;
                started = true;
            } else if (character == '\\' && backslashEscapes) {
                if (index + 1 >= value.length()) {
                    return null;
                }
                word.append(value.charAt(++index));
                started = true;
            } else {
                word.append(character);
                started = true;
            }
        }
        if (state != State.UNQUOTED) {
            return null;
        }
        if (started) {
            words.add(word.toString());
        }
        return List.copyOf(words);
    }

    /**
     * Reports whether one of the four supported whitespace units separates words.
     *
     * @param character candidate UTF-16 unit
     * @return {@code true} for space, tab, carriage return or line feed
     */
    @Contract(pure = true)
    private static boolean isSeparator(final char character) {
        return character == ' ' || character == '\t' || character == '\n' || character == '\r';
    }

    /**
     * Tracks quoting without allocating tokens for delimiters.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private enum State {

        /**
         * Outside quotes.
         */
        UNQUOTED,

        /**
         * Inside literal single quotes.
         */
        SINGLE_QUOTED,

        /**
         * Inside selectively escaped double quotes.
         */
        DOUBLE_QUOTED
    }
}
