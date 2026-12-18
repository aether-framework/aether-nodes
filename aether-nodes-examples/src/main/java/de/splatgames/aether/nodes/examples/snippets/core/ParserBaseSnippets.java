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

package de.splatgames.aether.nodes.examples.snippets.core;

import de.splatgames.aether.nodes.diagnostic.report.Diagnostics;
import de.splatgames.aether.nodes.kind.EnumKinds;
import de.splatgames.aether.nodes.kind.KindDeclaration;
import de.splatgames.aether.nodes.kind.KindSpec;
import de.splatgames.aether.nodes.kind.SyntaxKind;
import de.splatgames.aether.nodes.lex.CharClass;
import de.splatgames.aether.nodes.lex.Lexer;
import de.splatgames.aether.nodes.lex.NumberShape;
import de.splatgames.aether.nodes.lex.RuleLexer;
import de.splatgames.aether.nodes.lex.TokenBuffer;
import de.splatgames.aether.nodes.lex.Tokenizer;
import de.splatgames.aether.nodes.parse.ParseOptions;
import de.splatgames.aether.nodes.parse.ParseResult;
import de.splatgames.aether.nodes.parse.ParseTracer;
import de.splatgames.aether.nodes.parse.Parser;
import de.splatgames.aether.nodes.parse.Parsing;
import de.splatgames.aether.nodes.parse.grammar.ParserBase;
import de.splatgames.aether.nodes.source.SourceUnit;
import de.splatgames.aether.nodes.source.text.SourceText;
import org.jetbrains.annotations.NotNull;

import java.util.List;

