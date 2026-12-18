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

package de.splatgames.aether.nodes.benchmarks.parse;

import de.splatgames.aether.nodes.benchmarks.inputs.BenchmarkInputs;
import de.splatgames.aether.nodes.diagnostic.report.Diagnostics;
import de.splatgames.aether.nodes.kind.EnumKinds;
import de.splatgames.aether.nodes.kind.KindDeclaration;
import de.splatgames.aether.nodes.kind.KindSpec;
import de.splatgames.aether.nodes.kind.SyntaxKind;
import de.splatgames.aether.nodes.lex.CharClass;
import de.splatgames.aether.nodes.lex.LexContext;
import de.splatgames.aether.nodes.lex.Lexer;
import de.splatgames.aether.nodes.lex.TokenBuffer;
import de.splatgames.aether.nodes.lex.Tokenizer;
import de.splatgames.aether.nodes.parse.Marker;
import de.splatgames.aether.nodes.parse.ParseEvents;
import de.splatgames.aether.nodes.parse.ParseOptions;
import de.splatgames.aether.nodes.parse.Parser;
import de.splatgames.aether.nodes.parse.TreeMode;
import de.splatgames.aether.nodes.source.SourceUnit;
import de.splatgames.aether.nodes.source.text.SourceText;
import org.jetbrains.annotations.NotNull;
import org.openjdk.jmh.annotations.Benchmark;
import org.openjdk.jmh.annotations.BenchmarkMode;
import org.openjdk.jmh.annotations.Fork;
import org.openjdk.jmh.annotations.Level;
import org.openjdk.jmh.annotations.Measurement;
import org.openjdk.jmh.annotations.Mode;
import org.openjdk.jmh.annotations.OperationsPerInvocation;
import org.openjdk.jmh.annotations.Scope;
import org.openjdk.jmh.annotations.Setup;
import org.openjdk.jmh.annotations.State;
import org.openjdk.jmh.annotations.Warmup;

