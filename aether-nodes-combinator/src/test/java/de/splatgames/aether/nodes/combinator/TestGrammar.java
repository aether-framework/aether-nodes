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

package de.splatgames.aether.nodes.combinator;

import de.splatgames.aether.nodes.kind.EnumKinds;
import de.splatgames.aether.nodes.kind.KindDeclaration;
import de.splatgames.aether.nodes.kind.KindSpec;
import de.splatgames.aether.nodes.kind.SyntaxKind;
import de.splatgames.aether.nodes.kind.Vocabulary;
import de.splatgames.aether.nodes.lex.CharClass;
import de.splatgames.aether.nodes.lex.LexContext;
import de.splatgames.aether.nodes.lex.Lexer;
import de.splatgames.aether.nodes.lex.TokenBuffer;
import de.splatgames.aether.nodes.lex.Tokenizer;
import de.splatgames.aether.nodes.source.SourceUnit;
import de.splatgames.aether.nodes.source.text.SourceText;
import org.jetbrains.annotations.NotNull;

/**
 * Supplies deterministic kinds and tokenization shared by combinator tests.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class TestGrammar {

    /**
     * Stateless scanner for the test vocabulary.
     */
    @NotNull
    private static final Lexer LEXER = TestGrammar::scan;

    /**
     * Prevents fixture construction.
     */
    private TestGrammar() {
    }

    /**
     * Resolves one declaration through the shared enum mapping.
     *
     * @param declaration the kind declaration
     * @return the interned syntax kind
     */
    @NotNull
    static SyntaxKind kind(@NotNull final TK declaration) {
        return TK.KINDS.kind(declaration);
    }

    /**
     * Returns the shared test vocabulary.
     *
     * @return the immutable vocabulary
     */
    @NotNull
    static Vocabulary vocabulary() {
        return TK.KINDS.vocabulary();
    }

    /**
     * Tokenizes complete text losslessly.
     *
     * @param text the source contents
     * @return an immutable token buffer ending in EOF
     */
    @NotNull
    static TokenBuffer tokens(@NotNull final String text) {
        final SourceUnit unit = SourceUnit.standalone(SourceText.of("combinator.test", text));
        return Tokenizer.tokenize(unit, vocabulary(), LEXER);
    }

    /**
     * Tokenizes text against the independent foreign vocabulary.
     *
     * @param text the source contents
     * @return a foreign-registry token buffer
     */
    @NotNull
    static TokenBuffer foreignTokens(@NotNull final String text) {
        final SourceUnit unit = SourceUnit.standalone(SourceText.of("foreign.test", text));
        return Tokenizer.tokenize(unit, ForeignKind.KINDS.vocabulary(), context -> {
            context.advance();
            return ForeignKind.KINDS.kind(ForeignKind.TOKEN);
        });
    }

    /**
     * Scans one test token.
     *
     * @param context the active lexer cursor
     * @return the registered token kind
     */
    @NotNull
    private static SyntaxKind scan(@NotNull final LexContext context) {
        final int current = context.peekCodePoint();
        if (CharClass.ASCII_LETTER.contains(current) || current == '_') {
            context.advance();
            while (CharClass.ASCII_LETTER.contains(context.peekCodePoint())
                    || CharClass.ASCII_DIGIT.contains(context.peekCodePoint())
                    || context.peekCodePoint() == '_') {
                context.advance();
            }
            return kind(TK.IDENT);
        }
        if (CharClass.ASCII_DIGIT.contains(current)) {
            context.eatWhile(CharClass.ASCII_DIGIT);
            return kind(TK.NUMBER);
        }
        if (CharClass.HORIZONTAL_SPACE.contains(current) || current == '\n' || current == '\r') {
            context.advance();
            while (CharClass.HORIZONTAL_SPACE.contains(context.peekCodePoint())
                    || context.peekCodePoint() == '\n' || context.peekCodePoint() == '\r') {
                context.advance();
            }
            return kind(TK.WS);
        }
        context.advance();
        return switch (current) {
            case '.' -> kind(TK.DOT);
            case ',' -> kind(TK.COMMA);
            case '(' -> kind(TK.LP);
            case ')' -> kind(TK.RP);
            case '<' -> kind(TK.LT);
            case '>' -> kind(TK.GT);
            default -> kind(TK.ERR);
        };
    }

    /**
     * Declares the complete test vocabulary.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @SuppressWarnings("ImmutableEnumChecker")
    enum TK implements KindDeclaration {

        /**
         * Identifier token.
         */
        IDENT(KindSpec.token().withDisplay("identifier")),
        /**
         * Decimal number token.
         */
        NUMBER(KindSpec.token().withDisplay("number")),
        /**
         * Dot punctuation.
         */
        DOT(KindSpec.fixed(".")),
        /**
         * Comma punctuation.
         */
        COMMA(KindSpec.fixed(",")),
        /**
         * Left parenthesis.
         */
        LP(KindSpec.fixed("(")),
        /**
         * Right parenthesis.
         */
        RP(KindSpec.fixed(")")),
        /**
         * Left angle bracket.
         */
        LT(KindSpec.fixed("<")),
        /**
         * Right angle bracket.
         */
        GT(KindSpec.fixed(">")),
        /**
         * Contextual get token.
         */
        GET(KindSpec.contextual("get")),
        /**
         * Whitespace trivia.
         */
        WS(KindSpec.trivia()),
        /**
         * Required error token.
         */
        ERR(KindSpec.errorToken()),
        /**
         * Required end-of-input token.
         */
        EOF(KindSpec.eof()),
        /**
         * Complete parse root.
         */
        ROOT(KindSpec.node()),
        /**
         * Type node.
         */
        TYPE(KindSpec.node()),
        /**
         * Parameter node.
         */
        PARAM(KindSpec.node()),
        /**
         * List node.
         */
        LIST(KindSpec.node()),
        /**
         * Required error node.
         */
        ERROR_NODE(KindSpec.errorNode());

        /**
         * Shared enum mapping and vocabulary.
         */
        @NotNull
        private static final EnumKinds<TK> KINDS = EnumKinds.of(TK.class);

        /**
         * Immutable properties copied into the registry.
         */
        @NotNull
        private final KindSpec spec;

        /**
         * Creates one declaration.
         *
         * @param spec the immutable kind properties
         */
        TK(@NotNull final KindSpec spec) {
            this.spec = spec;
        }

        /**
         * Returns the immutable properties copied at registration.
         *
         * @return the kind specification
         */
        @NotNull
        @Override
        public KindSpec spec() {
            return this.spec;
        }
    }

    /**
     * Declares kinds in a second registry for mismatch tests.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @SuppressWarnings("ImmutableEnumChecker")
    enum ForeignKind implements KindDeclaration {

        /**
         * Foreign significant token.
         */
        TOKEN(KindSpec.token()),
        /**
         * Foreign required error token.
         */
        ERROR_TOKEN(KindSpec.errorToken()),
        /**
         * Foreign required EOF token.
         */
        EOF(KindSpec.eof()),
        /**
         * Foreign node kind.
         */
        NODE(KindSpec.node()),
        /**
         * Foreign required error node.
         */
        ERROR_NODE(KindSpec.errorNode());

        /**
         * Independent enum mapping and vocabulary.
         */
        @NotNull
        static final EnumKinds<ForeignKind> KINDS = EnumKinds.of(ForeignKind.class);

        /**
         * Immutable properties copied into the foreign registry.
         */
        @NotNull
        private final KindSpec spec;

        /**
         * Creates one foreign declaration.
         *
         * @param spec the immutable kind properties
         */
        ForeignKind(@NotNull final KindSpec spec) {
            this.spec = spec;
        }

        /**
         * Returns the immutable properties copied at registration.
         *
         * @return the kind specification
         */
        @NotNull
        @Override
        public KindSpec spec() {
            return this.spec;
        }
    }
}
