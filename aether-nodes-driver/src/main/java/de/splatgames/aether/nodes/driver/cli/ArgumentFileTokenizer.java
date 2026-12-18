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

package de.splatgames.aether.nodes.driver.cli;

import de.splatgames.aether.nodes.control.Cancellation;
import de.splatgames.aether.nodes.diagnostic.Diagnostic;
import de.splatgames.aether.nodes.diagnostic.DiagnosticList;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Range;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/**
 * Tokenizes decoded argument-file text with JDK-compatible quoting, escaping, comments, and separators.
 *
 * <p>Unlike the JDK tokenizer, a physical line break in a quote and end of text in a quote are diagnostics. Nested
 * argument files are diagnosed and omitted. The loop is iterative and polls cancellation every 65,536 characters.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class ArgumentFileTokenizer {

    /**
     * Cancellation polling interval in UTF-16 units.
     */
    private static final int CANCELLATION_INTERVAL = 65_536;

    /**
     * Prevents construction of the stateless tokenizer.
     */
    private ArgumentFileTokenizer() {
    }

    /**
     * Tokenizes one decoded file and records one-based token start lines.
     *
     * @param text decoded argument-file text, without an initial BOM
     * @param file path as written after {@code @}
     * @param cancellation cancellation token polled at a bounded interval
     * @return immutable accepted tokens and diagnostics
     * @throws NullPointerException if an argument is {@code null}
     * @throws de.splatgames.aether.nodes.control.CancelledException if cancellation is requested
     */
    @NotNull
    static Result tokenize(@NotNull final String text,
            @NotNull final Path file,
            @NotNull final Cancellation cancellation) {
        Objects.requireNonNull(text, "text");
        Objects.requireNonNull(file, "file");
        Objects.requireNonNull(cancellation, "cancellation");
        final List<Token> tokens = new ArrayList<>();
        final List<Diagnostic> diagnostics = new ArrayList<>();
        final StringBuilder token = new StringBuilder();
        int index = 0;
        int line = 1;
        int tokenLine = 1;
        int tokenIndex = 0;
        long nextCancellationCheck = 0L;
        boolean inToken = false;
        char quote = 0;
        while (index < text.length()) {
            if (index >= nextCancellationCheck) {
                cancellation.checkCancelled();
                nextCancellationCheck = (long) index + CANCELLATION_INTERVAL;
            }
            final char character = text.charAt(index);
            if (!inToken) {
                if (isHorizontalSeparator(character)) {
                    index++;
                    continue;
                }
                if (character == '\r' || character == '\n') {
                    index = skipLineBreak(text, index);
                    line++;
                    continue;
                }
                if (character == '#') {
                    while (index < text.length()
                            && text.charAt(index) != '\r' && text.charAt(index) != '\n') {
                        if (index >= nextCancellationCheck) {
                            cancellation.checkCancelled();
                            nextCancellationCheck = (long) index + CANCELLATION_INTERVAL;
                        }
                        index++;
                    }
                    continue;
                }
                inToken = true;
                tokenLine = line;
            }
            if (quote != 0) {
                if (character == quote) {
                    quote = 0;
                    index++;
                    continue;
                }
                if (character == '\r' || character == '\n') {
                    diagnostics.add(CliDiagnostics.lineBreakInQuote(file, line));
                    token.setLength(0);
                    inToken = false;
                    quote = 0;
                    index = skipLineBreak(text, index);
                    line++;
                    continue;
                }
                if (character == '\\') {
                    if (index + 1 >= text.length()) {
                        index = text.length();
                        continue;
                    }
                    final char escaped = text.charAt(index + 1);
                    if (escaped == '\r' || escaped == '\n') {
                        index = skipLineBreak(text, index + 1);
                        line++;
                        while (index < text.length() && isContinuationSeparator(text.charAt(index))) {
                            if (index >= nextCancellationCheck) {
                                cancellation.checkCancelled();
                                nextCancellationCheck = (long) index + CANCELLATION_INTERVAL;
                            }
                            final char separator = text.charAt(index);
                            if (separator == '\r' || separator == '\n') {
                                index = skipLineBreak(text, index);
                                line++;
                            } else {
                                index++;
                            }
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
                    index += 2;
                    continue;
                }
                token.append(character);
                index++;
                continue;
            }
            if (character == '\'' || character == '"') {
                quote = character;
                index++;
                continue;
            }
            if (isHorizontalSeparator(character) || character == '\r' || character == '\n') {
                if (addToken(token.toString(), tokenLine, tokenIndex, file, tokens, diagnostics)) {
                    tokenIndex++;
                }
                token.setLength(0);
                inToken = false;
                if (character == '\r' || character == '\n') {
                    index = skipLineBreak(text, index);
                    line++;
                } else {
                    index++;
                }
                continue;
            }
            token.append(character);
            index++;
        }
        cancellation.checkCancelled();
        if (quote != 0) {
            diagnostics.add(CliDiagnostics.unterminatedFileQuote(file));
        } else if (inToken && addToken(token.toString(), tokenLine, tokenIndex, file, tokens, diagnostics)) {
            tokenIndex++;
        }
        return new Result(tokens, DiagnosticList.of(diagnostics));
    }

    /**
     * Converts one completed token, handling escaped and nested {@code @} forms.
     *
     * @param raw completed token text
     * @param line one-based token start line
     * @param index next accepted token index
     * @param file containing file path
     * @param tokens accepted-token destination
     * @param diagnostics diagnostic destination
     * @return whether the token was accepted
     */
    private static boolean addToken(@NotNull final String raw,
            final int line,
            final int index,
            @NotNull final Path file,
            @NotNull final List<Token> tokens,
            @NotNull final List<Diagnostic> diagnostics) {
        if (raw.length() > 1 && raw.charAt(0) == '@') {
            if (raw.charAt(1) == '@') {
                tokens.add(new Token(raw.substring(1), line, index));
                return true;
            }
            diagnostics.add(CliDiagnostics.nestedArgumentFile(file, line, raw.substring(1)));
            return false;
        }
        tokens.add(new Token(raw, line, index));
        return true;
    }

    /**
     * Identifies ordinary token separators other than line endings.
     *
     * @param character candidate character
     * @return whether it is space, tab, or form feed
     */
    private static boolean isHorizontalSeparator(final char character) {
        return character == ' ' || character == '\t' || character == '\f';
    }

    /**
     * Identifies whitespace skipped after a quoted backslash continuation.
     *
     * @param character candidate character
     * @return whether it is a JDK argument-file separator
     */
    private static boolean isContinuationSeparator(final char character) {
        return isHorizontalSeparator(character) || character == '\r' || character == '\n';
    }

    /**
     * Advances over LF, CR, or one CRLF pair.
     *
     * @param text complete file text
     * @param index index of CR or LF
     * @return index immediately after the physical line break
     */
    private static int skipLineBreak(@NotNull final String text, final int index) {
        return text.charAt(index) == '\r' && index + 1 < text.length() && text.charAt(index + 1) == '\n'
                ? index + 2 : index + 1;
    }

    /**
     * Holds one accepted file token with its one-based start line and zero-based file-token index.
     *
     * @param text token text after {@code @@} unescaping
     * @param line one-based start line
     * @param index zero-based accepted token index
     * @author Erik Pförtner
     * @since 0.1.0
     */
    record Token(@NotNull String text,
            @Range(from = 1, to = Integer.MAX_VALUE) int line,
            @Range(from = 0, to = Integer.MAX_VALUE) int index) {

        /**
         * Validates token provenance.
         *
         * @throws NullPointerException if {@code text} is {@code null}
         * @throws IllegalArgumentException if {@code line < 1} or {@code index} is negative
         */
        @SuppressWarnings("RequireJavadocComplete")
        Token {
            Objects.requireNonNull(text, "text");
            if (line < 1) {
                throw new IllegalArgumentException("argument-file token line must be positive: " + line);
            }
            if (index < 0) {
                throw new IllegalArgumentException("argument-file token index must be non-negative: " + index);
            }
        }
    }

    /**
     * Holds accepted tokens and tokenizer diagnostics.
     *
     * @param tokens accepted tokens in encounter order
     * @param diagnostics diagnostics in encounter order
     * @author Erik Pförtner
     * @since 0.1.0
     */
    record Result(@NotNull List<Token> tokens, @NotNull DiagnosticList diagnostics) {

        /**
         * Copies tokens and validates both components.
         *
         * @throws NullPointerException if a component or token is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        Result {
            tokens = List.copyOf(Objects.requireNonNull(tokens, "tokens"));
            Objects.requireNonNull(diagnostics, "diagnostics");
        }
    }
}
