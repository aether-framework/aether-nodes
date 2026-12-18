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

package de.splatgames.aether.nodes.format.comment;

import de.splatgames.aether.nodes.Language;
import de.splatgames.aether.nodes.LanguageResult;
import de.splatgames.aether.nodes.kind.EnumKinds;
import de.splatgames.aether.nodes.kind.KindDeclaration;
import de.splatgames.aether.nodes.kind.KindSet;
import de.splatgames.aether.nodes.kind.KindSpec;
import de.splatgames.aether.nodes.kind.SyntaxKind;
import de.splatgames.aether.nodes.lex.CharClass;
import de.splatgames.aether.nodes.lex.Lexer;
import de.splatgames.aether.nodes.lex.NumberShape;
import de.splatgames.aether.nodes.lex.RuleLexer;
import de.splatgames.aether.nodes.parse.CompletedMarker;
import de.splatgames.aether.nodes.parse.Marker;
import de.splatgames.aether.nodes.parse.Parser;
import de.splatgames.aether.nodes.syntax.SyntaxTree;
import de.splatgames.aether.nodes.syntax.green.GreenElement;
import de.splatgames.aether.nodes.syntax.green.GreenNode;
import de.splatgames.aether.nodes.syntax.green.GreenToken;
import de.splatgames.aether.nodes.syntax.green.GreenTrivia;
import org.jetbrains.annotations.NotNull;

import java.util.List;
import java.util.Objects;

