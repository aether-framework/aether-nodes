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

package de.splatgames.aether.nodes.preprocess.token.internal;

import de.splatgames.aether.nodes.kind.SyntaxKind;
import de.splatgames.aether.nodes.kind.Vocabulary;
import de.splatgames.aether.nodes.lex.LexOptions;
import de.splatgames.aether.nodes.lex.Lexer;
import de.splatgames.aether.nodes.lex.TokenBuffer;
import de.splatgames.aether.nodes.lex.Tokenizer;
import de.splatgames.aether.nodes.source.SourceUnit;
import de.splatgames.aether.nodes.source.text.SourceText;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.Objects;

/**
 * Applies one shared exact-token validation rule for paste, stringize, and synthesized output.
 *
 * <p>Each call allocates a fresh standalone single-unit source map. Language implementations with a cheaper lexical
 * recognizer can avoid that cost for paste operations by supplying their own rule.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@ApiStatus.Internal
public final class SingleTokenLexer {

    /**
     * Prevents construction of the stateless validator.
     */
    private SingleTokenLexer() {
        throw new AssertionError("no instances");
    }

    /**
     * Returns the kind when text lexes as exactly one ordinary significant token covering all input.
     *
     * @param lexer the lexer to invoke
     * @param vocabulary the governing vocabulary
     * @param options whole-input lexer options
     * @param text the complete candidate spelling
     * @return the sole token kind, or {@code null} for empty, diagnosed, virtual, trivia, or multiple-token input
     * @throws NullPointerException if an argument is {@code null}
     * @throws IllegalArgumentException if {@code options} selects a range
     */
    @Nullable
    public static SyntaxKind kindOf(@NotNull final Lexer lexer,
            @NotNull final Vocabulary vocabulary,
            @NotNull final LexOptions options,
            @NotNull final String text) {
        Objects.requireNonNull(lexer, "lexer");
        Objects.requireNonNull(vocabulary, "vocabulary");
        Objects.requireNonNull(options, "options");
        Objects.requireNonNull(text, "text");
        if (options.hasRange()) {
            throw new IllegalArgumentException("single-token lexing requires whole-input options");
        }
        if (text.isEmpty()) {
            return null;
        }
        final SourceUnit unit = SourceUnit.standalone(SourceText.of("<single token>", text));
        final TokenBuffer tokens = Tokenizer.tokenize(unit, vocabulary, lexer, options);
        if (tokens.size() != 2 || !tokens.diagnostics().isEmpty()) {
            return null;
        }
        final SyntaxKind kind = tokens.kind(0);
        if (kind.isTrivia() || kind.isEof() || kind.isVirtual()
                || tokens.start(0) != 0 || tokens.end(0) != text.length()) {
            return null;
        }
        return kind;
    }
}
