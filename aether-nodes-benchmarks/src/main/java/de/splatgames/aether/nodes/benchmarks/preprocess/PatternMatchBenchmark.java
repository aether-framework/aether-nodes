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

package de.splatgames.aether.nodes.benchmarks.preprocess;

import de.splatgames.aether.nodes.diagnostic.report.Diagnostics;
import de.splatgames.aether.nodes.kind.BracketPair;
import de.splatgames.aether.nodes.kind.EnumKinds;
import de.splatgames.aether.nodes.kind.KindDeclaration;
import de.splatgames.aether.nodes.kind.KindSet;
import de.splatgames.aether.nodes.kind.KindSpec;
import de.splatgames.aether.nodes.kind.Vocabulary;
import de.splatgames.aether.nodes.lex.LexContext;
import de.splatgames.aether.nodes.lex.Lexer;
import de.splatgames.aether.nodes.lex.TokenBuffer;
import de.splatgames.aether.nodes.lex.Tokenizer;
import de.splatgames.aether.nodes.preprocess.PreprocessRequest;
import de.splatgames.aether.nodes.preprocess.pattern.Fragment;
import de.splatgames.aether.nodes.preprocess.pattern.MacroRule;
import de.splatgames.aether.nodes.preprocess.pattern.MatchResult;
import de.splatgames.aether.nodes.preprocess.pattern.MatcherNode;
import de.splatgames.aether.nodes.preprocess.pattern.PatternMacro;
import de.splatgames.aether.nodes.preprocess.pattern.RepeatKind;
import de.splatgames.aether.nodes.preprocess.pattern.TranscriberNode;
import de.splatgames.aether.nodes.preprocess.token.ExpandedTokens;
import de.splatgames.aether.nodes.preprocess.token.InvocationShape;
import de.splatgames.aether.nodes.preprocess.token.MacroTable;
import de.splatgames.aether.nodes.preprocess.token.StringizeRule;
import de.splatgames.aether.nodes.preprocess.token.TokenPreprocessor;
import de.splatgames.aether.nodes.source.SourceMap;
import de.splatgames.aether.nodes.source.SourceUnit;
import de.splatgames.aether.nodes.source.text.SourceText;
import org.jetbrains.annotations.NotNull;
import org.openjdk.jmh.annotations.Benchmark;
import org.openjdk.jmh.annotations.BenchmarkMode;
import org.openjdk.jmh.annotations.Fork;
import org.openjdk.jmh.annotations.Level;
import org.openjdk.jmh.annotations.Measurement;
import org.openjdk.jmh.annotations.Mode;
import org.openjdk.jmh.annotations.OutputTimeUnit;
import org.openjdk.jmh.annotations.Param;
import org.openjdk.jmh.annotations.Scope;
import org.openjdk.jmh.annotations.Setup;
import org.openjdk.jmh.annotations.State;
import org.openjdk.jmh.annotations.Warmup;

import java.util.List;
import java.util.Objects;
import java.util.concurrent.TimeUnit;

/**
 * Measures direct pattern matching and recursive pattern expansion.
 *
 * <p>The direct workload matches a comma-separated {@code tt} repetition over the configured number of elements. The
 * expansion workload runs a two-rule counter over 64 token trees through the complete token-preprocessing engine, so it
 * includes matching, transcription, provenance construction, and rescanning.
 *
 * <h2>Thread safety</h2>
 * JMH publishes state after setup. Measured methods only read immutable fields and allocate each engine run's mutable
 * state locally, so concurrent benchmark threads may share one state instance.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see PatternMacro
 */
@State(Scope.Benchmark)
@BenchmarkMode(Mode.AverageTime)
@OutputTimeUnit(TimeUnit.NANOSECONDS)
@Fork(2)
@Warmup(iterations = 5, time = 1)
@Measurement(iterations = 5, time = 1)
public class PatternMatchBenchmark {

    /**
     * Enum-to-kind binding used by both workloads.
     */
    @NotNull
    private static final EnumKinds<Kind> KINDS = EnumKinds.of(Kind.class);

    /**
     * Vocabulary used by both workloads.
     */
    @NotNull
    private static final Vocabulary VOCABULARY = KINDS.vocabulary();

    /**
     * Stateless benchmark lexer.
     */
    @NotNull
    private static final Lexer LEXER = Lexer.of(KINDS, PatternMatchBenchmark::next);

    /**
     * Parenthesis family used for macro invocation collection.
     */
    @NotNull
    private static final BracketPair PARENTHESES = pair(Kind.L_PAREN, Kind.R_PAREN);

    /**
     * Selects the number of list elements in the direct matching workload.
     */
    @Param({"1024", "65536"})
    public int tokens = 1_024;

