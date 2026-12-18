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

package de.splatgames.aether.nodes.testkit.dump;

import de.splatgames.aether.nodes.Language;
import de.splatgames.aether.nodes.LanguageResult;
import de.splatgames.aether.nodes.diagnostic.message.Arg;
import de.splatgames.aether.nodes.kind.EnumKinds;
import de.splatgames.aether.nodes.kind.KindDeclaration;
import de.splatgames.aether.nodes.kind.KindSpec;
import de.splatgames.aether.nodes.kind.SyntaxKind;
import de.splatgames.aether.nodes.lex.CharClass;
import de.splatgames.aether.nodes.lex.LexCodes;
import de.splatgames.aether.nodes.lex.Lexer;
import de.splatgames.aether.nodes.lex.TokenBuffer;
import de.splatgames.aether.nodes.parse.ParseOptions;
import de.splatgames.aether.nodes.parse.ParseTracer;
import de.splatgames.aether.nodes.parse.Parser;
import de.splatgames.aether.nodes.source.SourceLimits;
import de.splatgames.aether.nodes.syntax.SyntaxTree;
import de.splatgames.aether.nodes.syntax.green.GreenElement;
import de.splatgames.aether.nodes.syntax.green.GreenNode;
import de.splatgames.aether.nodes.syntax.green.GreenToken;
import org.jetbrains.annotations.NotNull;

import java.util.List;
import java.util.Objects;
import java.util.function.Consumer;

