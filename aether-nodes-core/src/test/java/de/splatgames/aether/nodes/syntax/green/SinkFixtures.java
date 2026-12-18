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

package de.splatgames.aether.nodes.syntax.green;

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
import de.splatgames.aether.nodes.syntax.SyntaxTree;
import de.splatgames.aether.nodes.syntax.TriviaPolicy;
import org.jetbrains.annotations.NotNull;

import java.util.List;

/**
 * Supplies one tiny lossless language and event helpers for green-tree sink tests.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class SinkFixtures {

    /**
     * Enum mapping and vocabulary shared by every fixture.
     */
    @NotNull
    private static final EnumKinds<TestKind> KINDS = EnumKinds.of(TestKind.class);

    /**
     * Lexer preserving identifiers, integers, punctuation, comments, spaces and line endings.
     */
    @NotNull
    private static final Lexer LEXER = cx -> {
        if (cx.eat("///")) {
            while (cx.peek() != -1 && cx.peek() != '\n' && cx.peek() != '\r') {
                cx.advanceCodePoint();
            }
            return kind(TestKind.DOC);
        }
        if (cx.eat('#')) {
            while (cx.peek() != -1 && cx.peek() != '\n' && cx.peek() != '\r') {
                cx.advanceCodePoint();
            }
            return kind(TestKind.COMMENT);
        }
        if (cx.eatIf(CharClass.ASCII_IDENT_START)) {
            cx.eatWhile(CharClass.ASCII_IDENT_PART);
            return kind(TestKind.IDENT);
        }
        if (cx.eatIf(CharClass.ASCII_DIGIT)) {
            cx.eatWhile(CharClass.ASCII_DIGIT);
            return kind(TestKind.INT);
        }
        if (cx.eatIf(CharClass.HORIZONTAL_SPACE)) {
            cx.eatWhile(CharClass.HORIZONTAL_SPACE);
            return kind(TestKind.WHITESPACE);
        }
        if (cx.eat('\r')) {
            cx.eat('\n');
            return kind(TestKind.NEWLINE);
        }
        if (cx.eat('\n')) {
            return kind(TestKind.NEWLINE);
        }
        if (cx.eat('=')) {
            return kind(TestKind.EQ);
        }
        if (cx.eat('+')) {
            return kind(TestKind.PLUS);
        }
        if (cx.eat('>')) {
            return kind(TestKind.GT);
        }
        cx.advanceCodePoint();
        return kind(TestKind.BAD);
    };

    /**
     * Prevents construction of the fixture container.
     */
    private SinkFixtures() {
    }

    /**
     * Resolves one fixture declaration to its interned kind.
     *
     * @param declaration the declaration
     * @return the registered kind
     */
    @NotNull
    static SyntaxKind kind(@NotNull final TestKind declaration) {
        return KINDS.kind(declaration);
    }

    /**
     * Tokenizes one complete fixture source.
     *
     * @param text the exact source text
     * @return a contiguous token buffer including EOF
     */
    @NotNull
    static TokenBuffer tokens(@NotNull final String text) {
        final SourceUnit unit = SourceUnit.standalone(SourceText.of("sink.test", text));
        return Tokenizer.tokenize(unit, KINDS.vocabulary(), LEXER);
    }

    /**
     * Builds a raw buffer from explicit non-EOF kinds and starts.
     *
     * @param text the exact source text
     * @param kinds non-EOF kinds in raw order
     * @param starts starts parallel to {@code kinds}
     * @return a validated token buffer with fixture EOF appended
     */
    @NotNull
    static TokenBuffer buffer(@NotNull final String text, @NotNull final List<SyntaxKind> kinds,
                              @NotNull final int... starts) {
        if (kinds.size() != starts.length) {
            throw new IllegalArgumentException("kinds and starts must have equal lengths");
        }
        final SourceUnit unit = SourceUnit.standalone(SourceText.of("sink.manual", text));
        final TokenBuffer.Builder builder = TokenBuffer.builder(unit, KINDS.vocabulary());
        for (int index = 0; index < starts.length; index++) {
            builder.add(kinds.get(index), starts[index], 0);
        }
        return builder.build(text.length());
    }

    /**
     * Records one root containing every significant token.
     *
     * @param tokens the token buffer
     * @return immutable flat parser events
     */
    @NotNull
    static ParseEvents events(@NotNull final TokenBuffer tokens) {
        final Parser parser = Parser.create(tokens, ParseOptions.tree(), Diagnostics.create());
        final Marker root = parser.open();
        while (!parser.atEof()) {
            parser.bump();
        }
        root.complete(kind(TestKind.ROOT));
        return parser.finish();
    }

    /**
     * Parses and replays one flat fixture source with the default trivia policy.
     *
     * @param text the exact source text
     * @return the attached lossless tree
     */
    @NotNull
    static SyntaxTree parse(@NotNull final String text) {
        return parse(text, TriviaPolicy.sameLine());
    }

    /**
     * Parses and replays one flat fixture source with an explicit trivia policy.
     *
     * @param text the exact source text
     * @param policy the trivia policy
     * @return the attached lossless tree
     */
    @NotNull
    static SyntaxTree parse(@NotNull final String text, @NotNull final TriviaPolicy policy) {
        final TokenBuffer tokens = tokens(text);
        return events(tokens).replay(GreenTreeSink.builder(tokens).triviaPolicy(policy).build());
    }

    /**
     * Drives every significant raw token directly through a flat root.
     *
     * @param tokens the raw token buffer
     * @param policy the trivia policy
     * @return the attached lossless tree
     */
    @NotNull
    static SyntaxTree direct(@NotNull final TokenBuffer tokens, @NotNull final TriviaPolicy policy) {
        final GreenTreeSink sink = GreenTreeSink.builder(tokens).triviaPolicy(policy).build();
        sink.startNode(kind(TestKind.ROOT));
        for (int index = 0; index < tokens.size(); index++) {
            if (!tokens.isTrivia(index)) {
                sink.token(tokens.kind(index), index, 1);
            }
        }
        sink.finishNode();
        return sink.finish();
    }

    /**
     * Declares every token and node category needed by sink tests.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @SuppressWarnings("ImmutableEnumChecker")
    enum TestKind implements KindDeclaration {

        /**
         * Identifier token.
         */
        IDENT(KindSpec.token()),

        /**
         * Integer token.
         */
        INT(KindSpec.token()),

        /**
         * Equals punctuation.
         */
        EQ(KindSpec.fixed("=")),

        /**
         * Plus punctuation.
         */
        PLUS(KindSpec.fixed("+")),

        /**
         * Raw greater-than punctuation.
         */
        GT(KindSpec.fixed(">")),

        /**
         * Parser-recorded glued right-shift token.
         */
        SHR(KindSpec.token()),

        /**
         * Zero-width synthesized token.
         */
        VIRTUAL(KindSpec.virtual()),

        /**
         * Horizontal-space trivia.
         */
        WHITESPACE(KindSpec.trivia()),

        /**
         * Line-ending trivia.
         */
        NEWLINE(KindSpec.trivia()),

        /**
         * Ordinary comment trivia.
         */
        COMMENT(KindSpec.comment()),

        /**
         * Documentation-comment trivia.
         */
        DOC(KindSpec.docComment()),

        /**
         * Required error token.
         */
        BAD(KindSpec.errorToken()),

        /**
         * Required EOF token.
         */
        EOF(KindSpec.eof()),

        /**
         * Complete file root.
         */
        ROOT(KindSpec.node()),

        /**
         * Entry node.
         */
        ENTRY(KindSpec.node()),

        /**
         * Required error node.
         */
        ERROR_NODE(KindSpec.errorNode());

        /**
         * Immutable category properties.
         */
        @NotNull
        private final KindSpec spec;

        /**
         * Creates one kind declaration.
         *
         * @param spec the immutable properties
         */
        TestKind(@NotNull final KindSpec spec) {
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