    /**
     * Pre-tokenized comma-separated matcher input.
     */
    @NotNull
    private TokenBuffer listInput = tokenize("");

    /**
     * Immutable comma-separated matcher.
     */
    @NotNull
    private PatternMacro listMacro = separatedListMacro();

    /**
     * Immutable recursive counter macro.
     */
    @NotNull
    private PatternMacro counterMacro = counterMacro();

    /**
     * Token engine configured for the recursive workload.
     */
    @NotNull
    private TokenPreprocessor engine = engine();

    /**
     * Fixed-depth recursive invocation text.
     */
    @NotNull
    private String recursiveInput = "count!()";

    /**
     * Creates state for the JMH harness.
     */
    public PatternMatchBenchmark() {
        // JMH creates benchmark state through the public no-argument constructor.
    }

    /**
     * Builds immutable rules and the selected matcher input once per trial.
     *
     * @throws IllegalArgumentException if {@link #tokens} is less than one
     */
    @Setup(Level.Trial)
    public void setUp() {
        if (this.tokens < 1) {
            throw new IllegalArgumentException("tokens must be positive: " + this.tokens);
        }
        this.listMacro = separatedListMacro();
        this.counterMacro = counterMacro();
        this.engine = engine();
        this.listInput = tokenize("x,".repeat(this.tokens - 1) + 'x');
        this.recursiveInput = "count!(" + "x ".repeat(64) + ')';
    }

    /**
     * Matches a comma-separated token-tree list directly.
     *
     * @return the literal number of captured list elements, or {@code -1} if matching fails
     */
    @Benchmark
    public int matchSeparatedList() {
        final MatchResult result = this.listMacro.match(this.listInput, 0, this.listInput.size() - 1);
        if (result instanceof MatchResult.Matched matched) {
            return matched.bindings().count("x");
        }
        return -1;
    }

    /**
     * Expands a 64-level recursive counter through the complete token engine.
     *
     * @return the number of significant output tokens, excluding EOF
     */
    @Benchmark
    public int expandRecursive() {
        final Diagnostics diagnostics = Diagnostics.create();
        final SourceMap sources = SourceMap.create();
        final SourceUnit root = sources.addRoot(SourceText.of("benchmark.pattern", this.recursiveInput));
        final ExpandedTokens expanded = this.engine.run(
                PreprocessRequest.of(root, diagnostics),
                MacroTable.of(List.of(this.counterMacro.asProceduralMacro())));
        return expanded.size() - 1;
    }

    /**
     * Builds the direct comma-separated token-tree matcher.
     *
     * @return the immutable matcher
     */
    @NotNull
    private static PatternMacro separatedListMacro() {
        final MatcherNode.Repeat repetition = MatcherNode.Repeat.of(
                List.of(MatcherNode.Bind.of("x", Fragment.tokenTree())),
                MatcherNode.Exact.of(KINDS.kind(Kind.COMMA), ","),
                RepeatKind.ZERO_OR_MORE);
        final MacroRule rule = new MacroRule(List.of(repetition), List.of(), tokenize(""), null);
        return Objects.requireNonNull(PatternMacro.builder("list")
                .rule(rule)
                .build(Diagnostics.create()));
    }

    /**
     * Builds a two-rule counter whose recursive output is rescanned by the token engine.
     *
     * @return the immutable recursive macro
     */
    @NotNull
    private static PatternMacro counterMacro() {
        final MacroRule empty = new MacroRule(
                List.of(),
                List.of(new TranscriberNode.Copy(0, 1)),
                tokenize("0"),
                null);
        final MatcherNode.Bind first = MatcherNode.Bind.of("first", Fragment.tokenTree());
        final MatcherNode.Repeat rest = MatcherNode.Repeat.of(
                List.of(MatcherNode.Bind.of("rest", Fragment.tokenTree())),
                null,
                RepeatKind.ZERO_OR_MORE);
        final TranscriberNode.RepeatOut remaining = new TranscriberNode.RepeatOut(
                List.of(new TranscriberNode.Var("rest", null)),
                null,
                null);
        final MacroRule recursive = new MacroRule(
                List.of(first, rest),
                List.of(
                        new TranscriberNode.Copy(0, 9),
                        remaining,
                        new TranscriberNode.Copy(10, 11)),
                tokenize("1 + count ! ( )"),
                null);
        return Objects.requireNonNull(PatternMacro.builder("count")
                .shape(InvocationShape.DELIMITED)
                .introducer(KINDS.kind(Kind.BANG))
                .rule(empty)
                .rule(recursive)
                .build(Diagnostics.create()));
    }

