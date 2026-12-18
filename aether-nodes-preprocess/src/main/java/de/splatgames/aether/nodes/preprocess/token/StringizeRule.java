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

package de.splatgames.aether.nodes.preprocess.token;

import de.splatgames.aether.nodes.kind.KindSet;
import de.splatgames.aether.nodes.lex.TokenFlags;
import de.splatgames.aether.nodes.lex.TokenInput;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.Objects;

/**
 * Converts one raw macro argument into a token spelling.
 *
 * <p>The engine lexes the returned string and accepts it only when it forms exactly one significant token. Returning
 * {@code null} or invalid text reports {@code AN0450}; the raw operand tokens are substituted as recovery output.
 *
 * <h2>Usage</h2>
 * <!-- @formatter:off -->
 * {@snippet lang=java id=stringizeRuleCStyle :
 * final StringizeRule strings = StringizeRule.cStyle(
 *         KindSet.of(KINDS.kind(Kind.STRING)));
 * final String spelling = strings.stringize(TokenSlice.of(
 *         Tokenizer.tokenize(SourceText.of("<arg>", "a b"), VOCABULARY, LEXER), 0, 3));
 * return spelling;
 * }
 * <!-- @formatter:on -->
 *
 * <h2>Thread safety</h2>
 * Implementations shared by engines or runs must be thread-safe. The built-in C-style rule is immutable and
 * thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see PasteRule
 */
@FunctionalInterface
public interface StringizeRule {

    /**
     * Returns a complete token spelling for one raw argument.
     *
     * @param argument the immutable raw argument slice
     * @return the candidate spelling, or {@code null} to report failure
     */
    @ApiStatus.OverrideOnly
    @Nullable
    String stringize(@NotNull final TokenSlice argument);

    /**
     * Creates a C-style rule that normalizes separation and escapes quotes and backslashes inside selected token kinds.
     *
     * <p>Significant argument tokens are surrounded by double quotes. Every trivia run or non-joint boundary becomes
     * one space. Only {@code "} and {@code \\} inside a selected string or character token are escaped.
     *
     * @param stringAndCharKinds token kinds whose internal quotes and backslashes are escaped
     * @return a new immutable C-style rule
     * @throws NullPointerException if {@code stringAndCharKinds} is {@code null}
     */
    @NotNull
    @Contract(value = "_ -> new", pure = true)
    static StringizeRule cStyle(@NotNull final KindSet stringAndCharKinds) {
        final KindSet selected = Objects.requireNonNull(stringAndCharKinds, "stringAndCharKinds");
        return argument -> stringizeCStyle(Objects.requireNonNull(argument, "argument"), selected);
    }

    /**
     * Builds one normalized quoted spelling.
     *
     * @param argument the raw argument slice
     * @param escapedKinds token kinds whose text needs escaping
     * @return the complete quoted spelling
     */
    @NotNull
    private static String stringizeCStyle(@NotNull final TokenSlice argument, @NotNull final KindSet escapedKinds) {
        final int[] significant = argument.significant();
        final TokenInput tokens = argument.tokens();
        final StringBuilder result = new StringBuilder(argument.text().length() + 2);
        result.append('"');
        for (int position = 0; position < significant.length; position++) {
            final int index = significant[position];
            if (position > 0) {
                final int previous = significant[position - 1];
                boolean separated = (tokens.flags(previous) & TokenFlags.JOINT_WITH_NEXT) == 0;
                for (int gap = previous + 1; gap < index && !separated; gap++) {
                    separated = tokens.kind(gap).isTrivia();
                }
                if (separated) {
                    result.append(' ');
                }
            }
            final String text = tokens.text(index);
            if (escapedKinds.contains(tokens.kind(index))) {
                appendEscaped(result, text);
            } else {
                result.append(text);
            }
        }
        return result.append('"').toString();
    }

    /**
     * Escapes double quotes and backslashes in one selected token spelling.
     *
     * @param target the result builder
     * @param text the complete token spelling
     */
    private static void appendEscaped(@NotNull final StringBuilder target, @NotNull final String text) {
        for (int index = 0; index < text.length(); index++) {
            final char current = text.charAt(index);
            if (current == '"' || current == '\\') {
                target.append('\\');
            }
            target.append(current);
        }
    }
}