/**
 * Supplies a small lossless expression language with line and block comments for formatter tests.
 *
 * <p>Vocabulary and green-tree factories are public test fixtures so comment and CST formatter packages share exactly
 * the same language shapes.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class CommentTestLanguage {

    /**
     * Complete enum mapping and vocabulary.
     */
    @NotNull
    public static final EnumKinds<Kind> KINDS = EnumKinds.of(Kind.class);

    /**
     * Lexer retaining horizontal whitespace, physical newlines and comments as trivia.
     */
    @NotNull
    private static final Lexer LEXER = RuleLexer.builder(KINDS)
            .whitespace(CharClass.HORIZONTAL_SPACE, Kind.WHITESPACE)
            .newlines(Kind.NEWLINE)
            .lineComment("#", Kind.COMMENT)
            .blockComment("/*", "*/", false, Kind.COMMENT)
            .identifiers(CharClass.ASCII_IDENT_START, CharClass.ASCII_IDENT_PART, Kind.IDENT)
            .number(NumberShape.decimalInteger(), Kind.NUMBER)
            .punctuation()
            .build();

    /**
     * Reusable immutable tree language.
     */
    @NotNull
    private static final Language LANGUAGE = Language.builder("comment-test", KINDS, LEXER)
            .tree(kind(Kind.FILE), Grammar::new, Grammar::file)
            .build();

    /**
     * Prevents construction of the static fixture.
     */
    private CommentTestLanguage() {
    }

    /**
     * Parses one complete source into a non-null lossless syntax tree.
     *
     * @param text exact source text
     * @return the recovered tree
     */
    @NotNull
    public static SyntaxTree parse(@NotNull final String text) {
        final LanguageResult<SyntaxTree> result = LANGUAGE.parse("comment.test", Objects.requireNonNull(text, "text"));
        return Objects.requireNonNull(result.value(), "tree");
    }

    /**
     * Returns the singleton comment-kind set.
     *
     * @return kinds selected by placement tests
     */
    @NotNull
    public static KindSet comments() {
        return KindSet.of(kind(Kind.COMMENT));
    }

    /**
     * Resolves one enum declaration to its interned kind.
     *
     * @param declaration the declaration to resolve
     * @return the registered syntax kind
     */
    @NotNull
    public static SyntaxKind kind(@NotNull final Kind declaration) {
        return KINDS.kind(Objects.requireNonNull(declaration, "declaration"));
    }

    /**
     * Creates a detached tree whose root uses the file kind.
     *
     * @param children root children in document order
     * @return a new positioned tree
     */
    @NotNull
    public static SyntaxTree tree(@NotNull final List<? extends GreenElement> children) {
        return SyntaxTree.detached(GreenNode.of(kind(Kind.FILE), children));
    }

    /**
     * Creates one green node of the declared kind.
     *
     * @param kind node declaration
     * @param children children in document order
     * @return a new green node
     */
    @NotNull
    public static GreenNode node(@NotNull final Kind kind, @NotNull final List<? extends GreenElement> children) {
        return GreenNode.of(CommentTestLanguage.kind(kind), children);
    }

    /**
     * Creates one green token with copied trivia lists.
     *
     * @param kind token declaration
     * @param text exact token text, possibly empty for {@link Kind#VIRTUAL}
     * @param leading leading trivia in document order
     * @param trailing trailing trivia in document order
     * @return a new green token
     */
    @NotNull
    public static GreenToken token(@NotNull final Kind kind, @NotNull final String text,
                            @NotNull final List<GreenTrivia> leading,
                            @NotNull final List<GreenTrivia> trailing) {
        return GreenToken.of(CommentTestLanguage.kind(kind), text, leading, trailing);
    }

    /**
     * Creates one green trivia piece from any registered trivia kind.
     *
     * @param kind trivia kind, including one from a foreign registry
     * @param text non-empty exact trivia text
     * @return a new green trivia value
     */
    @NotNull
    public static GreenTrivia trivia(@NotNull final SyntaxKind kind, @NotNull final String text) {
        return new GreenTrivia(kind, text);
    }

    /**
     * Declares token, trivia and node roles for placement fixtures.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @SuppressWarnings("ImmutableEnumChecker")
    public enum Kind implements KindDeclaration {

        /**
         * Identifier token.
         */
        IDENT(KindSpec.token()),

        /**
         * Decimal integer token.
         */
        NUMBER(KindSpec.token()),

        /**
         * Assignment punctuation.
         */
        EQ(KindSpec.fixed("=")),

        /**
         * Addition punctuation.
         */
        PLUS(KindSpec.fixed("+")),

        /**
         * List separator punctuation.
         */
        COMMA(KindSpec.fixed(",")),

        /**
         * Opening list bracket.
         */
        L_BRACKET(KindSpec.fixed("[")),

        /**
         * Closing list bracket.
         */
        R_BRACKET(KindSpec.fixed("]")),

        /**
         * Horizontal-space trivia.
         */
        WHITESPACE(KindSpec.trivia()),

        /**
         * Physical-line-terminator trivia.
         */
        NEWLINE(KindSpec.trivia()),

        /**
         * Line or block comment trivia.
         */
        COMMENT(KindSpec.comment()),

        /**
         * Token retaining malformed source text.
         */
        UNKNOWN(KindSpec.errorToken()),

        /**
         * Required end-of-file token.
         */
        EOF(KindSpec.eof()),

        /**
         * Driver-owned file root.
         */
        FILE(KindSpec.node()),

        /**
         * Name-assignment entry.
         */
        ENTRY(KindSpec.node()),

        /**
         * Left-associative addition expression.
         */
        BINARY(KindSpec.node()),

        /**
         * Identifier or number atom.
         */
        LITERAL(KindSpec.node()),

        /**
         * Bracketed expression list.
         */
        LIST(KindSpec.node()),

        /**
         * Required parser recovery node.
         */
        ERROR(KindSpec.errorNode()),

        /**
         * Token-less node used by hand-built trees.
         */
        EMPTY(KindSpec.node()),

        /**
         * Zero-width token used by hand-built trees.
         */
        VIRTUAL(KindSpec.token());

        /**
         * Immutable declaration properties copied during registration.
         */
        @NotNull
        private final KindSpec spec;

        /**
         * Creates one declaration.
         *
         * @param spec immutable kind properties
         */
        Kind(@NotNull final KindSpec spec) {
            this.spec = Objects.requireNonNull(spec, "spec");
        }

        /**
         * Returns immutable declaration properties.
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
     * Builds entry, binary, literal and list nodes directly on the parser primitive.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class Grammar {

        /**
         * Active single-use parser cursor.
         */
        @NotNull
        private final Parser parser;

        /**
         * Captures one active parser cursor.
         *
         * @param parser the parser owned by one facade call
         */
        Grammar(@NotNull final Parser parser) {
            this.parser = Objects.requireNonNull(parser, "parser");
        }

        /**
         * Consumes entries and wraps unexpected significant tokens in error nodes.
         */
        void file() {
            while (!this.parser.atEof()) {
                if (this.parser.at(kind(Kind.IDENT))) {
                    this.entry();
                } else {
                    final Marker error = this.parser.open();
                    this.parser.bump();
                    error.complete(kind(Kind.ERROR));
                }
            }
        }

        /**
         * Parses one identifier, equals sign and expression under an entry node.
         */
        private void entry() {
            final Marker entry = this.parser.open();
            this.parser.bump();
            this.parser.expect(kind(Kind.EQ));
            this.expression();
            entry.complete(kind(Kind.ENTRY));
        }

        /**
         * Parses a left-associative addition expression.
         *
         * @return the completed expression node
         */
        @NotNull
        private CompletedMarker expression() {
            CompletedMarker left = this.atom();
            while (this.parser.eat(kind(Kind.PLUS))) {
                final Marker binary = left.precede();
                this.atom();
                left = binary.complete(kind(Kind.BINARY));
            }
            return left;
        }

        /**
         * Parses a literal or bracketed list, recovering one unexpected token as an error node.
         *
         * @return the completed atom node
         */
        @NotNull
        private CompletedMarker atom() {
            if (this.parser.at(kind(Kind.IDENT)) || this.parser.at(kind(Kind.NUMBER))) {
                final Marker literal = this.parser.open();
                this.parser.bump();
                return literal.complete(kind(Kind.LITERAL));
            }
            if (this.parser.at(kind(Kind.L_BRACKET))) {
                final Marker list = this.parser.open();
                this.parser.bump();
                while (!this.parser.at(kind(Kind.R_BRACKET)) && !this.parser.atEof()) {
                    this.expression();
                    if (!this.parser.eat(kind(Kind.COMMA))) {
                        break;
                    }
                }
                this.parser.expect(kind(Kind.R_BRACKET));
                return list.complete(kind(Kind.LIST));
            }
            final Marker error = this.parser.open();
            if (!this.parser.atEof()) {
                this.parser.bump();
            } else {
                this.parser.errorExpected();
            }
            return error.complete(kind(Kind.ERROR));
        }
    }
}
