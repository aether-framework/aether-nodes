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

package de.splatgames.aether.nodes.benchmarks.ide;

import de.splatgames.aether.nodes.Language;
import de.splatgames.aether.nodes.control.Cancellation;
import de.splatgames.aether.nodes.diagnostic.message.Arg;
import de.splatgames.aether.nodes.ide.Analysis;
import de.splatgames.aether.nodes.ide.AnalysisHost;
import de.splatgames.aether.nodes.ide.FileId;
import de.splatgames.aether.nodes.ide.LanguageFeatures;
import de.splatgames.aether.nodes.ide.ParsedFile;
import de.splatgames.aether.nodes.ide.SyntaxProvider;
import de.splatgames.aether.nodes.ide.VfsPath;
import de.splatgames.aether.nodes.ide.WorkspaceChange;
import de.splatgames.aether.nodes.ide.highlight.HighlightKind;
import de.splatgames.aether.nodes.ide.highlight.HighlightToken;
import de.splatgames.aether.nodes.ide.highlight.TokenClassifier;
import de.splatgames.aether.nodes.kind.EnumKinds;
import de.splatgames.aether.nodes.kind.KindDeclaration;
import de.splatgames.aether.nodes.kind.KindSpec;
import de.splatgames.aether.nodes.kind.SyntaxKind;
import de.splatgames.aether.nodes.lex.CharClass;
import de.splatgames.aether.nodes.lex.LexCodes;
import de.splatgames.aether.nodes.lex.LexContext;
import de.splatgames.aether.nodes.lex.Lexer;
import de.splatgames.aether.nodes.parse.Parser;
import de.splatgames.aether.nodes.source.text.TextRange;
import de.splatgames.aether.nodes.syntax.SyntaxToken;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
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
import org.openjdk.jmh.annotations.TearDown;
import org.openjdk.jmh.annotations.Warmup;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Objects;
import java.util.Random;
import java.util.concurrent.TimeUnit;

