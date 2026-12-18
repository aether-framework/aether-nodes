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

import de.splatgames.aether.nodes.diagnostic.report.Diagnostics;
import de.splatgames.aether.nodes.kind.EnumKinds;
import de.splatgames.aether.nodes.kind.KindDeclaration;
import de.splatgames.aether.nodes.kind.KindSpec;
import de.splatgames.aether.nodes.kind.SyntaxKind;
import de.splatgames.aether.nodes.lex.TokenBuffer;
import de.splatgames.aether.nodes.parse.CompletedMarker;
import de.splatgames.aether.nodes.parse.Marker;
import de.splatgames.aether.nodes.parse.ParseOptions;
import de.splatgames.aether.nodes.parse.ParseResult;
import de.splatgames.aether.nodes.parse.Parser;
import de.splatgames.aether.nodes.parse.Parsing;
import de.splatgames.aether.nodes.parse.TreeMode;
import de.splatgames.aether.nodes.parse.grammar.OperatorTable;
import de.splatgames.aether.nodes.parse.grammar.Pratt;
import de.splatgames.aether.nodes.source.SourceUnit;
import de.splatgames.aether.nodes.source.text.SourceText;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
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

import java.util.ArrayList;
import java.util.List;

/**
 * Measures iterative Pratt parsing for long left, right, prefix and mixed glued-operator inputs.
 *
 * <p>Every trial builds immutable fixtures at a 10,000-element scale once. Event and no-event variants traverse
 * identical token buffers and use the same table and atom, isolating event construction from operator classification
 * and reduction.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@State(Scope.Benchmark)
@BenchmarkMode(Mode.Throughput)
@Fork(2)
@Warmup(iterations = 5, time = 1)
@Measurement(iterations = 5, time = 1)
public class PrattBenchmark {

    /**
     * Terms in each infix chain and operators in the prefix and mixed chains.
     */
    static final int CHAIN_SIZE = 10_000;

    /**
     * Left-associative addition table.
     */
    @NotNull
    private static final OperatorTable LEFT_TABLE = OperatorTable.builder(BenchmarkKind.KINDS)
            .infixLeft(1, BenchmarkKind.BINARY, BenchmarkKind.PLUS)
            .build();

    /**
     * Right-associative assignment table.
     */
    @NotNull
    private static final OperatorTable RIGHT_TABLE = OperatorTable.builder(BenchmarkKind.KINDS)
            .infixRight(1, BenchmarkKind.BINARY, BenchmarkKind.EQ)
            .build();

    /**
     * Prefix-negation table.
     */
    @NotNull
    private static final OperatorTable PREFIX_TABLE = OperatorTable.builder(BenchmarkKind.KINDS)
            .prefix(1, BenchmarkKind.PREFIX, BenchmarkKind.MINUS)
            .build();

    /**
     * Mixed plain and two-token glued infix table.
     */
    @NotNull
    private static final OperatorTable MIXED_TABLE = OperatorTable.builder(BenchmarkKind.KINDS)
            .infixLeft(1, BenchmarkKind.BINARY, BenchmarkKind.PLUS)
            .infixGlued(2, OperatorTable.Associativity.LEFT, BenchmarkKind.BINARY,
                    BenchmarkKind.SHR, BenchmarkKind.GT, BenchmarkKind.GT)
            .build();

    /**
     * Prepared left-associative token input.
     */
    @NotNull
    private TokenBuffer leftTokens = numberOnly();

    /**
     * Prepared right-associative token input.
     */
    @NotNull
    private TokenBuffer rightTokens = numberOnly();

    /**
     * Prepared prefix-chain token input.
     */
    @NotNull
    private TokenBuffer prefixTokens = numberOnly();

    /**
     * Prepared mixed plain/glued token input.
     */
    @NotNull
    private TokenBuffer mixedTokens = numberOnly();

    /**
     * Creates state for the JMH harness.
     */
    public PrattBenchmark() {
        // JMH creates benchmark state through the public no-argument constructor.
    }

    /**
     * Builds all immutable token fixtures once per trial.
     */
    @Setup(Level.Trial)
    public void setUp() {
        this.leftTokens = infixFixture(BenchmarkKind.PLUS, CHAIN_SIZE - 1);
        this.rightTokens = infixFixture(BenchmarkKind.EQ, CHAIN_SIZE - 1);
        this.prefixTokens = prefixFixture(CHAIN_SIZE);
        this.mixedTokens = mixedFixture(CHAIN_SIZE);
    }

    /**
     * Parses a long left-associative chain into events.
     *
     * @return the completed parse result
     */
    @NotNull
    @Benchmark
    @OperationsPerInvocation(CHAIN_SIZE)
    public ParseResult<Void> leftEvents() {
        return parseEvents(this.leftTokens, LEFT_TABLE);
    }

    /**
     * Parses a long left-associative chain without events.
     *
     * @return the completed parse result
     */
    @NotNull
    @Benchmark
    @OperationsPerInvocation(CHAIN_SIZE)
    public ParseResult<CompletedMarker> leftNone() {
        return parseNone(this.leftTokens, LEFT_TABLE);
    }

    /**
     * Parses a long right-associative chain into events.
     *
     * @return the completed parse result
     */
    @NotNull
    @Benchmark
    @OperationsPerInvocation(CHAIN_SIZE)
    public ParseResult<Void> rightEvents() {
        return parseEvents(this.rightTokens, RIGHT_TABLE);
    }

    /**
     * Parses a long right-associative chain without events.
     *
     * @return the completed parse result
     */
    @NotNull
    @Benchmark
    @OperationsPerInvocation(CHAIN_SIZE)
    public ParseResult<CompletedMarker> rightNone() {
        return parseNone(this.rightTokens, RIGHT_TABLE);
    }

    /**
     * Parses a long prefix chain into events.
     *
     * @return the completed parse result
     */
    @NotNull
    @Benchmark
    @OperationsPerInvocation(CHAIN_SIZE)
    public ParseResult<Void> prefixEvents() {
        return parseEvents(this.prefixTokens, PREFIX_TABLE);
    }

    /**
     * Parses a long prefix chain without events.
     *
     * @return the completed parse result
     */
    @NotNull
    @Benchmark
    @OperationsPerInvocation(CHAIN_SIZE)
    public ParseResult<CompletedMarker> prefixNone() {
        return parseNone(this.prefixTokens, PREFIX_TABLE);
    }

    /**
     * Parses alternating plain and glued operators into events.
     *
     * @return the completed parse result
     */
    @NotNull
    @Benchmark
    @OperationsPerInvocation(CHAIN_SIZE)
    public ParseResult<Void> mixedGluedEvents() {
        return parseEvents(this.mixedTokens, MIXED_TABLE);
    }

    /**
     * Parses alternating plain and glued operators without events.
     *
     * @return the completed parse result
     */
    @NotNull
    @Benchmark
    @OperationsPerInvocation(CHAIN_SIZE)
    public ParseResult<CompletedMarker> mixedGluedNone() {
        return parseNone(this.mixedTokens, MIXED_TABLE);
    }

    /**
     * Runs one event-producing Pratt parse under a driver-owned root.
     *
     * @param tokens the prepared immutable input
     * @param table the matching immutable operator table
     * @return the completed event parse result
     */
    @NotNull
    private static ParseResult<Void> parseEvents(@NotNull final TokenBuffer tokens,
                                                 @NotNull final OperatorTable table) {
        return Parsing.parseTree(tokens, kind(BenchmarkKind.ROOT), ParseOptions.tree(), Diagnostics.create(),
                parser -> parser, parser -> Pratt.expression(parser, table, PrattBenchmark::atom));
    }

    /**
     * Runs one no-event Pratt parse.
     *
     * @param tokens the prepared immutable input
     * @param table the matching immutable operator table
     * @return the completed no-event parse result
     */
    @NotNull
    private static ParseResult<CompletedMarker> parseNone(@NotNull final TokenBuffer tokens,
                                                           @NotNull final OperatorTable table) {
        final ParseOptions options = ParseOptions.defaults().withTreeMode(TreeMode.NONE);
        return Parsing.parse(tokens, options, Diagnostics.create(), parser -> parser,
                parser -> Pratt.expression(parser, table, PrattBenchmark::atom));
    }

    /**
     * Parses one number atom into a literal marker.
     *
     * @param parser the active parser
     * @return the completed literal marker, or {@code null} when absent
     */
    @Nullable
    private static CompletedMarker atom(@NotNull final Parser parser) {
        if (!parser.at(kind(BenchmarkKind.NUMBER))) {
            return null;
        }
        final Marker marker = parser.open();
        parser.bump();
        return marker.complete(kind(BenchmarkKind.LITERAL));
    }

    /**
     * Builds an ordinary infix chain with the requested number of operators.
     *
     * @param operator the one-token infix declaration
     * @param count the exact operator count
     * @return the immutable token fixture
     */
    @NotNull
    private static TokenBuffer infixFixture(@NotNull final BenchmarkKind operator, final int count) {
        final List<Piece> pieces = new ArrayList<>(2 * count + 1);
        pieces.add(new Piece(BenchmarkKind.NUMBER, "1", 0));
        for (int index = 0; index < count; index++) {
            pieces.add(new Piece(operator, operator == BenchmarkKind.PLUS ? "+" : "=", 0));
            pieces.add(new Piece(BenchmarkKind.NUMBER, "1", 0));
        }
        return buffer(pieces);
    }

    /**
     * Builds a prefix chain followed by one numeric atom.
     *
     * @param count the exact prefix count
     * @return the immutable token fixture
     */
    @NotNull
    private static TokenBuffer prefixFixture(final int count) {
        final List<Piece> pieces = new ArrayList<>(count + 1);
        for (int index = 0; index < count; index++) {
            pieces.add(new Piece(BenchmarkKind.MINUS, "-", 0));
        }
        pieces.add(new Piece(BenchmarkKind.NUMBER, "1", 0));
        return buffer(pieces);
    }

    /**
     * Builds an infix chain alternating plus with a source-joint two-token shift.
     *
     * @param count the exact operator count
     * @return the immutable token fixture
     */
    @NotNull
    private static TokenBuffer mixedFixture(final int count) {
        final List<Piece> pieces = new ArrayList<>(2 * count + count / 2 + 1);
        pieces.add(new Piece(BenchmarkKind.NUMBER, "1", 0));
        for (int index = 0; index < count; index++) {
            if ((index & 1) == 0) {
                pieces.add(new Piece(BenchmarkKind.PLUS, "+", 0));
            } else {
                pieces.add(new Piece(BenchmarkKind.GT, ">", 0));
                pieces.add(new Piece(BenchmarkKind.GT, ">", 0));
            }
            pieces.add(new Piece(BenchmarkKind.NUMBER, "1", 0));
        }
        return buffer(pieces);
    }

    /**
     * Creates the initial one-number fixture used before trial setup.
     *
     * @return an immutable one-number input
     */
    @NotNull
    private static TokenBuffer numberOnly() {
        return buffer(List.of(new Piece(BenchmarkKind.NUMBER, "1", 0)));
    }

    /**
     * Builds a contiguous token buffer from literal pieces.
     *
     * @param pieces source-order token pieces excluding EOF
     * @return a new immutable token buffer
     */
    @NotNull
    private static TokenBuffer buffer(@NotNull final List<Piece> pieces) {
        final StringBuilder text = new StringBuilder(pieces.size());
        for (final Piece piece : pieces) {
            text.append(piece.text());
        }
        final SourceUnit unit = SourceUnit.standalone(SourceText.of("pratt-benchmark.expr", text.toString()));
        final TokenBuffer.Builder builder = TokenBuffer.builder(unit, BenchmarkKind.KINDS.vocabulary());
        int offset = 0;
        for (final Piece piece : pieces) {
            builder.add(kind(piece.kind()), offset, piece.flags());
            offset += piece.text().length();
        }
        return builder.build(offset);
    }

    /**
     * Resolves one benchmark declaration through the shared enum mapping.
     *
     * @param declaration the declaration constant
     * @return the interned syntax kind
     */
    @NotNull
    private static SyntaxKind kind(@NotNull final BenchmarkKind declaration) {
        return BenchmarkKind.KINDS.kind(declaration);
    }

    /**
     * Describes one literal benchmark token.
     *
     * @param kind the token declaration
     * @param text the exact source spelling
     * @param flags lexer-settable flags
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record Piece(@NotNull BenchmarkKind kind, @NotNull String text, int flags) {
    }

    /**
     * Declares the complete vocabulary needed by all Pratt benchmark fixtures.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @SuppressWarnings("ImmutableEnumChecker")
    private enum BenchmarkKind implements KindDeclaration {

        /**
         * Number atom token.
         */
        NUMBER(KindSpec.token()),

        /**
         * Left-associative addition token.
         */
        PLUS(KindSpec.fixed("+")),

        /**
         * Right-associative assignment token.
         */
        EQ(KindSpec.fixed("=")),

        /**
         * Prefix negation token.
         */
        MINUS(KindSpec.fixed("-")),

        /**
         * Raw greater-than component token.
         */
        GT(KindSpec.fixed(">")),

        /**
         * Synthetic glued shift token.
         */
        SHR(KindSpec.fixed(">>")),

        /**
         * Required error token.
         */
        ERROR_TOKEN(KindSpec.errorToken()),

        /**
         * Required end-of-input token.
         */
        EOF(KindSpec.eof()),

        /**
         * Driver-owned root node.
         */
        ROOT(KindSpec.node()),

        /**
         * Numeric literal node.
         */
        LITERAL(KindSpec.node()),

        /**
         * Infix reduction node.
         */
        BINARY(KindSpec.node()),

        /**
         * Prefix reduction node.
         */
        PREFIX(KindSpec.node()),

        /**
         * Required error node.
         */
        ERROR_NODE(KindSpec.errorNode());

        /**
         * Enum mapping and complete benchmark vocabulary.
         */
        @NotNull
        private static final EnumKinds<BenchmarkKind> KINDS = EnumKinds.of(BenchmarkKind.class);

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
        BenchmarkKind(@NotNull final KindSpec spec) {
            this.spec = spec;
        }

        /**
         * Returns properties copied into the shared registry.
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
