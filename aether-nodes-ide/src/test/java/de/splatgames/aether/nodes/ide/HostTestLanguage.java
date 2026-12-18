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

package de.splatgames.aether.nodes.ide;

import de.splatgames.aether.nodes.Language;
import de.splatgames.aether.nodes.diagnostic.message.Arg;
import de.splatgames.aether.nodes.kind.EnumKinds;
import de.splatgames.aether.nodes.kind.KindDeclaration;
import de.splatgames.aether.nodes.kind.KindSpec;
import de.splatgames.aether.nodes.kind.SyntaxKind;
import de.splatgames.aether.nodes.lex.CharClass;
import de.splatgames.aether.nodes.lex.LexCodes;
import de.splatgames.aether.nodes.lex.LexContext;
import de.splatgames.aether.nodes.lex.LexOptions;
import de.splatgames.aether.nodes.lex.Lexer;
import de.splatgames.aether.nodes.lex.ModeTable;
import de.splatgames.aether.nodes.parse.Parser;
import org.jetbrains.annotations.NotNull;

import java.util.Objects;

/**
 * Defines the tiny lossless language shared by analysis-host tests.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class HostTestLanguage {

    /**
     * Registered declarations and vocabulary.
     */
    @NotNull
    static final EnumKinds<TestKind> KINDS = EnumKinds.of(TestKind.class);

    /**
     * Stateless translation-local lexer suitable for incremental relexing.
     */
    @NotNull
    static final Lexer LEXER = HostTestLanguage::lex;

    /**
     * Reusable lossless test language.
     */
    @NotNull
    static final Language LANGUAGE = Language.builder("host-test", KINDS, LEXER)
            .tree(TestKind.ROOT, Grammar::new, Grammar::file)
            .build();

    /**
     * Syntax-provider adapter used by ordinary host fixtures.
     */
    @NotNull
    static final SyntaxProvider SYNTAX = (text, sources, unit, diagnostics, cancellation) ->
            new ParsedFile(text, LANGUAGE.parse(unit, diagnostics, cancellation));

    /**
     * Prevents construction of the fixture holder.
     */
    private HostTestLanguage() {
    }

    /**
     * Creates ordinary language features without an additional diagnostics provider.
     *
     * @return a fresh immutable feature registration
     */
    @NotNull
    static LanguageFeatures features() {
        return LanguageFeatures.builder("tiny")
                .fileExtensions("tiny")
                .syntax(SYNTAX)
                .build();
    }

    /**
     * Creates lexer options that record all incremental columns.
     *
     * @return fresh options with a fresh mode table
     */
    @NotNull
    static LexOptions relexOptions() {
        return LexOptions.defaults()
                .withStates(ModeTable.create(LexOptions.defaults().initialModes()))
                .withLookahead(true);
    }

    /**
     * Scans one tiny-language token.
     *
     * @param context the active lexer context
     * @return the consumed token kind
     */
    @NotNull
    private static SyntaxKind lex(@NotNull final LexContext context) {
        Objects.requireNonNull(context, "context");
        if (context.eatIf(CharClass.ASCII_IDENT_START)) {
            context.eatWhile(CharClass.ASCII_IDENT_PART);
            return kind(TestKind.WORD);
        }
        if (context.eat('+')) {
            return kind(TestKind.PLUS);
        }
        if (context.eat('!')) {
            return kind(TestKind.BANG);
        }
        if (context.eat('\r')) {
            context.eat('\n');
            return kind(TestKind.NEWLINE);
        }
        if (context.eat('\n')) {
            return kind(TestKind.NEWLINE);
        }
        if (context.eatIf(CharClass.HORIZONTAL_SPACE)) {
            context.eatWhile(CharClass.HORIZONTAL_SPACE);
            return kind(TestKind.SPACE);
        }
        context.advanceCodePoint();
        context.error(LexCodes.UNEXPECTED_CHARACTER,
                LexCodes.UNEXPECTED_CHARACTER.template().bind(Arg.code("char", context.lexeme())));
        return kind(TestKind.ERROR_TOKEN);
    }

    /**
     * Resolves one declaration to its registered kind.
     *
     * @param declaration the enum declaration
     * @return the interned syntax kind
     */
    @NotNull
    private static SyntaxKind kind(@NotNull final TestKind declaration) {
        return KINDS.kind(declaration);
    }

    /**
     * Declares the complete tiny-language vocabulary.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @SuppressWarnings("ImmutableEnumChecker")
    enum TestKind implements KindDeclaration {
        /**
         * Identifier-like word token.
         */
        WORD(KindSpec.token()),
        /**
         * Plus operator token.
         */
        PLUS(KindSpec.fixed("+")),
        /**
         * Token that deliberately triggers one parser error.
         */
        BANG(KindSpec.fixed("!")),
        /**
         * Horizontal trivia.
         */
        SPACE(KindSpec.trivia()),
        /**
         * CR, LF or CRLF trivia.
         */
        NEWLINE(KindSpec.trivia()),
        /**
         * Malformed-character token.
         */
        ERROR_TOKEN(KindSpec.errorToken()),
        /**
         * Required end-of-file token.
         */
        EOF(KindSpec.eof()),
        /**
         * Lossless document root.
         */
        ROOT(KindSpec.node()),
        /**
         * Required parser fallback node.
         */
        ERROR_NODE(KindSpec.errorNode());

        /**
         * Immutable declaration properties.
         */
        @NotNull
        private final KindSpec spec;

        /**
         * Creates one declaration.
         *
         * @param spec the immutable declaration properties
         */
        TestKind(@NotNull final KindSpec spec) {
            this.spec = spec;
        }

        /**
         * Returns immutable declaration properties.
         *
         * @return the declaration specification
         */
        @NotNull
        @Override
        public KindSpec spec() {
            return this.spec;
        }
    }

    /**
     * Consumes all significant tokens and reports a parser error for every bang token.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class Grammar {

        /**
         * Active parser cursor.
         */
        @NotNull
        private final Parser parser;

        /**
         * Captures one active parser.
         *
         * @param parser the active parser cursor
         */
        private Grammar(@NotNull final Parser parser) {
            this.parser = parser;
        }

        /**
         * Consumes the complete document without recursion.
         */
        private void file() {
            while (!this.parser.atEof()) {
                if (this.parser.at(kind(TestKind.BANG))) {
                    this.parser.expected("word");
                    this.parser.errorExpected();
                }
                this.parser.bump();
            }
        }
    }
}
