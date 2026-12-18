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
import de.splatgames.aether.nodes.lex.EnumLexer;
import de.splatgames.aether.nodes.lex.LexContext;
import de.splatgames.aether.nodes.lex.LexOptions;
import de.splatgames.aether.nodes.lex.Lexer;
import de.splatgames.aether.nodes.preprocess.token.MiniCpp;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies exact single-token recognition shared by token macro operations.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class SingleTokenLexerTest {

    @Test
    @DisplayName("exact lexer accepts one significant token covering all text")
    void acceptsOneToken() {
        final SyntaxKind kind = SingleTokenLexer.kindOf(
                MiniCpp.LEXER, MiniCpp.VOCABULARY, LexOptions.defaults(), "name");

        assertThat(kind).isSameAs(MiniCpp.KINDS.kind(MiniCpp.Kind.IDENT));
    }

    @Test
    @DisplayName("exact lexer rejects empty, trivia, multiple, diagnosed, and virtual outputs")
    void rejectsNonExactOutputs() {
        final EnumLexer<MiniCpp.Kind> withVirtual = new EnumLexer<>() {
            /**
             * Consumes one ordinary token.
             *
             * @param cx the active cursor
             * @return the identifier declaration
             */
            @NotNull
            @Override
            public MiniCpp.Kind next(@NotNull final LexContext cx) {
                cx.advance();
                return MiniCpp.Kind.IDENT;
            }

            /**
             * Appends a zero-width token before EOF.
             *
             * @param cx the active completion context
             */
            @Override
            public void finish(@NotNull final LexContext cx) {
                cx.emitVirtual(MiniCpp.KINDS.kind(MiniCpp.Kind.VIRTUAL));
            }
        };
        final Lexer virtualLexer = Lexer.of(MiniCpp.KINDS, withVirtual);

        assertAll(
                () -> assertThat(kindOf("")).isNull(),
                () -> assertThat(kindOf(" ")).isNull(),
                () -> assertThat(kindOf("a b")).isNull(),
                () -> assertThat(kindOf("\"unterminated")).isNull(),
                () -> assertThat(SingleTokenLexer.kindOf(
                        virtualLexer, MiniCpp.VOCABULARY, LexOptions.defaults(), "a")).isNull(),
                () -> assertThatIllegalArgumentException().isThrownBy(() -> SingleTokenLexer.kindOf(
                        MiniCpp.LEXER, MiniCpp.VOCABULARY,
                        LexOptions.defaults().withRange(0, 1), "a")));
    }

    /**
     * Runs the exact-token check with fixture defaults.
     *
     * @param text the candidate text
     * @return the recognized kind, or {@code null}
     */
    @org.jetbrains.annotations.Nullable
    private static SyntaxKind kindOf(@NotNull final String text) {
        return SingleTokenLexer.kindOf(MiniCpp.LEXER, MiniCpp.VOCABULARY, LexOptions.defaults(), text);
    }
}
