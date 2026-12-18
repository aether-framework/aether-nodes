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

import de.splatgames.aether.nodes.kind.SyntaxKind;
import de.splatgames.aether.nodes.kind.Vocabulary;
import de.splatgames.aether.nodes.lex.LexOptions;
import de.splatgames.aether.nodes.lex.Lexer;
import de.splatgames.aether.nodes.preprocess.token.internal.SingleTokenLexer;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.Objects;

/**
 * Decides whether two token spellings concatenate into one valid token.
 *
 * <p>A {@code null} result reports {@code AN0443} and retains both operands. A non-null result must be a significant,
 * non-EOF token kind from the engine vocabulary; violating that callback contract causes {@link IllegalStateException}.
 *
 * <h2>Usage</h2>
 * <!-- @formatter:off -->
 * {@snippet lang=java id=pasteRuleRelex :
 * final PasteRule paste = PasteRule.relex(LEXER, VOCABULARY);
 * final SyntaxKind arrow = paste.glue("-", ">");
 * return arrow == null ? "invalid" : arrow.fixedText();
 * }
 * <!-- @formatter:on -->
 *
 * <h2>Performance and thread safety</h2>
 * {@link #relex(Lexer, Vocabulary)} allocates a fresh single-unit source map for every call. Languages on a hot paste
 * path may supply a cheaper immutable recognizer. Implementations shared between runs must be thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see StringizeRule
 */
@FunctionalInterface
public interface PasteRule {

    /**
     * Returns the kind produced by concatenating two complete spellings.
     *
     * @param left the complete left token spelling
     * @param right the complete right token spelling
     * @return the resulting token kind, or {@code null} when concatenation is invalid
     */
    @ApiStatus.OverrideOnly
    @Nullable
    SyntaxKind glue(@NotNull final String left, @NotNull final String right);

    /**
     * Creates a rule that lexes each concatenated spelling with default options.
     *
     * @param lexer the stateless language lexer
     * @param vocabulary the governing vocabulary
     * @return a new immutable relexing rule
     * @throws NullPointerException if an argument is {@code null}
     */
    @NotNull
    @Contract(value = "_, _ -> new", pure = true)
    static PasteRule relex(@NotNull final Lexer lexer, @NotNull final Vocabulary vocabulary) {
        final Lexer checkedLexer = Objects.requireNonNull(lexer, "lexer");
        final Vocabulary checkedVocabulary = Objects.requireNonNull(vocabulary, "vocabulary");
        return (left, right) -> SingleTokenLexer.kindOf(
                checkedLexer,
                checkedVocabulary,
                LexOptions.defaults(),
                Objects.requireNonNull(left, "left") + Objects.requireNonNull(right, "right"));
    }
}