    /**
     * Creates the token engine used by the recursive expansion workload.
     *
     * @return a stateless configured preprocessor
     */
    @NotNull
    private static TokenPreprocessor engine() {
        return TokenPreprocessor.builder(VOCABULARY, LEXER)
                .identifiers(KindSet.of(KINDS.kind(Kind.IDENT)))
                .parentheses(PARENTHESES)
                .operators(KINDS.kind(Kind.HASH), KINDS.kind(Kind.HASH_HASH), KINDS.kind(Kind.COMMA))
                .stringize(StringizeRule.cStyle(KindSet.of(KINDS.kind(Kind.STRING))))
                .build();
    }

    /**
     * Tokenizes one standalone benchmark input.
     *
     * @param text complete input text
     * @return lossless token buffer
     */
    @NotNull
    private static TokenBuffer tokenize(@NotNull final String text) {
        return Tokenizer.tokenize(SourceText.of("<pattern-benchmark>", text), VOCABULARY, LEXER);
    }

    /**
     * Finds a configured bracket pair by declaration.
     *
     * @param open opening declaration
     * @param close closing declaration
     * @return configured pair
     */
    @NotNull
    private static BracketPair pair(@NotNull final Kind open, @NotNull final Kind close) {
        return VOCABULARY.brackets().stream()
                .filter(candidate -> candidate.open() == KINDS.kind(open)
                        && candidate.close() == KINDS.kind(close))
                .findFirst()
                .orElseThrow();
    }

    /**
     * Scans one token for both benchmark workloads.
     *
     * @param context callback-scoped cursor
     * @return consumed declaration
     */
    @NotNull
    private static Kind next(@NotNull final LexContext context) {
        final int current = context.peek();
        if (Character.isWhitespace(current)) {
            do {
                context.advance();
            } while (Character.isWhitespace(context.peek()));
            return Kind.WHITESPACE;
        }
        if (isIdentifierStart(current)) {
            do {
                context.advance();
            } while (isIdentifierStart(context.peek()) || Character.isDigit(context.peek()));
            return Kind.IDENT;
        }
        if (Character.isDigit(current)) {
            do {
                context.advance();
            } while (Character.isDigit(context.peek()));
            return Kind.NUMBER;
        }
        if (context.lookingAt("##")) {
            context.advance(2);
            return Kind.HASH_HASH;
        }
        context.advance();
        return switch (current) {
            case '!' -> Kind.BANG;
            case ',' -> Kind.COMMA;
            case '+' -> Kind.PLUS;
            case '#' -> Kind.HASH;
            case '(' -> Kind.L_PAREN;
            case ')' -> Kind.R_PAREN;
            default -> Kind.UNKNOWN;
        };
    }

    /**
     * Reports whether one code unit can start or continue an identifier.
     *
     * @param value unsigned UTF-16 unit or {@code -1}
     * @return {@code true} for an ASCII letter or underscore
     */
    private static boolean isIdentifierStart(final int value) {
        return value == '_' || value >= 'a' && value <= 'z' || value >= 'A' && value <= 'Z';
    }

    /**
     * Declares the small benchmark vocabulary.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @SuppressWarnings("ImmutableEnumChecker")
    private enum Kind implements KindDeclaration {

        /**
         * Identifier.
         */
        IDENT(KindSpec.token()),
        /**
         * Number.
         */
        NUMBER(KindSpec.token()),
        /**
         * String literal.
         */
        STRING(KindSpec.token()),
        /**
         * Invocation introducer.
         */
        BANG(KindSpec.fixed("!")),
        /**
         * Comma separator.
         */
        COMMA(KindSpec.fixed(",")),
        /**
         * Addition operator.
         */
        PLUS(KindSpec.fixed("+")),
        /**
         * Stringize operator.
         */
        HASH(KindSpec.fixed("#")),
        /**
         * Paste operator.
         */
        HASH_HASH(KindSpec.fixed("##")),
        /**
         * Opening parenthesis.
         */
        L_PAREN(KindSpec.fixed("(")),
        /**
         * Closing parenthesis.
         */
        R_PAREN(KindSpec.fixed(")")),
        /**
         * Whitespace trivia.
         */
        WHITESPACE(KindSpec.trivia()),
        /**
         * Unrecognized code unit.
         */
        UNKNOWN(KindSpec.errorToken()),
        /**
         * End of input.
         */
        EOF(KindSpec.eof()),
        /**
         * Error node.
         */
        ERROR(KindSpec.errorNode());

        /**
         * Immutable kind properties.
         */
        @NotNull
        private final KindSpec spec;

        /**
         * Creates one declaration.
         *
         * @param spec immutable registration properties
         */
        Kind(@NotNull final KindSpec spec) {
            this.spec = spec;
        }

        /**
         * Returns registration properties.
         *
         * @return immutable specification
         */
        @NotNull
        @Override
        public KindSpec spec() {
            return this.spec;
        }
    }
}