/**
 * Supplies complete beginner-grammar examples included from public API JavaDoc.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class ParserBaseSnippets {

    /**
     * Enum mapping and complete snippet vocabulary.
     */
    @NotNull
    private static final EnumKinds<SnippetKind> KINDS = EnumKinds.of(SnippetKind.class);

    /**
     * Lexer for identifiers, decimal numbers, punctuation and horizontal space.
     */
    @NotNull
    private static final Lexer LEXER = RuleLexer.builder(KINDS.vocabulary())
            .whitespace(CharClass.HORIZONTAL_SPACE, kind(SnippetKind.WHITESPACE))
            .identifiers(CharClass.ASCII_IDENT_START, CharClass.ASCII_IDENT_PART, kind(SnippetKind.IDENT))
            .number(NumberShape.decimalInteger(), kind(SnippetKind.NUMBER))
            .punctuation()
            .build();

    /**
     * Prevents construction of the snippet container.
     */
    private ParserBaseSnippets() {
        throw new AssertionError("no instances");
    }

    /**
     * Parses one method signature through a {@link ParserBase} subclass.
     *
     * @return the literal recovered signature value
     */
    @NotNull
    public static Signature signatureParser() {
        final TokenBuffer tokens = tokens("void foo(String s, int[] a)");
        // @formatter:off
        // @start region="signatureParser"
        final ParseResult<Signature> result = Parsing.parse(
                tokens, parser -> new SignatureParser(parser, KINDS),
                SignatureParser::signature);
        return result.valueOrThrow();
        // @end
        // @formatter:on
    }

    /**
     * Maps a decimal overflow to the framework's existing lexical diagnostic.
     *
     * @return the literal diagnostic message
     */
    @NotNull
    public static String takeLongLiteral() {
        // @formatter:off
        // @start region="takeLongLiteral"
        final ParseResult<Long> result = Parsing.parse(
                tokens("9223372036854775808"), parser -> new SignatureParser(parser, KINDS),
                SignatureParser::number);
        return result.diagnostics().getFirst().message().toPlainString();
        // @end
        // @formatter:on
    }

    /**
     * Parses an unmodifiable separated list while leaving delimiter handling in the grammar.
     *
     * @return slash-separated values in source order
     */
    @NotNull
    public static String separatedList() {
        // @formatter:off
        // @start region="separatedList"
        final ParseResult<List<String>> result = Parsing.parse(
                tokens("(x, y, z)"), parser -> new SignatureParser(parser, KINDS),
                SignatureParser::names);
        return String.join("/", result.valueOrThrow());
        // @end
        // @formatter:on
    }

    /**
     * Captures one deterministic human-readable parser trace.
     *
     * @return the literal line-oriented trace
     * @throws IllegalStateException if tree-mode parsing does not produce an event stream
     */
    @NotNull
    public static String printingTracer() {
        // @formatter:off
        // @start region="printingTracer"
        final StringBuilder trace = new StringBuilder();
        final ParseOptions options = ParseOptions.tree()
                .withTracer(ParseTracer.printing(trace, false));
        final ParseResult<Void> result = Parsing.parseTree(
                tokens("x"), kind(SnippetKind.ROOT), options, Diagnostics.create(),
                parser -> parser, parser -> parser.expect(kind(SnippetKind.IDENT)));
        if (result.events() == null) {
            throw new IllegalStateException("tree parse did not produce events");
        }
        return trace.toString();
        // @end
        // @formatter:on
    }

    /**
     * Runs one task on a platform thread with an explicit stack-size hint.
     *
     * @return whether the worker uses the documented name prefix
     */
    public static boolean largeStackParse() {
        // @formatter:off
        // @start region="largeStackParse"
        final String threadName = Parsing.onLargeStack(8L << 20,
                () -> Thread.currentThread().getName());
        return threadName.startsWith("aether-nodes-large-stack-");
        // @end
        // @formatter:on
    }

    /**
     * Tokenizes one complete snippet source.
     *
     * @param text the complete source text
     * @return a lossless token buffer
     */
    @NotNull
    private static TokenBuffer tokens(@NotNull final String text) {
        final SourceUnit unit = SourceUnit.standalone(SourceText.of("parser-base.example", text));
        return Tokenizer.tokenize(unit, KINDS.vocabulary(), LEXER);
    }

    /**
     * Resolves one snippet declaration through the shared registry.
     *
     * @param declaration the declaration constant
     * @return the interned syntax kind
     */
    @NotNull
    private static SyntaxKind kind(@NotNull final SnippetKind declaration) {
        return KINDS.kind(declaration);
    }

    /**
     * Implements the signature, number and separated-list entry rules used by the snippets.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class SignatureParser extends ParserBase<SnippetKind> {

        /**
         * Creates one grammar object for one parser.
         *
         * @param parser the single-use parser
         * @param kinds the snippet enum binding
         */
        private SignatureParser(@NotNull final Parser parser, @NotNull final EnumKinds<SnippetKind> kinds) {
            super(parser, kinds);
        }

        /**
         * Parses one method signature.
         *
         * @return the recovered signature
         */
        @NotNull
        private Signature signature() {
            final String returnType = this.type();
            final String name = this.takeText(SnippetKind.IDENT);
            this.expect(SnippetKind.L_PAREN);
            final List<String> parameters = this.separated(
                    SnippetKind.COMMA, SnippetKind.R_PAREN,
                    this.set(SnippetKind.IDENT), this::parameter);
            this.expect(SnippetKind.R_PAREN);
            return new Signature(returnType, name, parameters);
        }

        /**
         * Decodes one decimal number token.
         *
         * @return the decoded value or zero after a diagnostic
         */
        private long number() {
            return this.takeLong(SnippetKind.NUMBER);
        }

        /**
         * Parses one parenthesized list of identifier names.
         *
         * @return the unmodifiable names in source order
         */
        @NotNull
        private List<String> names() {
            this.expect(SnippetKind.L_PAREN);
            final List<String> values = this.separated(
                    SnippetKind.COMMA, SnippetKind.R_PAREN,
                    this.set(SnippetKind.IDENT), () -> this.takeText(SnippetKind.IDENT));
            this.expect(SnippetKind.R_PAREN);
            return values;
        }

        /**
         * Parses one parameter as a type/name pair.
         *
         * @return the recovered parameter spelling
         */
        @NotNull
        private String parameter() {
            return this.type() + " " + this.takeText(SnippetKind.IDENT);
        }

        /**
         * Parses one identifier type with an optional array suffix.
         *
         * @return the recovered type spelling
         */
        @NotNull
        private String type() {
            final String name = this.takeText(SnippetKind.IDENT);
            if (!this.eat(SnippetKind.L_BRACKET)) {
                return name;
            }
            this.expect(SnippetKind.R_BRACKET);
            return name + "[]";
        }
    }

    /**
     * Represents the signature returned by the beginner-grammar snippet.
     *
     * @param returnType the recovered return-type spelling
     * @param name the recovered method name
     * @param parameters parameter spellings in source order
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public record Signature(@NotNull String returnType, @NotNull String name,
                            @NotNull List<String> parameters) {
    }

    /**
     * Declares token and node kinds used by every snippet in the class.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @SuppressWarnings("ImmutableEnumChecker")
    private enum SnippetKind implements KindDeclaration {

        /**
         * Identifier token.
         */
        IDENT(KindSpec.token()),

        /**
         * Decimal-number token.
         */
        NUMBER(KindSpec.token()),

        /**
         * Comma separator.
         */
        COMMA(KindSpec.fixed(",")),

        /**
         * Opening parenthesis.
         */
        L_PAREN(KindSpec.fixed("(")),

        /**
         * Closing parenthesis.
         */
        R_PAREN(KindSpec.fixed(")")),

        /**
         * Opening bracket.
         */
        L_BRACKET(KindSpec.fixed("[")),

        /**
         * Closing bracket.
         */
        R_BRACKET(KindSpec.fixed("]")),

        /**
         * Horizontal-space trivia.
         */
        WHITESPACE(KindSpec.trivia()),

        /**
         * Required EOF token.
         */
        EOF(KindSpec.eof()),

        /**
         * Required error token.
         */
        ERROR_TOKEN(KindSpec.errorToken()),

        /**
         * Complete syntax root.
         */
        ROOT(KindSpec.node()),

        /**
         * Required error node.
         */
        ERROR_NODE(KindSpec.errorNode());

        /**
         * Immutable properties copied into the registry.
         */
        @NotNull
        private final KindSpec spec;

        /**
         * Creates one declaration constant.
         *
         * @param spec the immutable kind properties
         */
        SnippetKind(@NotNull final KindSpec spec) {
            this.spec = spec;
        }

        /**
         * Returns the declaration properties.
         *
         * @return the immutable kind specification
         */
        @NotNull
        @Override
        public KindSpec spec() {
            return this.spec;
        }
    }
}