/**
 * Measures full syntactic classification, sparse semantic emission and highlight normalization.
 *
 * <p>Trial setup creates and parses a flat file of one-character words. Every word has a syntactic variable highlight,
 * and every tenth word receives an equal-range semantic function highlight. Measured invocations run the public
 * analysis request path while reusing the memoized parse, once without and once with a highlight filter.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@State(Scope.Benchmark)
@BenchmarkMode(Mode.AverageTime)
@OutputTimeUnit(TimeUnit.MILLISECONDS)
@Fork(2)
@Warmup(iterations = 5, time = 1)
@Measurement(iterations = 5, time = 1)
public class HighlightBenchmark {

    /**
     * Registered declaration mapping for the flat word language.
     */
    @NotNull
    private static final EnumKinds<BenchmarkKind> KINDS = EnumKinds.of(BenchmarkKind.class);

    /**
     * Stateless word-and-space lexer.
     */
    @NotNull
    private static final Lexer LEXER = HighlightBenchmark::lex;

    /**
     * Reusable flat lossless language.
     */
    @NotNull
    private static final Language LANGUAGE = Language.builder("highlight-benchmark", KINDS, LEXER)
            .tree(BenchmarkKind.ROOT, BenchmarkGrammar::new, BenchmarkGrammar::file)
            .build();

    /**
     * Syntax-provider adapter for benchmark hosts, also for those of code actions and rename.
     */
    @NotNull
    public static final SyntaxProvider SYNTAX = (text, sources, unit, diagnostics, cancellation) ->
            new ParsedFile(text, LANGUAGE.parse(unit, diagnostics, cancellation));

    /**
     * Number of ranges the highlight filter returns, at most the smallest token count.
     *
     * @since 0.2.0
     */
    private static final int FILTER_RANGES = 10_000;

    /**
     * Number of one-character word tokens in the benchmark document.
     */
    @Param({"10000", "100000"})
    public int tokenCount;

    /**
     * Document in a host without a highlight filter, retained for the complete JMH trial.
     *
     * @since 0.2.0
     */
    @Nullable
    private OpenDocument plain;

    /**
     * The same document in a host whose language has a highlight filter.
     *
     * @since 0.2.0
     */
    @Nullable
    private OpenDocument filtered;

    /**
     * Creates state for the JMH harness.
     */
    public HighlightBenchmark() {
        // JMH creates benchmark state through the public no-argument constructor.
    }

    /**
     * Creates and warms both benchmark hosts once per trial.
     */
    @Setup(Level.Trial)
    public void setUp() {
        final TokenClassifier classifier = TokenClassifier.builder()
                .map(kind(BenchmarkKind.WORD), HighlightKind.VARIABLE)
                .build();
        final List<TextRange> uncoloured = this.filterRanges();
        this.plain = this.open(features().highlighting(classifier).build());
        this.filtered = this.open(features().highlighting(classifier, (context, range) -> uncoloured).build());
    }

    /**
     * Closes both benchmark hosts after one trial.
     */
    @TearDown(Level.Trial)
    public void tearDown() {
        if (this.plain != null) {
            this.plain.host().close();
        }
        if (this.filtered != null) {
            this.filtered.host().close();
        }
        this.plain = null;
        this.filtered = null;
    }

    /**
     * Computes normalized full-document highlights through the public analysis API.
     *
     * @return one non-overlapping token for every input word
     */
    @NotNull
    @Benchmark
    public List<HighlightToken> highlights() {
        return Objects.requireNonNull(this.plain, "benchmark is not set up").highlights();
    }

    /**
     * Computes the same highlights with a filter that returns {@value #FILTER_RANGES} unsorted one-word ranges.
     *
     * @return the tokens of all words outside the ranges and every semantic token
     * @since 0.2.0
     */
    @NotNull
    @Benchmark
    public List<HighlightToken> filteredHighlights() {
        return Objects.requireNonNull(this.filtered, "benchmark is not set up").highlights();
    }

    /**
     * Creates the registrations shared by both hosts.
     *
     * @return a builder without a token classifier
     * @since 0.2.0
     */
    @NotNull
    private static LanguageFeatures.Builder features() {
        return LanguageFeatures.builder("highlight-benchmark")
                .syntax(SYNTAX)
                .semanticHighlighting((context, range, sink) -> {
                    SyntaxToken token = context.syntax().tree().root().firstToken();
                    int wordIndex = 0;
                    int steps = 0;
                    while (token != null) {
                        if ((steps++ & 1_023) == 0) {
                            context.cancellation().checkCancelled();
                        }
                        if (token.kind() == kind(BenchmarkKind.WORD)) {
                            if (wordIndex % 10 == 0) {
                                sink.token(token.range(), HighlightKind.FUNCTION, 0);
                            }
                            wordIndex++;
                        }
                        token = token.nextToken();
                    }
                });
    }

    /**
     * Spreads the filter ranges evenly over the words of the document, in a fixed random order.
     *
     * @return ranges of one word each
     * @since 0.2.0
     */
    @NotNull
    private List<TextRange> filterRanges() {
        final int step = this.tokenCount / FILTER_RANGES;
        final ArrayList<TextRange> ranges = new ArrayList<>(FILTER_RANGES);
        for (int index = 0; index < FILTER_RANGES; index++) {
            final int word = index * step + step / 2;
            ranges.add(TextRange.of(2 * word, 2 * word + 1));
        }
        Collections.shuffle(ranges, new Random(42));
        return List.copyOf(ranges);
    }

    /**
     * Opens the benchmark document in a new host and memoizes its parse.
     *
     * @param features the language features of the host
     * @return the open document
     * @since 0.2.0
     */
    @NotNull
    private OpenDocument open(@NotNull final LanguageFeatures features) {
        final AnalysisHost host = AnalysisHost.builder(features).build();
        final VfsPath path = VfsPath.of("mem:///highlight-benchmark.nodes");
        host.apply(WorkspaceChange.builder()
                .setOverlay(path, "a ".repeat(this.tokenCount), List.of())
                .build());
        final Analysis analysis = host.snapshot();
        final FileId file = Objects.requireNonNull(analysis.fileId(path));
        analysis.parse(file, Cancellation.NONE);
        return new OpenDocument(host, analysis, file);
    }

    /**
     * Resolves one benchmark declaration to its syntax kind.
     *
     * @param declaration the declaration
     * @return the interned kind
     */
    @NotNull
    private static SyntaxKind kind(@NotNull final BenchmarkKind declaration) {
        return KINDS.kind(declaration);
    }

    /**
     * Scans one word, space, line break or malformed character.
     *
     * @param context the active lexer cursor
     * @return the consumed kind
     */
    @NotNull
    private static SyntaxKind lex(@NotNull final LexContext context) {
        if (context.eatIf(CharClass.ASCII_IDENT_START)) {
            context.eatWhile(CharClass.ASCII_IDENT_PART);
            return kind(BenchmarkKind.WORD);
        }
        if (context.eatIf(CharClass.HORIZONTAL_SPACE)) {
            context.eatWhile(CharClass.HORIZONTAL_SPACE);
            return kind(BenchmarkKind.SPACE);
        }
        if (context.eat('\n')) {
            return kind(BenchmarkKind.SPACE);
        }
        context.advanceCodePoint();
        context.error(LexCodes.UNEXPECTED_CHARACTER,
                LexCodes.UNEXPECTED_CHARACTER.template().bind(Arg.code("char", context.lexeme())));
        return kind(BenchmarkKind.ERR);
    }

    /**
     * Holds one host with its open document.
     *
     * @param host the host to close after the trial
     * @param analysis the analysis of the opened revision
     * @param file the id of the document
     * @author Erik Pförtner
     * @since 0.2.0
     */
    private record OpenDocument(@NotNull AnalysisHost host, @NotNull Analysis analysis, @NotNull FileId file) {

        /**
         * Computes the highlights of the whole document.
         *
         * @return normalized highlight tokens
         */
        @NotNull
        private List<HighlightToken> highlights() {
            return this.analysis.highlights(this.file, null, Cancellation.NONE);
        }
    }

    /**
     * Declares the flat benchmark language vocabulary.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @SuppressWarnings("ImmutableEnumChecker")
    private enum BenchmarkKind implements KindDeclaration {
        /**
         * Word token.
         */
        WORD(KindSpec.token()),
        /**
         * Trivia of horizontal space or one line break.
         */
        SPACE(KindSpec.trivia()),
        /**
         * Malformed-character token.
         */
        ERR(KindSpec.errorToken()),
        /**
         * Required EOF token.
         */
        EOF(KindSpec.eof()),
        /**
         * Document root node.
         */
        ROOT(KindSpec.node()),
        /**
         * Required recovery node.
         */
        ERROR(KindSpec.errorNode());

        /**
         * Immutable declaration properties.
         */
        @NotNull
        private final KindSpec spec;

        /**
         * Captures declaration properties.
         *
         * @param spec the declaration properties
         */
        BenchmarkKind(@NotNull final KindSpec spec) {
            this.spec = spec;
        }

        /**
         * Returns declaration properties.
         *
         * @return the immutable specification
         */
        @NotNull
        @Override
        public KindSpec spec() {
            return this.spec;
        }
    }

    /**
     * Consumes every flat word into the document root.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class BenchmarkGrammar {

        /**
         * Active parser cursor.
         */
        @NotNull
        private final Parser parser;

        /**
         * Captures one parser cursor.
         *
         * @param parser the active parser
         */
        private BenchmarkGrammar(@NotNull final Parser parser) {
            this.parser = parser;
        }

        /**
         * Consumes all words with deterministic recovery.
         */
        private void file() {
            while (!this.parser.atEof()) {
                if (this.parser.at(kind(BenchmarkKind.WORD))) {
                    this.parser.bump();
                } else {
                    this.parser.bumpError("unexpected token");
                }
            }
        }
    }
}
