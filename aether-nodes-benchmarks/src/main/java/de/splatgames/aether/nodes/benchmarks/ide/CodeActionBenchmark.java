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
import de.splatgames.aether.nodes.diagnostic.Diagnostic;
import de.splatgames.aether.nodes.diagnostic.message.Message;
import de.splatgames.aether.nodes.diagnostic.suggest.Applicability;
import de.splatgames.aether.nodes.diagnostic.suggest.Suggestion;
import de.splatgames.aether.nodes.diagnostic.suggest.TextEdit;
import de.splatgames.aether.nodes.ide.Analysis;
import de.splatgames.aether.nodes.ide.AnalysisHost;
import de.splatgames.aether.nodes.ide.FileId;
import de.splatgames.aether.nodes.ide.LanguageFeatures;
import de.splatgames.aether.nodes.ide.VfsPath;
import de.splatgames.aether.nodes.ide.WorkspaceChange;
import de.splatgames.aether.nodes.ide.assist.CodeAction;
import de.splatgames.aether.nodes.ide.assist.CodeActionKind;
import de.splatgames.aether.nodes.ide.assist.CodeActionRequest;
import de.splatgames.aether.nodes.ide.assist.QuickFix;
import de.splatgames.aether.nodes.source.Span;
import de.splatgames.aether.nodes.source.text.TextRange;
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
import java.util.Set;
import java.util.concurrent.TimeUnit;

/**
 * Measures code actions of a file in which every tenth line has a problem with a fix.
 *
 * <p>The target is an answer within 50 milliseconds at 5,000 lines and 500 fixes. The result is recorded and does not
 * fail a build. All methods but {@link #afterEdit()} reuse the memoized parse and check, as an editor does after the
 * diagnostics of a revision were published.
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
public class CodeActionBenchmark {

    /**
     * Path of the measured document.
     */
    @NotNull
    private static final VfsPath PATH = VfsPath.of("mem:///code-action-benchmark.nodes");

    /**
     * Ordinary line. A space ends each line, because the word language has no line breaks.
     */
    @NotNull
    private static final String LINE = "alpha beta gamma delta";

    /**
     * Line with the word that is reported.
     */
    @NotNull
    private static final String BAD_LINE = "alpha wrong gamma delta";

    /**
     * Number of lines in the benchmark document.
     */
    @Param({"5000", "10000"})
    public int lines;

    /**
     * Host retained for the complete JMH trial.
     */
    @Nullable
    private AnalysisHost host;

    /**
     * Document id.
     */
    @Nullable
    private FileId file;

    /**
     * Text of the document without the changing first word.
     */
    @NotNull
    private String text = "";

    /**
     * Number of edits so far; makes every text different from the one before.
     */
    private int edits;

    /**
     * Creates state for the JMH harness.
     */
    public CodeActionBenchmark() {
        // JMH creates benchmark state through the public no-argument constructor.
    }

    /**
     * Creates the host once per trial and runs the check once.
     */
    @Setup(Level.Trial)
    public void setUp() {
        final LanguageFeatures features = LanguageFeatures.builder("code-action-benchmark")
                .syntax(HighlightBenchmark.SYNTAX)
                .diagnostics((context, diagnostics) -> {
                    final String current = context.text().asString();
                    for (int at = current.indexOf("wrong"); at >= 0; at = current.indexOf("wrong", at + 5)) {
                        final Span word = context.unit().span(at, at + 5);
                        diagnostics.emit(Diagnostic.warning(word, "wrong word").withSuggestions(List.of(
                                Suggestion.of(Message.text("write `right`"), Applicability.MACHINE_APPLICABLE,
                                        List.of(TextEdit.replace(word, "right"))))));
                    }
                })
                .quickFixes((context, diagnostic, suggestion) -> QuickFix.of(suggestion).withFixAll(true))
                .build();
        final StringBuilder document = new StringBuilder();
        for (int line = 0; line < this.lines; line++) {
            document.append(line % 10 == 0 ? BAD_LINE : LINE).append(' ');
        }
        this.text = document.toString();
        this.host = AnalysisHost.builder(features).build();
        this.edit();
        this.caret();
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
        this.file = null;
    }

    /**
     * Asks at a caret inside the reported word in the middle of the document.
     *
     * @return one fix
     */
    @NotNull
    @Benchmark
    public List<CodeAction> caret() {
        final int at = this.text.indexOf("wrong", this.text.length() / 2) + this.prefix().length();
        return this.ask(TextRange.of(at, at), Set.of());
    }

    /**
     * Asks for the whole document.
     *
     * @return the first 256 fixes
     */
    @NotNull
    @Benchmark
    public List<CodeAction> wholeFile() {
        return this.ask(TextRange.of(0, this.text.length()), Set.of());
    }

    /**
     * Asks for all fixes at once, as an editor does on save.
     *
     * @return one action with every fix
     */
    @NotNull
    @Benchmark
    public List<CodeAction> fixAll() {
        return this.ask(TextRange.of(0, 0), Set.of(CodeActionKind.SOURCE_FIX_ALL));
    }

    /**
     * Changes the first word and asks at once, so parse and check are part of the time.
     *
     * @return one fix
     */
    @NotNull
    @Benchmark
    public List<CodeAction> afterEdit() {
        this.edit();
        return this.caret();
    }

    /**
     * Replaces the document by one with another first word.
     */
    private void edit() {
        final AnalysisHost current = Objects.requireNonNull(this.host, "benchmark is not set up");
        this.edits++;
        current.apply(WorkspaceChange.builder().setOverlay(PATH, this.prefix() + this.text, List.of()).build());
        this.file = current.snapshot().fileId(PATH);
    }

    /**
     * Returns the changing first word, whose length stays the same for a million edits.
     *
     * @return the word and a space
     */
    @NotNull
    private String prefix() {
        return "w" + (1_000_000 + this.edits % 1_000_000) + ' ';
    }

    /**
     * Sends one request to the current revision.
     *
     * @param range asked range
     * @param only wanted kinds, empty for all
     * @return the actions
     */
    @NotNull
    private List<CodeAction> ask(@NotNull final TextRange range, @NotNull final Set<CodeActionKind> only) {
        final Analysis analysis = Objects.requireNonNull(this.host, "benchmark is not set up").snapshot();
        final FileId current = Objects.requireNonNull(this.file, "benchmark is not set up");
        return analysis.codeActions(CodeActionRequest.of(current, range).withOnly(only), Cancellation.NONE);
    }
}
