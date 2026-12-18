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

package de.splatgames.aether.nodes.process.exec;

import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Unmodifiable;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/**
 * Provides independent test ports of the tokenizers targeted by {@link ArgumentFiles}.
 *
 * <p>The ports intentionally do not share escaping code with the production writer. They model the released LLVM GNU
 * tokenizer, older and current libiberty backslash handling, and the Java launcher's argument-file scanner.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class ReferenceTokenizers {

    /**
     * Prevents construction of the static test utility.
     */
    private ReferenceTokenizers() {
    }

    /**
     * Tokenizes with released LLVM GNU response-file rules, including omission of empty tokens.
     *
     * @param text response-file text
     * @return immutable token list
     */
    @NotNull
    static @Unmodifiable List<String> llvmGnu(@NotNull final String text) {
        Objects.requireNonNull(text, "text");
        final List<String> result = new ArrayList<>();
        final StringBuilder token = new StringBuilder();
        char quote = 0;
        int index = 0;
        while (index < text.length()) {
            final char character = text.charAt(index);
            if (quote == 0 && gnuWhitespace(character)) {
                if (!token.isEmpty()) {
                    result.add(token.toString());
                    token.setLength(0);
                }
                index++;
            } else if (character == '\\') {
                if (index + 1 < text.length()) {
                    token.append(text.charAt(index + 1));
                    index += 2;
                } else {
                    token.append(character);
                    index++;
                }
            } else if (character == '\'' || character == '"') {
                if (quote == 0) {
                    quote = character;
                    index++;
                } else if (quote == character) {
                    quote = 0;
                    index++;
                } else {
                    token.append(character);
                    index++;
                }
            } else {
                token.append(character);
                index++;
            }
        }
        if (!token.isEmpty()) {
            result.add(token.toString());
        }
        return List.copyOf(result);
    }

    /**
     * Tokenizes with GCC 12 libiberty rules, where backslash escapes any following character.
     *
     * @param text response-file text
     * @return immutable token list
     */
    @NotNull
    static @Unmodifiable List<String> libibertyGcc12(@NotNull final String text) {
        return libiberty(text, false);
    }

    /**
     * Tokenizes with current libiberty double-quote backslash rules.
     *
     * @param text response-file text
     * @return immutable token list
     */
    @NotNull
    static @Unmodifiable List<String> libibertyCurrent(@NotNull final String text) {
        return libiberty(text, true);
    }

    /**
     * Tokenizes Java-launcher argument-file text.
     *
     * @param text argument-file text
     * @return immutable token list
     */
    @NotNull
    static @Unmodifiable List<String> javaLauncher(@NotNull final String text) {
        Objects.requireNonNull(text, "text");
        final List<String> result = new ArrayList<>();
        final StringBuilder token = new StringBuilder();
        char quote = 0;
        boolean inToken = false;
        boolean discard = false;
        int index = 0;
        while (index < text.length()) {
            final char character = text.charAt(index);
            if (quote == 0 && javaWhitespace(character)) {
                if (inToken && !discard) {
                    result.add(token.toString());
                }
                token.setLength(0);
                inToken = false;
                discard = false;
                index++;
                continue;
            }
            if (quote == 0 && character == '#') {
                token.setLength(0);
                inToken = false;
                discard = false;
                while (index < text.length() && text.charAt(index) != '\n' && text.charAt(index) != '\r') {
                    index++;
                }
                continue;
            }
            if (quote == 0 && (character == '\'' || character == '"')) {
                quote = character;
                inToken = true;
                index++;
                continue;
            }
            if (quote != 0 && character == quote) {
                quote = 0;
                inToken = true;
                index++;
                continue;
            }
            if (quote != 0 && (character == '\n' || character == '\r')) {
                if (!discard) {
                    result.add(token.toString());
                }
                token.setLength(0);
                quote = 0;
                inToken = false;
                discard = false;
                index = skipLineEnd(text, index);
                continue;
            }
            if (quote != 0 && character == '\\') {
                if (index + 1 == text.length()) {
                    discard = true;
                    index++;
                    continue;
                }
                final char escaped = text.charAt(index + 1);
                if (escaped == '\n' || escaped == '\r') {
                    index = skipLineEnd(text, index + 1);
                    while (index < text.length() && javaWhitespace(text.charAt(index))) {
                        index++;
                    }
                    continue;
                }
                token.append(switch (escaped) {
                    case 'n' -> '\n';
                    case 'r' -> '\r';
                    case 't' -> '\t';
                    case 'f' -> '\f';
                    default -> escaped;
                });
                inToken = true;
                index += 2;
                continue;
            }
            token.append(character);
            inToken = true;
            index++;
        }
        if (inToken && !discard) {
            result.add(token.toString());
        }
        return List.copyOf(result);
    }

    /**
     * Implements the common libiberty scanner with one selectable double-quote backslash rule.
     *
     * @param text response-file text
     * @param currentRules whether current selective double-quote escapes apply
     * @return immutable token list
     */
    @NotNull
    private static @Unmodifiable List<String> libiberty(@NotNull final String text,
            final boolean currentRules) {
        Objects.requireNonNull(text, "text");
        final List<String> result = new ArrayList<>();
        final StringBuilder token = new StringBuilder();
        char quote = 0;
        boolean inToken = false;
        int index = 0;
        while (index < text.length()) {
            final char character = text.charAt(index);
            if (quote == 0 && libibertyWhitespace(character)) {
                if (inToken) {
                    result.add(token.toString());
                    token.setLength(0);
                    inToken = false;
                }
                index++;
            } else if (character == '\\') {
                if (index + 1 == text.length()) {
                    token.append('\\');
                    inToken = true;
                    index++;
                    continue;
                }
                final char escaped = text.charAt(index + 1);
                if (escaped == '\n') {
                    index += 2;
                    continue;
                }
                final boolean selectiveLiteral = currentRules && quote == '"'
                        && escaped != '$' && escaped != '`' && escaped != '"' && escaped != '\\';
                if (selectiveLiteral) {
                    token.append('\\');
                    index++;
                } else if (currentRules && quote == '\'') {
                    token.append('\\');
                    index++;
                } else {
                    token.append(escaped);
                    inToken = true;
                    index += 2;
                }
            } else if (character == '\'' || character == '"') {
                if (quote == 0) {
                    quote = character;
                    inToken = true;
                    index++;
                } else if (quote == character) {
                    quote = 0;
                    index++;
                } else {
                    token.append(character);
                    inToken = true;
                    index++;
                }
            } else {
                token.append(character);
                inToken = true;
                index++;
            }
        }
        if (inToken) {
            result.add(token.toString());
        }
        return List.copyOf(result);
    }

    /**
     * Reports LLVM GNU whitespace.
     *
     * @param character candidate unit
     * @return {@code true} for space, tab, carriage return, or line feed
     */
    private static boolean gnuWhitespace(final char character) {
        return character == ' ' || character == '\t' || character == '\r' || character == '\n';
    }

    /**
     * Reports libiberty's ASCII whitespace set.
     *
     * @param character candidate unit
     * @return {@code true} for an ASCII spacing character
     */
    private static boolean libibertyWhitespace(final char character) {
        return character == ' ' || character == '\t' || character == '\n' || character == '\r'
                || character == '\f' || character == '\u000B';
    }

    /**
     * Reports Java argument-file separators outside quotes.
     *
     * @param character candidate unit
     * @return {@code true} for space, tab, form feed, carriage return, or line feed
     */
    private static boolean javaWhitespace(final char character) {
        return character == ' ' || character == '\t' || character == '\f'
                || character == '\n' || character == '\r';
    }

    /**
     * Skips one LF, CR, or CRLF sequence.
     *
     * @param text scanned text
     * @param index line-end offset
     * @return offset after the complete line end
     */
    private static int skipLineEnd(@NotNull final String text, final int index) {
        if (text.charAt(index) == '\r' && index + 1 < text.length() && text.charAt(index + 1) == '\n') {
            return index + 2;
        }
        return index + 1;
    }
}
