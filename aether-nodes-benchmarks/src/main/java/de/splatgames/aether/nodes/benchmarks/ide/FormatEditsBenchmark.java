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
import de.splatgames.aether.nodes.ide.TextReplacement;
import de.splatgames.aether.nodes.ide.VfsPath;
import de.splatgames.aether.nodes.ide.WorkspaceChange;
import de.splatgames.aether.nodes.ide.format.FormattingOptions;
import de.splatgames.aether.nodes.kind.EnumKinds;
import de.splatgames.aether.nodes.kind.KindDeclaration;
import de.splatgames.aether.nodes.kind.KindSpec;
import de.splatgames.aether.nodes.kind.SyntaxKind;
import de.splatgames.aether.nodes.lex.CharClass;
import de.splatgames.aether.nodes.lex.LexCodes;
import de.splatgames.aether.nodes.lex.LexContext;
import de.splatgames.aether.nodes.lex.Lexer;
import de.splatgames.aether.nodes.parse.Parser;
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

import java.util.List;
import java.util.Objects;
import java.util.concurrent.TimeUnit;

/**
 * Measures minimal formatting edits for sparse changes in a large line-oriented file.
 *
 * <p>Trial setup creates and parses numbered lines and precomputes provider text with every hundredth line uppercased.
 * Measured invocations run only the public analysis formatting path while reusing the memoized parse and immutable
 * text.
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
public class FormatEditsBenchmark {

    /**
     * Registered declaration mapping for the line language.
     */
    @NotNull
    private static final EnumKinds<BenchmarkKind> KINDS = EnumKinds.of(BenchmarkKind.class);

    /**
     * Stateless line-word lexer.
     */
    @NotNull
    private static final Lexer LEXER = FormatEditsBenchmark::lex;

    /**
     * Reusable flat lossless line language.
     */
    @NotNull
    private static final Language LANGUAGE = Language.builder("format-edits-benchmark", KINDS, LEXER)
            .tree(BenchmarkKind.ROOT, BenchmarkGrammar::new, BenchmarkGrammar::file)
            .build();

    /**
     * Syntax-provider adapter for benchmark hosts.
     */
    @NotNull
    private static final SyntaxProvider SYNTAX = (text, sources, unit, diagnostics, cancellation) ->
            new ParsedFile(text, LANGUAGE.parse(unit, diagnostics, cancellation));

    /**
     * Number of numbered lines in the benchmark document.
     */
    @Param({"10000"})
    public int lines;

    /**
     * Host retained for the complete JMH trial.
     */
    @Nullable
    private AnalysisHost host;

    /**
     * Analysis snapshot prepared after the overlay is installed.
     */
    @Nullable
    private Analysis analysis;

    /**
     * File id assigned to the benchmark overlay.
     */
    @Nullable
    private FileId file;

    /**
     * Precomputed complete provider output.
     */
    @Nullable
    private String formatted;

    /**
     * Creates state for the JMH harness.
     */
    public FormatEditsBenchmark() {
        // JMH creates benchmark state through the public no-argument constructor.
    }

    /**
     * Creates and warms the benchmark host once per trial.
     */
    @Setup(Level.Trial)
    public void setUp() {
        final StringBuilder current = new StringBuilder(this.lines * 10);
        final StringBuilder target = new StringBuilder(this.lines * 10);
        for (int index = 0; index < this.lines; index++) {
            current.append("line").append(index).append('\n');
            target.append(index % 100 == 0 ? "LINE" : "line").append(index).append('\n');
        }
        this.formatted = target.toString();
        final LanguageFeatures features = LanguageFeatures.builder("format-edits-benchmark")
                .syntax(SYNTAX)
                .formatting((context, options) -> this.formatted)
                .build();
        this.host = AnalysisHost.builder(features).build();
        final VfsPath path = VfsPath.of("mem:///format-edits-benchmark.nodes");
        this.host.apply(WorkspaceChange.builder()
                .setOverlay(path, current.toString(), List.of())
                .build());
        this.analysis = this.host.snapshot();
        this.file = Objects.requireNonNull(this.analysis.fileId(path));
        this.analysis.parse(this.file, Cancellation.NONE);
    }

    /**
     * Closes the benchmark host after one trial.
     */
    @TearDown(Level.Trial)
    public void tearDown() {
        final AnalysisHost current = this.host;
        if (current != null) {
            current.close();
        }
        this.host = null;
        this.analysis = null;
        this.file = null;
        this.formatted = null;
    }

    /**
     * Computes sparse minimal formatting replacements through the public analysis API.
     *
     * @return one replacement for every hundredth changed line
     */
    @NotNull
    @Benchmark
    public List<TextReplacement> formatEdits() {
        final Analysis currentAnalysis = Objects.requireNonNull(this.analysis, "benchmark is not set up");
        final FileId currentFile = Objects.requireNonNull(this.file, "benchmark is not set up");
        return currentAnalysis.format(currentFile, null, FormattingOptions.defaults(), Cancellation.NONE);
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
     * Scans one line word, newline or malformed character.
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
        if (context.eat('\r')) {
            context.eat('\n');
            return kind(BenchmarkKind.NEWLINE);
        }
        if (context.eat('\n')) {
            return kind(BenchmarkKind.NEWLINE);
        }
        context.advanceCodePoint();
        context.error(LexCodes.UNEXPECTED_CHARACTER,
                LexCodes.UNEXPECTED_CHARACTER.template().bind(Arg.code("char", context.lexeme())));
        return kind(BenchmarkKind.ERR);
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
         * Newline trivia.
         */
        NEWLINE(KindSpec.trivia()),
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
         * @param spec declaration properties
         */
        BenchmarkKind(@NotNull final KindSpec spec) {
            this.spec = spec;
        }

        /**
         * Returns declaration properties.
         *
         * @return immutable specification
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
         * @param parser active parser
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
