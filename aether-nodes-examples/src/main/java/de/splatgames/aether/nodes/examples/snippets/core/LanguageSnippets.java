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

import de.splatgames.aether.nodes.Language;
import de.splatgames.aether.nodes.LanguageResult;
import de.splatgames.aether.nodes.control.Cancellation;
import de.splatgames.aether.nodes.diagnostic.report.Diagnostics;
import de.splatgames.aether.nodes.kind.EnumKinds;
import de.splatgames.aether.nodes.kind.KindDeclaration;
import de.splatgames.aether.nodes.kind.KindSpec;
import de.splatgames.aether.nodes.kind.SyntaxKind;
import de.splatgames.aether.nodes.lex.CharClass;
import de.splatgames.aether.nodes.lex.LexCodes;
import de.splatgames.aether.nodes.lex.Lexer;
import de.splatgames.aether.nodes.lex.TokenBuffer;
import de.splatgames.aether.nodes.lex.Tokenizer;
import de.splatgames.aether.nodes.diagnostic.message.Arg;
import de.splatgames.aether.nodes.parse.ParseOptions;
import de.splatgames.aether.nodes.parse.ParseResult;
import de.splatgames.aether.nodes.parse.Parser;
import de.splatgames.aether.nodes.parse.Parsing;
import de.splatgames.aether.nodes.parse.SyntaxSink;
import de.splatgames.aether.nodes.source.SourceMap;
import de.splatgames.aether.nodes.source.SourceUnit;
import de.splatgames.aether.nodes.source.text.SourceText;
import de.splatgames.aether.nodes.syntax.SyntaxDump;
import de.splatgames.aether.nodes.syntax.SyntaxTree;
import de.splatgames.aether.nodes.syntax.green.GreenTreeSink;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/**
 * Supplies complete language-facade examples included from public API JavaDoc.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class LanguageSnippets {

    /**
     * Complete enum mapping and vocabulary for the snippet language.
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
     * Reusable tree language used by facade and diagnostic snippets.
     */
    @NotNull
    private static final Language TINY = Language.builder("tiny", KINDS, LEXER)
            .tree(kind(TinyKind.ROOT), TinyGrammar::new, TinyGrammar::file)
            .build();

    /**
     * Reusable value-only language used by the evaluator snippet.
     */
    @NotNull
    private static final Language VALUES = Language.builder("tiny-values", KINDS, LEXER).build();

    /**
     * Prevents construction of the snippet container.
     */
    private LanguageSnippets() {
    }

    /**
     * Parses one complete source through the reusable level-one facade.
     *
     * @return a deterministic indented syntax dump
     */
    @NotNull
    public static String facadeParse() {
        // @formatter:off
        // @start region="facadeParse"
        final LanguageResult<SyntaxTree> result = TINY.parse("a + b");
        if (result.hasErrors()) {
            result.printDiagnostics();
        }
        final SyntaxTree tree = result.valueOrThrow();
        return SyntaxDump.indented(tree.root());
        // @end
        // @formatter:on
    }

    /**
     * Performs the same tree parse by composing the lower-level building blocks directly.
     *
     * @return a deterministic indented syntax dump
     */
    @NotNull
    public static String handComposedParse() {
        // @formatter:off
        // @start region="handComposedParse"
        final SourceMap sources = SourceMap.create();
        final SourceUnit unit = sources.addRoot(SourceText.of("<input>", "a + b"));
        final Diagnostics diagnostics = Diagnostics.create();
        final TokenBuffer tokens = Tokenizer.tokenize(unit, KINDS.vocabulary(), LEXER);
        final ParseResult<Void> parsed = Parsing.parseTree(
                tokens, kind(TinyKind.ROOT), ParseOptions.tree(), diagnostics,
                TinyGrammar::new, TinyGrammar::file);
        final SyntaxTree tree = parsed.replay(GreenTreeSink.builder(tokens).build());
        diagnostics.finish();
        return SyntaxDump.indented(tree.root());
        // @end
        // @formatter:on
    }

    /**
     * Parses into a caller-created syntax sink through the language facade.
     *
     * @return the number of syntax nodes replayed
     */
    @NotNull
    public static Integer languageSink() {
        final SourceUnit unit = SourceUnit.standalone(SourceText.of("<input>", "a + b"));
        // @formatter:off
        // @start region="languageSink"
        final Diagnostics diagnostics = TINY.newDiagnostics();
        final Integer count = TINY.parse(
                unit, diagnostics, Cancellation.NONE, tokens -> new NodeCounter());
        return count;
        // @end
        // @formatter:on
    }

    /**
     * Evaluates one expression through a call-specific value grammar.
     *
     * @return the evaluated sum
     */
    public static long valueLanguage() {
        // @formatter:off
        // @start region="valueLanguage"
        final LanguageResult<Long> result = VALUES.parseValue(
                "1 + 2", ValueGrammar::new, ValueGrammar::expression);
        return result.valueOrThrow();
        // @end
        // @formatter:on
    }

    /**
     * Renders one malformed source through the result convenience method.
     *
     * @return the deterministic ASCII diagnostic rendering
     */
    @NotNull
    public static String renderedDiagnostics() {
        // @formatter:off
        // @start region="renderedDiagnostics"
        final LanguageResult<SyntaxTree> result = TINY.parse("?");
        return result.render();
        // @end
        // @formatter:on
    }

    /**
     * Resolves one enum declaration to its registered kind.
     *
     * @param declaration the declaration to resolve
     * @return the interned syntax kind
     */
    @NotNull
    private static SyntaxKind kind(@NotNull final TinyKind declaration) {
        return KINDS.kind(declaration);
    }

    /**
     * Declares the complete snippet language vocabulary.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @SuppressWarnings("ImmutableEnumChecker")
    private enum TinyKind implements KindDeclaration {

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
         * Whitespace trivia.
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
         * Document root node.
         */
        ROOT(KindSpec.node()),

        /**
         * Required parser fallback node.
         */
        ERROR(KindSpec.errorNode());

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
     * Counts structural node callbacks while ignoring tokens.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class NodeCounter implements SyntaxSink<Integer> {

        /**
         * Number of started syntax nodes.
         */
        private int nodes;

        /**
         * Creates an empty node counter.
         */
        private NodeCounter() {
        }

        /**
         * Counts one structural node start.
         *
         * @param kind the started node kind
         */
        @Override
        public void startNode(@NotNull final SyntaxKind kind) {
            this.nodes++;
        }

        /**
         * Accepts one token callback without counting it.
         *
         * @param kind the token kind
         * @param firstIndex the first represented raw-token index
         * @param count the represented raw-token count
         */
        @Override
        public void token(@NotNull final SyntaxKind kind, final int firstIndex, final int count) {
        }

        /**
         * Accepts one structural node finish.
         */
        @Override
        public void finishNode() {
        }

        /**
         * Returns the observed node count.
         *
         * @return the number of node starts
         */
        @NotNull
        @Override
        public Integer finish() {
            return this.nodes;
        }
    }

    /**
     * Consumes complete source contents for the driver-owned root.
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
         * Consumes every significant token.
         */
        private void file() {
            while (!this.parser.atEof()) {
                this.parser.bump();
            }
        }
    }

    /**
     * Evaluates a decimal addition expression without recording syntax events.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class ValueGrammar {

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
        private ValueGrammar(@NotNull final Parser parser) {
            this.parser = parser;
        }

        /**
         * Parses and evaluates one addition expression.
         *
         * @return the value, or {@code null} after a syntax diagnostic
         */
        @Nullable
        private Long expression() {
            final Long left = this.number();
            if (left == null) {
                return null;
            }
            long value = left;
            while (this.parser.eat(kind(TinyKind.PLUS))) {
                final Long right = this.number();
                if (right == null) {
                    return null;
                }
                value += right;
            }
            return value;
        }

        /**
         * Parses one decimal number token.
         *
         * @return the value, or {@code null} after a syntax diagnostic
         */
        @Nullable
        private Long number() {
            if (!this.parser.at(kind(TinyKind.NUMBER))) {
                this.parser.errorExpected();
                return null;
            }
            final long value = Long.parseLong(this.parser.currentText());
            this.parser.bump();
            return value;
        }
    }
}
