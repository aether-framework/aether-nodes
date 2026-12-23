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

import de.splatgames.aether.nodes.control.Cancellation;
import de.splatgames.aether.nodes.ide.Analysis;
import de.splatgames.aether.nodes.ide.AnalysisHost;
import de.splatgames.aether.nodes.ide.FeatureContext;
import de.splatgames.aether.nodes.ide.FileId;
import de.splatgames.aether.nodes.ide.LanguageFeatures;
import de.splatgames.aether.nodes.ide.VfsPath;
import de.splatgames.aether.nodes.ide.WorkspaceChange;
import de.splatgames.aether.nodes.ide.hints.InlayHint;
import de.splatgames.aether.nodes.ide.hints.InlayHintProvider;
import de.splatgames.aether.nodes.ide.navigation.Markup;
import de.splatgames.aether.nodes.source.text.TextRange;
import de.splatgames.aether.nodes.syntax.SyntaxToken;
import de.splatgames.aether.nodes.syntax.TokenAtOffset;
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
import java.util.List;
import java.util.Objects;
import java.util.concurrent.TimeUnit;

/**
 * Measures inlay hints with two hints in every line.
 *
 * <p>The target is 50 milliseconds from the request to the encoded answer at 5,000 lines, also when the editor asks for
 * the whole file. The time for the visible part should hardly depend on the length of the file. These methods measure
 * the part without a protocol; {@link de.splatgames.aether.nodes.benchmarks.lsp.InlayHintEncodingBenchmark} measures
 * the way to the client. The result is recorded and does not fail a build.
 *
 * @author Erik Pförtner
 * @since 0.2.0
 */
@State(Scope.Benchmark)
@BenchmarkMode(Mode.AverageTime)
@OutputTimeUnit(TimeUnit.MILLISECONDS)
@Fork(2)
@Warmup(iterations = 5, time = 1)
@Measurement(iterations = 5, time = 1)
public class InlayHintBenchmark {

    /**
     * Line with two words that get a hint.
     */
    @NotNull
    public static final String LINE = "alpha target gamma delta\n";

    /**
     * Number of lines that an editor shows at once.
     */
    private static final int VISIBLE_LINES = 200;

    /**
     * Path of the measured file.
     */
    @NotNull
    private static final VfsPath PATH = VfsPath.of("mem:///inlay-hint-benchmark.nodes");

    /**
     * Number of lines in the file.
     */
    @Param({"5000", "10000"})
    public int lines;

    /**
     * Host with the measured file.
     */
    @Nullable
    private AnalysisHost host;

    /**
     * Number of edits so far; makes every text different from the one before.
     */
    private int edits;

    /**
     * Creates state for the JMH harness.
     */
    public InlayHintBenchmark() {
        // JMH creates benchmark state through the public no-argument constructor.
    }

    /**
     * Creates the host once per trial and parses the file.
     */
    @Setup(Level.Trial)
    public void setUp() {
        this.host = AnalysisHost.builder(LanguageFeatures.builder("inlay-hint-benchmark")
                .syntax(HighlightBenchmark.SYNTAX)
                .inlayHints(new WordHints())
                .build()).build();
        this.edit();
        this.wholeFile();
    }

    /**
     * Closes the host after one trial.
     */
    @TearDown(Level.Trial)
    public void tearDown() {
        if (this.host != null) {
            this.host.close();
        }
        this.host = null;
    }

    /**
     * Computes the hints of {@value #VISIBLE_LINES} lines in the middle of the file.
     *
     * @return the hints
     */
    @NotNull
    @Benchmark
    public List<InlayHint> visiblePart() {
        final int start = this.lines / 2 * LINE.length();
        final Analysis analysis = this.host().snapshot();
        return analysis.inlayHints(file(analysis), TextRange.of(start, start + VISIBLE_LINES * LINE.length() - 1),
                Cancellation.NONE);
    }

    /**
     * Computes the hints of all lines. At 10,000 lines there are twice as many as one answer can hold.
     *
     * @return the hints
     */
    @NotNull
    @Benchmark
    public List<InlayHint> wholeFile() {
        final Analysis analysis = this.host().snapshot();
        return analysis.inlayHints(file(analysis), null, Cancellation.NONE);
    }

    /**
     * Changes the first word and asks for the visible part at once, so the parse is part of the time.
     *
     * @return the hints
     */
    @NotNull
    @Benchmark
    public List<InlayHint> afterEdit() {
        this.edit();
        return this.visiblePart();
    }

    /**
     * Computes the tooltip of a hint in the middle of the file.
     *
     * @return the tooltip
     */
    @Nullable
    @Benchmark
    public Markup resolve() {
        final Analysis analysis = this.host().snapshot();
        return analysis.resolveInlayHint(file(analysis), Integer.toString(this.lines / 2 * LINE.length()),
                Cancellation.NONE);
    }

    /**
     * Replaces the first line by one with another first word. The length of the file is always the same.
     */
    private void edit() {
        this.edits++;
        this.host().apply(WorkspaceChange.builder().setOverlay(PATH,
                "w" + (1_000 + this.edits % 1_000) + " target gamma delta\n" + LINE.repeat(this.lines - 1),
                List.of()).build());
    }

    /**
     * Requires the host that the setup created.
     *
     * @return the host
     * @throws NullPointerException if the benchmark is not set up
     */
    @NotNull
    private AnalysisHost host() {
        return Objects.requireNonNull(this.host, "benchmark is not set up");
    }

    /**
     * Finds the measured file.
     *
     * @param analysis current analysis
     * @return the file
     */
    @NotNull
    private static FileId file(@NotNull final Analysis analysis) {
        return Objects.requireNonNull(analysis.fileId(PATH));
    }

    /**
     * Gives the words {@code target} and {@code delta} a hint and walks only the tokens in the visible part.
     *
     * @author Erik Pförtner
     * @since 0.2.0
     */
    public static final class WordHints implements InlayHintProvider {

        /**
         * Creates the provider.
         */
        public WordHints() {
            // The provider has no state.
        }

        /**
         * Computes the hints from the first token of the range to its last.
         *
         * @param context file context
         * @param range visible part
         * @return two hints for each line
         */
        @NotNull
        @Override
        public List<InlayHint> hints(@NotNull final FeatureContext context, @NotNull final TextRange range) {
            final TokenAtOffset first = context.syntax().tree().root().tokenAtOffset(range.start());
            SyntaxToken token = first.left() != null ? first.left() : first.right();
            final List<InlayHint> hints = new ArrayList<>();
            while (token != null && token.range().start() <= range.end()) {
                context.cancellation().checkCancelled();
                final String text = token.text();
                if (text.equals("target")) {
                    hints.add(InlayHint.type(token.range().end(), ": int")
                            .withData(Integer.toString(token.range().start())));
                } else if (text.equals("delta")) {
                    hints.add(InlayHint.parameter(token.range().start(), "size:")
                            .withData(Integer.toString(token.range().start())));
                }
                token = token.nextToken();
            }
            return hints;
        }

        /**
         * Reads the word at the offset in the data.
         *
         * @param context file context
         * @param data offset of a word
         * @return the word
         */
        @Nullable
        @Override
        public Markup resolve(@NotNull final FeatureContext context, @NotNull final String data) {
            final SyntaxToken token = context.syntax().tree().root().tokenAtOffset(Integer.parseInt(data)).right();
            return token == null ? null : Markup.markdown("**" + token.text() + "**");
        }
    }
}