/**
 * Supplies the deterministic probe language and detached trees used by dump tests.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class TinyLanguage {

    /**
     * Enum-to-kind mapping for every test-language value.
     */
    @NotNull
    private static final EnumKinds<TinyKind> KINDS = EnumKinds.of(TinyKind.class);

    /**
     * Scanner for identifiers, numbers, plus signs, trivia and malformed characters.
     */
    @NotNull
    private static final Lexer LEXER = context -> {
        if (context.eatIf(CharClass.ASCII_IDENT_START)) {
            context.eatWhile(CharClass.ASCII_IDENT_PART);
            return kind(TinyKind.IDENT);
        }
        if (context.eatIf(CharClass.ASCII_DIGIT)) {
            context.eatWhile(CharClass.ASCII_DIGIT);
            return kind(TinyKind.NUMBER);
        }
        if (context.eatIf(CharClass.PATTERN_WHITE_SPACE)) {
            context.eatWhile(CharClass.PATTERN_WHITE_SPACE);
            return kind(TinyKind.WHITESPACE);
        }
        if (context.eat('+')) {
            return kind(TinyKind.PLUS);
        }
        context.advanceCodePoint();
        context.error(LexCodes.UNEXPECTED_CHARACTER,
                LexCodes.UNEXPECTED_CHARACTER.template().bind(Arg.code("char", context.lexeme())));
        return kind(TinyKind.UNKNOWN);
    };

    /**
     * Reusable language whose recovery wraps malformed tokens in ERROR nodes.
     */
    @NotNull
    private static final Language LANGUAGE = builder(ParseOptions.defaults(), TinyLanguage::recover).build();

    /**
     * Prevents construction of the test support container.
     */
    private TinyLanguage() {
        throw new AssertionError("no instances");
    }

    /**
     * Parses named test input through the reusable recovery grammar.
     *
     * @param text the complete source text
     * @return the finished syntax-tree result
     * @throws NullPointerException if {@code text} is {@code null}
     */
    @NotNull
    public static LanguageResult<SyntaxTree> parse(@NotNull final String text) {
        return LANGUAGE.parse("cfg.tiny", Objects.requireNonNull(text, "text"));
    }

    /**
     * Parses input while sending events to a caller-supplied tracer.
     *
     * @param text the complete source text
     * @param tracer the parser tracer
     * @return the finished syntax-tree result
     * @throws NullPointerException if an argument is {@code null}
     */
    @NotNull
    static LanguageResult<SyntaxTree> parse(@NotNull final String text, @NotNull final ParseTracer tracer) {
        Objects.requireNonNull(text, "text");
        Objects.requireNonNull(tracer, "tracer");
        final Language language = builder(ParseOptions.defaults().withTracer(tracer), TinyLanguage::recover).build();
        return language.parse("cfg.tiny", text);
    }

    /**
     * Parses input with a custom root-content rule and caller-selected tree mode.
     *
     * @param text the complete source text
     * @param tracer the parser tracer
     * @param options parser settings whose tracer is replaced
     * @param entry the custom root-content rule
     * @return the finished syntax-tree result
     * @throws NullPointerException if an argument is {@code null}
     */
    @NotNull
    static LanguageResult<SyntaxTree> parse(@NotNull final String text, @NotNull final ParseTracer tracer,
                                            @NotNull final ParseOptions options,
                                            @NotNull final Consumer<Parser> entry) {
        Objects.requireNonNull(text, "text");
        Objects.requireNonNull(tracer, "tracer");
        Objects.requireNonNull(options, "options");
        Objects.requireNonNull(entry, "entry");
        final Language language = builder(options.withTracer(tracer), entry).build();
        return language.parse("cfg.tiny", text);
    }

    /**
     * Runs a custom value-mode rule while sending minus-one marker indices to a tracer.
     *
     * @param text the complete source text
     * @param tracer the parser tracer
     * @param entry the value-mode parser actions
     * @return a finished result carrying the literal value {@code ok}
     * @throws NullPointerException if an argument is {@code null}
     */
    @NotNull
    static LanguageResult<String> parseValue(@NotNull final String text, @NotNull final ParseTracer tracer,
                                              @NotNull final Consumer<Parser> entry) {
        Objects.requireNonNull(text, "text");
        Objects.requireNonNull(tracer, "tracer");
        Objects.requireNonNull(entry, "entry");
        final Language language = LANGUAGE.toBuilder()
                .parseOptions(ParseOptions.defaults().withTracer(tracer))
                .build();
        return language.parseValue(text, parser -> parser, parser -> {
            entry.accept(parser);
            return "ok";
        });
    }

    /**
     * Produces an empty-input value result with a null value and no diagnostics.
     *
     * @return a finished result whose tree-typed value is null
     */
    @NotNull
    static LanguageResult<SyntaxTree> nullValueWithoutDiagnostics() {
        return LANGUAGE.<Parser, SyntaxTree>parseValue("", parser -> parser, parser -> null);
    }

    /**
     * Produces a result rejected before tokenization by a one-unit source-length limit.
     *
     * @param text text whose length must exceed one
     * @return a finished result with a null tree value
     * @throws NullPointerException if {@code text} is {@code null}
     */
    @NotNull
    static LanguageResult<SyntaxTree> parseWithoutTree(@NotNull final String text) {
        Objects.requireNonNull(text, "text");
        final Language language = LANGUAGE.toBuilder()
                .sourceLimits(SourceLimits.defaults().withMaxUnitLength(1))
                .build();
        return language.parse("cfg.tiny", text);
    }

    /**
     * Returns the token buffer produced for one source.
     *
     * @param text the complete source text
     * @return the non-null parsed token buffer
     * @throws NullPointerException if {@code text} is {@code null}
     */
    @NotNull
    static TokenBuffer tokens(@NotNull final String text) {
        return Objects.requireNonNull(parse(text).tokens(), "tokens");
    }

    /**
     * Builds a detached chain of NODE wrappers around one IDENT token.
     *
     * @param depth the non-negative wrapper count
     * @return a detached syntax tree with text {@code x}
     * @throws IllegalArgumentException if {@code depth} is negative
     */
    @NotNull
    public static SyntaxTree detached(final int depth) {
        if (depth < 0) {
            throw new IllegalArgumentException("depth must be non-negative: " + depth);
        }
        GreenElement element = GreenToken.of(kind(TinyKind.IDENT), "x");
        for (int level = 0; level < depth; level++) {
            element = GreenNode.of(kind(TinyKind.NODE), List.of(element));
        }
        if (element instanceof final GreenNode node) {
            return SyntaxTree.detached(node);
        }
        return SyntaxTree.detached(GreenNode.of(kind(TinyKind.ROOT), List.of(element)));
    }

    /**
     * Resolves one test declaration to its interned syntax kind.
     *
     * @param declaration the declaration to resolve
     * @return the registered syntax kind
     */
    @NotNull
    public static SyntaxKind kind(@NotNull final TinyKind declaration) {
        return KINDS.kind(Objects.requireNonNull(declaration, "declaration"));
    }

    /**
     * Consumes all significant tokens with the standard malformed-token recovery rule.
     *
     * @param parser the active parser cursor
     */
    private static void recover(@NotNull final Parser parser) {
        new TinyGrammar(parser).file();
    }

    /**
     * Creates a tree-language builder around one root-content rule.
     *
     * @param options immutable parser settings
     * @param entry the root-content rule
     * @return a new language builder
     */
    @NotNull
    private static Language.Builder builder(@NotNull final ParseOptions options,
                                            @NotNull final Consumer<Parser> entry) {
        return Language.builder("tiny", KINDS, LEXER)
                .parseOptions(options)
                .tree(kind(TinyKind.ROOT), TinyGrammar::new, grammar -> entry.accept(grammar.parser));
    }

    /**
     * Declares the complete probe-language vocabulary.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @SuppressWarnings("ImmutableEnumChecker")
    public enum TinyKind implements KindDeclaration {

        /**
         * Identifier token.
         */
        IDENT(KindSpec.token()),

        /**
         * Decimal number token.
         */
        NUMBER(KindSpec.token()),

        /**
         * Plus-sign token.
         */
        PLUS(KindSpec.fixed("+")),

        /**
         * Whitespace trivia token.
         */
        WHITESPACE(KindSpec.trivia()),

        /**
         * Required malformed-input token.
         */
        UNKNOWN(KindSpec.errorToken()),

        /**
         * Required end-of-file token.
         */
        EOF(KindSpec.eof()),

        /**
         * Driver-owned document root.
         */
        ROOT(KindSpec.node()),

        /**
         * Required parser recovery node.
         */
        ERROR(KindSpec.errorNode()),

        /**
         * Detached-chain wrapper node.
         */
        NODE(KindSpec.node());

        /**
         * Immutable kind properties copied during registration.
         */
        @NotNull
        private final KindSpec spec;

        /**
         * Creates one kind declaration.
         *
         * @param spec the immutable kind properties
         */
        TinyKind(@NotNull final KindSpec spec) {
            this.spec = spec;
        }

        /**
         * Returns immutable kind properties.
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
     * Consumes complete source contents and recovers malformed tokens.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class TinyGrammar {

        /**
         * Active parser cursor.
         */
        @NotNull
        private final Parser parser;

        /**
         * Captures the active parser.
         *
         * @param parser the active parser
         */
        private TinyGrammar(@NotNull final Parser parser) {
            this.parser = parser;
        }

        /**
         * Consumes all significant tokens while wrapping malformed spellings.
         */
        private void file() {
            while (!this.parser.atEof()) {
                if (this.parser.at(kind(TinyKind.UNKNOWN))) {
                    this.parser.bumpError("stray token");
                } else {
                    this.parser.bump();
                }
            }
        }
    }
}
