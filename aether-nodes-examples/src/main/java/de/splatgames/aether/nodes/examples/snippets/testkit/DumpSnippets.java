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

package de.splatgames.aether.nodes.examples.snippets.testkit;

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
import de.splatgames.aether.nodes.parse.Parser;
import de.splatgames.aether.nodes.syntax.SyntaxTree;
import de.splatgames.aether.nodes.testkit.dump.DumpText;
import de.splatgames.aether.nodes.testkit.dump.Dumps;
import de.splatgames.aether.nodes.testkit.dump.TraceDump;
import de.splatgames.aether.nodes.testkit.dump.TreeDumpOptions;
import org.jetbrains.annotations.NotNull;

import java.util.Objects;

import static de.splatgames.aether.nodes.testkit.Expect.expect;

/**
 * Supplies compiled stable-dump examples included from public API JavaDoc.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class DumpSnippets {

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
     * Reusable tree language used by every dump example.
     */
    @NotNull
    private static final Language TINY = Language.builder("tiny", KINDS, LEXER)
            .tree(kind(TinyKind.ROOT), TinyGrammar::new, TinyGrammar::file)
            .build();

    /**
     * Prevents example-container instantiation.
     */
    private DumpSnippets() {
    }

    /**
     * Parses text through the shared tiny language used by testkit snippets.
     *
     * @param text complete source text
     * @return the finished syntax-tree result
     * @throws NullPointerException if {@code text} is {@code null}
     */
    @NotNull
    static LanguageResult<SyntaxTree> parseTiny(@NotNull final String text) {
        return TINY.parse("snippet.tiny", Objects.requireNonNull(text, "text"));
    }

    /**
     * Asserts a complete parse dump beside the language test that produced it.
     */
    public static void parseSnapshot() {
        // @formatter:off
        // @start region="parseSnapshot"
        final LanguageResult<SyntaxTree> result = TINY.parse("a + ?");
        expect("""
                ROOT@0..5
                  IDENT@0..1 "a"
                  WHITESPACE@1..2 " "
                  PLUS@2..3 "+"
                  WHITESPACE@3..4 " "
                  ERROR@4..5
                    UNKNOWN@4..5 "?"
                  EOF@5..5 ""
                error[AN0100]@4..5: unexpected character `?`
                error[AN0201]@4..5: stray token
                """).assertMatches(Dumps.parse(result));
        // @end region="parseSnapshot"
        // @formatter:on
    }

    /**
     * Renders one tree without ranges or trivia lines.
     *
     * @param tree the tree supplied by the caller
     * @return the range-free dump
     * @throws NullPointerException if {@code tree} is {@code null}
     */
    @NotNull
    public static String treeWithoutRanges(@NotNull final SyntaxTree tree) {
        Objects.requireNonNull(tree, "tree");
        // @formatter:off
        // @start region="treeWithoutRanges"
        final TreeDumpOptions options = TreeDumpOptions.defaults()
                .withRanges(false)
                .withTrivia(false);
        return Dumps.tree(tree, options);
        // @end region="treeWithoutRanges"
        // @formatter:on
    }

    /**
     * Escapes an invisible formatting character for a stable one-line dump.
     *
     * @return the escaped text
     */
    @NotNull
    public static String escapeInvisible() {
        // @formatter:off
        // @start region="escapeInvisible"
        final String escaped = DumpText.escape("a​b");
        return escaped;
        // @end region="escapeInvisible"
        // @formatter:on
    }

    /**
     * Records one recovery parse with stable marker and bump lines.
     *
     * @return the complete trace
     */
    @NotNull
    public static String traceRecovery() {
        final TokenBuffer tokens = Objects.requireNonNull(TINY.parse("a + ?").tokens(), "tokens");
        // @formatter:off
        // @start region="traceRecovery"
        final StringBuilder trace = new StringBuilder();
        final ParseOptions options = ParseOptions.tree()
                .withTracer(TraceDump.recorder(trace, tokens));
        final Language traced = TINY.toBuilder().parseOptions(options).build();
        Objects.requireNonNull(traced.parse("a + ?").value(), "tree");
        final String snapshot = trace.toString();
        expect("""
                open
                  bump IDENT "a"
                  bump PLUS "+"
                  open
                    error[AN0201]: stray token
                    bump UNKNOWN "?"
                  complete ERROR
                complete ROOT
                """).assertMatches(snapshot);
        return snapshot;
        // @end region="traceRecovery"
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
     * Declares the complete snippet-language vocabulary.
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
         * Required parser recovery node.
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
     * Consumes complete source contents and wraps malformed tokens in recovery nodes.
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
         * Consumes every significant token with deterministic malformed-token recovery.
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
