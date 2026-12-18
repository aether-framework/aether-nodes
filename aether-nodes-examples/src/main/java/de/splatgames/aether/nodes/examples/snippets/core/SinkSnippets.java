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
import de.splatgames.aether.nodes.lex.TokenBuffer;
import de.splatgames.aether.nodes.lex.Tokenizer;
import de.splatgames.aether.nodes.parse.Marker;
import de.splatgames.aether.nodes.parse.ParseEvents;
import de.splatgames.aether.nodes.parse.ParseOptions;
import de.splatgames.aether.nodes.parse.Parser;
import de.splatgames.aether.nodes.source.SourceUnit;
import de.splatgames.aether.nodes.source.text.SourceText;
import de.splatgames.aether.nodes.syntax.SyntaxDump;
import de.splatgames.aether.nodes.syntax.SyntaxProblem;
import de.splatgames.aether.nodes.syntax.SyntaxTree;
import de.splatgames.aether.nodes.syntax.SyntaxTrivia;
import de.splatgames.aether.nodes.syntax.SyntaxVerifier;
import de.splatgames.aether.nodes.syntax.TriviaPolicy;
import de.splatgames.aether.nodes.syntax.green.GreenTreeSink;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Unmodifiable;

import java.util.List;

/**
 * Supplies parser-to-tree sink and lossless-verifier examples included from public API JavaDoc.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class SinkSnippets {

    /**
     * Enum mapping and complete tiny-language vocabulary shared by every snippet.
     */
    @NotNull
    private static final EnumKinds<TinyKind> KINDS = EnumKinds.of(TinyKind.class);

    /**
     * Stateless scanner preserving ordinary and documentation-comment trivia.
     */
    @NotNull
    private static final Lexer LEXER = cx -> {
        if (cx.eat("///")) {
            while (cx.peek() != -1 && cx.peek() != '\n' && cx.peek() != '\r') {
                cx.advanceCodePoint();
            }
            return kind(TinyKind.DOC);
        }
        if (cx.eatIf(CharClass.ASCII_IDENT_START)) {
            cx.eatWhile(CharClass.ASCII_IDENT_PART);
            return kind(TinyKind.IDENT);
        }
        if (cx.eatIf(CharClass.HORIZONTAL_SPACE)) {
            cx.eatWhile(CharClass.HORIZONTAL_SPACE);
            return kind(TinyKind.WHITESPACE);
        }
        if (cx.eat('\r')) {
            cx.eat('\n');
            return kind(TinyKind.NEWLINE);
        }
        if (cx.eat('\n')) {
            return kind(TinyKind.NEWLINE);
        }
        if (cx.eat('+')) {
            return kind(TinyKind.PLUS);
        }
        cx.advanceCodePoint();
        return kind(TinyKind.ERROR_TOKEN);
    };

    /**
     * Prevents construction of the snippet container.
     */
    private SinkSnippets() {
    }

    /**
     * Replays parser events into the lossless green-tree sink.
     *
     * @return the literal indented tree dump
     */
    @NotNull
    public static String buildLosslessTree() {
        // @formatter:off
        // @start region="buildLosslessTree"
        final TokenBuffer tokens = tokens("a + b");
        final ParseEvents events = events(tokens);
        final GreenTreeSink sink = GreenTreeSink.builder(tokens).build();
        final SyntaxTree tree = events.replay(sink);
        return SyntaxDump.indented(tree.root());
        // @end
        // @formatter:on
    }

    /**
     * Keeps documentation comments in the leading trivia of the following token.
     *
     * @return exact leading trivia texts on the second token
     */
    @NotNull
    public static @Unmodifiable List<String> customTriviaPolicy() {
        // @formatter:off
        // @start region="customTriviaPolicy"
        final TriviaPolicy policy = run -> {
            int offset = 0;
            for (int piece = 0; piece < run.pieceCount(); piece++) {
                if (run.kind(piece).equals(kind(TinyKind.DOC))) {
                    return offset;
                }
                offset += run.text(piece).length();
            }
            return run.length();
        };
        final SyntaxTree tree = parse("a /// docs\nb", policy);
        return tree.root().tokens().get(1).leadingTrivia().stream().map(SyntaxTrivia::text).toList();
        // @end
        // @formatter:on
    }

    /**
     * Checks a sink-built tree against its original raw-token buffer.
     *
     * @return zero when every lossless invariant passes
     */
    public static int verifyLossless() {
        // @formatter:off
        // @start region="verifyLossless"
        final TokenBuffer tokens = tokens("a + b");
        final SyntaxTree tree = events(tokens).replay(GreenTreeSink.builder(tokens).build());
        final List<SyntaxProblem> problems = SyntaxVerifier.verify(tree, tokens);
        return problems.size();
        // @end
        // @formatter:on
    }

    /**
     * Tokenizes one complete tiny-language input.
     *
     * @param text the complete source contents
     * @return a lossless token buffer
     */
    @NotNull
    private static TokenBuffer tokens(@NotNull final String text) {
        final SourceUnit unit = SourceUnit.standalone(SourceText.of("sink.example", text));
        return Tokenizer.tokenize(unit, KINDS.vocabulary(), LEXER);
    }

    /**
     * Records one flat root over every significant token.
     *
     * @param tokens the complete token buffer
     * @return finalized parser events
     */
    @NotNull
    private static ParseEvents events(@NotNull final TokenBuffer tokens) {
        final Parser parser = Parser.create(tokens, ParseOptions.tree(), Diagnostics.create());
        final Marker root = parser.open();
        while (!parser.atEof()) {
            parser.bump();
        }
        root.complete(kind(TinyKind.ROOT));
        return parser.finish();
    }

    /**
     * Parses one tiny-language input through an explicit trivia policy.
     *
     * @param text the complete source contents
     * @param policy the trivia-splitting policy
     * @return the lossless syntax tree
     */
    @NotNull
    private static SyntaxTree parse(@NotNull final String text, @NotNull final TriviaPolicy policy) {
        final TokenBuffer tokens = tokens(text);
        return events(tokens).replay(GreenTreeSink.builder(tokens).triviaPolicy(policy).build());
    }

    /**
     * Resolves one tiny declaration to its interned kind.
     *
     * @param declaration the declaration
     * @return the registered syntax kind
     */
    @NotNull
    private static SyntaxKind kind(@NotNull final TinyKind declaration) {
        return KINDS.kind(declaration);
    }

    /**
     * Declares the complete tiny-language kind vocabulary.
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
         * Plus punctuation.
         */
        PLUS(KindSpec.fixed("+")),

        /**
         * Horizontal-space trivia.
         */
        WHITESPACE(KindSpec.trivia()),

        /**
         * Line-ending trivia.
         */
        NEWLINE(KindSpec.trivia()),

        /**
         * Documentation-comment trivia.
         */
        DOC(KindSpec.docComment()),

        /**
         * Required error token.
         */
        ERROR_TOKEN(KindSpec.errorToken()),

        /**
         * Required EOF token.
         */
        EOF(KindSpec.eof()),

        /**
         * Complete parse root.
         */
        ROOT(KindSpec.node()),

        /**
         * Required error node.
         */
        ERROR_NODE(KindSpec.errorNode());

        /**
         * Immutable kind properties copied during registration.
         */
        @NotNull
        private final KindSpec spec;

        /**
         * Creates one declaration.
         *
         * @param spec the immutable kind properties
         */
        TinyKind(@NotNull final KindSpec spec) {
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
