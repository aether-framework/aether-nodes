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

import de.splatgames.aether.nodes.diagnostic.DiagnosticList;
import org.jetbrains.annotations.NotNull;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/**
 * Tokenizes an options environment variable with quote and ASCII-separator rules.
 *
 * <p>Backslashes and number signs are ordinary characters. Work is linear in the in-memory text length.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class EnvironmentTokenizer {

    /**
     * Prevents construction of the stateless tokenizer.
     */
    private EnvironmentTokenizer() {
    }

    /**
     * Tokenizes one variable and reports a final unmatched quote as {@code AN0812}.
     *
     * @param text environment-variable value
     * @param variable non-empty variable name
     * @return immutable tokens and diagnostics
     * @throws NullPointerException if an argument is {@code null}
     * @throws IllegalArgumentException if {@code variable} is empty
     */
    @NotNull
    static Result tokenize(@NotNull final String text, @NotNull final String variable) {
        Objects.requireNonNull(text, "text");
        Objects.requireNonNull(variable, "variable");
        if (variable.isEmpty()) {
            throw new IllegalArgumentException("environment variable name must not be empty");
        }
        final List<String> tokens = new ArrayList<>();
        final StringBuilder token = new StringBuilder();
        boolean inToken = false;
        char quote = 0;
        for (int index = 0; index < text.length(); index++) {
            final char character = text.charAt(index);
            if (quote != 0) {
                if (character == quote) {
                    quote = 0;
                } else {
                    token.append(character);
                }
                inToken = true;
            } else if (character == '\'' || character == '"') {
                quote = character;
                inToken = true;
            } else if (isSeparator(character)) {
                if (inToken) {
                    tokens.add(token.toString());
                    token.setLength(0);
                    inToken = false;
                }
            } else {
                token.append(character);
                inToken = true;
            }
        }
        final DiagnosticList diagnostics;
        if (quote != 0) {
            diagnostics = DiagnosticList.of(List.of(CliDiagnostics.unterminatedEnvironmentQuote(variable)));
        } else {
            if (inToken) {
                tokens.add(token.toString());
            }
            diagnostics = DiagnosticList.empty();
        }
        return new Result(tokens, diagnostics);
    }

    /**
     * Identifies separators used by the JDK environment-option tokenizer.
     *
     * @param character candidate character
     * @return whether it separates tokens outside a quote
     */
    private static boolean isSeparator(final char character) {
        return character == ' ' || character == '\t' || character == '\n'
                || character == '\r' || character == '\f';
    }

    /**
     * Holds environment tokens and any unmatched-quote diagnostic.
     *
     * @param tokens completed tokens in encounter order
     * @param diagnostics empty or one {@code AN0812} diagnostic
     * @author Erik Pförtner
     * @since 0.1.0
     */
    record Result(@NotNull List<String> tokens, @NotNull DiagnosticList diagnostics) {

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