/**
 * Measures parse-to-events throughput against zero-event value mode over one mebibyte of tokenized configuration text.
 *
 * <p>Both variants traverse the same significant-token sequence and execute the same root marker operations. Their
 * difference therefore includes event-array growth, token event writes and marker allocation while excluding lexing.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@State(Scope.Benchmark)
@BenchmarkMode(Mode.Throughput)
@Fork(2)
@Warmup(iterations = 5, time = 1)
@Measurement(iterations = 5, time = 1)
public class ParserEventsBenchmark {

    /**
     * Number of source characters requested from the deterministic input generator.
     */
    static final int SOURCE_LENGTH = 1 << 20;

    /**
     * Enum mapping and complete benchmark vocabulary.
     */
    @NotNull
    private static final EnumKinds<BenchmarkKind> KINDS = EnumKinds.of(BenchmarkKind.class);

    /**
     * Stateless configuration scanner used only during trial setup.
     */
    @NotNull
    private static final Lexer LEXER = ParserEventsBenchmark::scan;

    /**
     * Prepared immutable token input shared across invocations.
     */
    @NotNull
    private TokenBuffer tokens = tokenize("");

    /**
     * Creates state for the JMH harness.
     */
    public ParserEventsBenchmark() {
        // JMH creates benchmark state through the public no-argument constructor.
    }

    /**
     * Tokenizes deterministic configuration text once per trial.
     */
    @Setup(Level.Trial)
    public void setUp() {
        this.tokens = tokenize(BenchmarkInputs.config(SOURCE_LENGTH));
    }

    /**
     * Traverses all significant tokens while recording a flat root event stream.
     *
     * @return the finalized non-empty event stream
     */
    @NotNull
    @Benchmark
    @OperationsPerInvocation(SOURCE_LENGTH)
    public ParseEvents parseEvents() {
        return parse(this.tokens, TreeMode.EVENTS);
    }

    /**
     * Traverses all significant tokens with event recording disabled.
     *
     * @return a finalized zero-event stream
     */
    @NotNull
    @Benchmark
    @OperationsPerInvocation(SOURCE_LENGTH)
    public ParseEvents parseValues() {
        return parse(this.tokens, TreeMode.NONE);
    }

    /**
     * Returns the prepared input for package-local smoke tests and replay benchmarks.
     *
     * @return the immutable one-mebibyte token buffer
     */
    @NotNull
    TokenBuffer tokens() {
        return this.tokens;
    }

    /**
     * Parses one token input into a flat root under the selected recording mode.
     *
     * @param tokens the immutable token input
     * @param mode whether compact events are recorded
     * @return finalized parser events
     */
    @NotNull
    static ParseEvents parse(@NotNull final TokenBuffer tokens, @NotNull final TreeMode mode) {
        final ParseOptions options = ParseOptions.defaults().withTreeMode(mode);
        final Parser parser = Parser.create(tokens, options, Diagnostics.create());
        final Marker root = parser.open();
        while (!parser.atEof()) {
            parser.bump();
        }
        root.complete(kind(BenchmarkKind.ROOT));
        return parser.finish();
    }

    /**
     * Creates an empty benchmark token input for marker-only measurements.
     *
     * @return an immutable buffer containing only EOF
     */
    @NotNull
    static TokenBuffer emptyTokens() {
        return tokenize("");
    }

    /**
     * Returns the ordinary expression node kind for marker-only measurements.
     *
     * @return the registered expression kind
     */
    @NotNull
    static SyntaxKind expressionKind() {
        return kind(BenchmarkKind.EXPR);
    }

    /**
     * Returns the root node kind for marker-only measurements.
     *
     * @return the registered root kind
     */
    @NotNull
    static SyntaxKind rootKind() {
        return kind(BenchmarkKind.ROOT);
    }

    /**
     * Scans one configuration token.
     *
     * @param cx the active lexer cursor
     * @return the registered token kind
     */
    @NotNull
    private static SyntaxKind scan(@NotNull final LexContext cx) {
        final int current = cx.peekCodePoint();
        if (CharClass.ASCII_IDENT_START.contains(current)) {
            cx.eatWhile(CharClass.ASCII_IDENT_PART);
            return kind(BenchmarkKind.WORD);
        }
        if (CharClass.ASCII_DIGIT.contains(current)) {
            cx.eatWhile(CharClass.ASCII_DIGIT);
            return kind(BenchmarkKind.WORD);
        }
        if (CharClass.HORIZONTAL_SPACE.contains(current)) {
            cx.eatWhile(CharClass.HORIZONTAL_SPACE);
            return kind(BenchmarkKind.WHITESPACE);
        }
        if (current == '#') {
            cx.advance();
            cx.eatUntil('\n');
            return kind(BenchmarkKind.COMMENT);
        }
        if (current == '\n') {
            cx.advance();
            return kind(BenchmarkKind.NEWLINE);
        }
        cx.advanceCodePoint();
        return kind(BenchmarkKind.PUNCTUATION);
    }

    /**
     * Tokenizes one complete benchmark string.
     *
     * @param text the complete source contents
     * @return a lossless immutable token buffer
     */
    @NotNull
    private static TokenBuffer tokenize(@NotNull final String text) {
        final SourceUnit unit = SourceUnit.standalone(SourceText.of("parser-benchmark.cfg", text));
        return Tokenizer.tokenize(unit, KINDS.vocabulary(), LEXER);
    }

    /**
     * Resolves one benchmark declaration to its registered syntax kind.
     *
     * @param declaration the declaration
     * @return the registered syntax kind
     */
    @NotNull
    private static SyntaxKind kind(@NotNull final BenchmarkKind declaration) {
        return KINDS.kind(declaration);
    }

    /**
     * Declares the complete benchmark vocabulary.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @SuppressWarnings("ImmutableEnumChecker")
    private enum BenchmarkKind implements KindDeclaration {

        /**
         * Identifier or number token.
         */
        WORD(KindSpec.token()),

        /**
         * Structural punctuation token.
         */
        PUNCTUATION(KindSpec.token()),

        /**
         * Horizontal-space trivia.
         */
        WHITESPACE(KindSpec.trivia()),

        /**
         * Newline trivia.
         */
        NEWLINE(KindSpec.trivia()),

        /**
         * Comment trivia.
         */
        COMMENT(KindSpec.comment()),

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
         * Ordinary marker benchmark node.
         */
        EXPR(KindSpec.node()),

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
         * @param spec the immutable properties
         */
        BenchmarkKind(@NotNull final KindSpec spec) {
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
