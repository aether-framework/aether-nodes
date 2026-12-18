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
import de.splatgames.aether.nodes.lex.Lexer;
import de.splatgames.aether.nodes.parse.Marker;
import de.splatgames.aether.nodes.parse.Parser;
import de.splatgames.aether.nodes.syntax.SyntaxTree;
import de.splatgames.aether.nodes.syntax.green.GreenNode;
import de.splatgames.aether.nodes.syntax.green.GreenToken;
import org.jetbrains.annotations.NotNull;

import java.util.List;
import java.util.Objects;

/**
 * Defines the block-and-comment language shared by syntax-feature tests.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class StructureTestLanguage {

    /**
     * Canonical comment-rich fixture text.
     */
    public static final String TEXT = "a { # c1\n  b {\n  }\n}\n/* x\n y */\n# tail\n";

    /**
     * Registered block-language declarations and vocabulary.
     */
    @NotNull
    public static final EnumKinds<TestKind> KINDS = EnumKinds.of(TestKind.class);

    /**
     * Stateless block-language lexer.
     */
    @NotNull
    public static final Lexer LEXER = StructureTestLanguage::lex;

    /**
     * Reusable lossless block language.
     */
    @NotNull
    public static final Language LANGUAGE = Language.builder("structure-test", KINDS, LEXER)
            .tree(TestKind.ROOT, Grammar::new, Grammar::file)
            .build();

    /**
     * Ordinary syntax-provider adapter.
     */
    @NotNull
    public static final SyntaxProvider SYNTAX = (text, sources, unit, diagnostics, cancellation) ->
            new ParsedFile(text, LANGUAGE.parse(unit, diagnostics, cancellation));

    /**
     * Prevents construction of the fixture holder.
     */
    private StructureTestLanguage() {
        throw new AssertionError("no instances");
    }

    /**
     * Resolves a declaration to its interned syntax kind.
     *
     * @param declaration the enum declaration
     * @return the registered kind
     */
    @NotNull
    public static SyntaxKind kind(@NotNull final TestKind declaration) {
        return KINDS.kind(Objects.requireNonNull(declaration, "declaration"));
    }

    /**
     * Creates an analysis host for one feature registration.
     *
     * @param features the immutable language features
     * @return a new host
     */
    @NotNull
    public static AnalysisHost host(@NotNull final LanguageFeatures features) {
        return AnalysisHost.builder(Objects.requireNonNull(features, "features")).build();
    }

    /**
     * Applies one overlay and returns its assigned file id.
     *
     * @param host the open host
     * @param path the canonical overlay path
     * @param text the overlay text
     * @return the assigned host-local file id
     */
    @NotNull
    public static FileId open(@NotNull final AnalysisHost host, @NotNull final VfsPath path,
                              @NotNull final String text) {
        Objects.requireNonNull(host, "host").apply(WorkspaceChange.builder()
                .setOverlay(Objects.requireNonNull(path, "path"), Objects.requireNonNull(text, "text"), List.of())
                .build());
        return Objects.requireNonNull(host.snapshot().fileId(path));
    }

    /**
     * Creates a syntax provider that builds arbitrarily deep valid block trees iteratively.
     *
     * @return an iterative provider for text shaped as {@code "a{".repeat(n) + "}".repeat(n)}
     */
    @NotNull
    public static SyntaxProvider deepSyntax() {
        return (text, sources, unit, diagnostics, cancellation) -> {
            final int depth = text.length() / 3;
            final GreenToken word = GreenToken.of(kind(TestKind.WORD), "a");
            final GreenToken left = GreenToken.of(kind(TestKind.LBRACE), "{");
            final GreenToken right = GreenToken.of(kind(TestKind.RBRACE), "}");
            GreenNode current = GreenNode.of(kind(TestKind.BLOCK), List.of(word, left, right));
            for (int index = 1; index < depth; index++) {
                if ((index & 1_023) == 0) {
                    cancellation.checkCancelled();
                }
                current = GreenNode.of(kind(TestKind.BLOCK), List.of(word, left, current, right));
            }
            final GreenNode root = GreenNode.of(
                    kind(TestKind.ROOT), List.of(current, GreenToken.of(kind(TestKind.EOF), "")));
            return new ParsedFile(text, SyntaxTree.of(root, unit.id()));
        };
    }

    /**
     * Scans one block-language token or trivia piece.
     *
     * @param context the active lexer context
     * @return the consumed kind
     */
    @NotNull
    private static SyntaxKind lex(@NotNull final LexContext context) {
        Objects.requireNonNull(context, "context");
        if (context.eatIf(CharClass.ASCII_IDENT_START)) {
            context.eatWhile(CharClass.ASCII_IDENT_PART);
            return kind(TestKind.WORD);
        }
        if (context.eat('{')) {
            return kind(TestKind.LBRACE);
        }
        if (context.eat('}')) {
            return kind(TestKind.RBRACE);
        }
        if (context.eat('#')) {
            while (!context.atEnd() && context.peek() != '\r' && context.peek() != '\n') {
                context.advance();
            }
            return kind(TestKind.COMMENT);
        }
        if (context.eat("/*")) {
            context.eatThrough("*/");
            return kind(TestKind.COMMENT);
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
        return kind(TestKind.ERR);
    }

    /**
     * Declares the block-language vocabulary.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @SuppressWarnings("ImmutableEnumChecker")
    public enum TestKind implements KindDeclaration {
        /**
         * Identifier-like word token.
         */
        WORD(KindSpec.token()),
        /**
         * Opening brace token.
         */
        LBRACE(KindSpec.fixed("{")),
        /**
         * Closing brace token.
         */
        RBRACE(KindSpec.fixed("}")),
        /**
         * Horizontal whitespace trivia.
         */
        SPACE(KindSpec.trivia()),
        /**
         * Line-break trivia.
         */
        NEWLINE(KindSpec.trivia()),
        /**
         * Line or block comment trivia.
         */
        COMMENT(KindSpec.comment()),
        /**
         * Malformed-character token.
         */
        ERR(KindSpec.errorToken()),
        /**
         * Required end-of-file token.
         */
        EOF(KindSpec.eof()),
        /**
         * Lossless document root.
         */
        ROOT(KindSpec.node()),
        /**
         * One named optional-brace block.
         */
        BLOCK(KindSpec.node()),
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
         * Captures declaration properties.
         *
         * @param spec the immutable properties
         */
        TestKind(@NotNull final KindSpec spec) {
            this.spec = spec;
        }

        /**
         * Returns declaration properties.
         *
         * @return the immutable kind specification
         */
        @NotNull
        @Override
        public KindSpec spec() {
            return this.spec;
        }
    }

    /**
     * Parses words as optionally braced nested blocks.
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
         * Parses the complete file with recovery for unexpected tokens.
         */
        private void file() {
            while (!this.parser.atEof()) {
                if (this.parser.at(kind(TestKind.WORD))) {
                    this.item();
                } else {
                    this.parser.bumpError("unexpected token");
                }
            }
        }

        /**
         * Parses one word and its optional nested brace body.
         */
        private void item() {
            final Marker block = this.parser.open();
            this.parser.bump();
            if (this.parser.eat(kind(TestKind.LBRACE))) {
                while (!this.parser.atEof() && !this.parser.at(kind(TestKind.RBRACE))) {
                    if (this.parser.at(kind(TestKind.WORD))) {
                        this.item();
                    } else {
                        this.parser.bumpError("unexpected token");
                    }
                }
                this.parser.expect(kind(TestKind.RBRACE));
            }
            block.complete(kind(TestKind.BLOCK));
        }
    }
}
