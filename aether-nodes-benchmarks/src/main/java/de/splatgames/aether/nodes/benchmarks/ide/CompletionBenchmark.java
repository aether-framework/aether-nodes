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
import de.splatgames.aether.nodes.ide.AnalysisHost;
import de.splatgames.aether.nodes.ide.FeatureContext;
import de.splatgames.aether.nodes.ide.FileId;
import de.splatgames.aether.nodes.ide.FilePosition;
import de.splatgames.aether.nodes.ide.LanguageFeatures;
import de.splatgames.aether.nodes.ide.VfsPath;
import de.splatgames.aether.nodes.ide.WorkspaceChange;
import de.splatgames.aether.nodes.ide.completion.CompletionDetails;
import de.splatgames.aether.nodes.ide.completion.CompletionItem;
import de.splatgames.aether.nodes.ide.completion.CompletionKind;
import de.splatgames.aether.nodes.ide.completion.CompletionList;
import de.splatgames.aether.nodes.ide.completion.CompletionProvider;
import de.splatgames.aether.nodes.ide.completion.CompletionTrigger;
import de.splatgames.aether.nodes.ide.navigation.Markup;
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
 * Measures completion requests through the public analysis API on a file with many lines.
 *
 * <p>The provider looks up the word at the caret and offers every name of a fixed list. With more names than the
 * default bound the host narrows the list to the typed prefix, which is part of the measurement.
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
public class CompletionBenchmark {

    /**
     * Path of the benchmark overlay.
     */
    @NotNull
    private static final VfsPath PATH = VfsPath.of("mem:///completion-benchmark.nodes");

    /**
     * Repeated line of the benchmark document.
     */
    private static final String LINE = "server port value other\n";

    /**
     * Number of lines before the line with the caret.
     */
    @Param({"5000", "10000"})
    public int lines;

    /**
     * Number of names the provider offers.
     */
    @Param({"500", "20000"})
    public int candidates;

    /**
     * Host retained for the complete JMH trial.
     */
    @Nullable
    private AnalysisHost host;

    /**
     * Caret behind a typed prefix at the end of the document.
     */
    @Nullable
    private FilePosition caret;

    /**
     * Text that the next edit installs, one of two that differ in one character.
     */
    @Nullable
    private String next;

    /**
     * Text that is installed at the moment.
     */
    @Nullable
    private String current;

    /**
     * Creates state for the JMH harness.
     */
    public CompletionBenchmark() {
        // JMH creates benchmark state through the public no-argument constructor.
    }

    /**
     * Creates the host, installs the document and parses it once per trial.
     */
    @Setup(Level.Trial)
    public void setUp() {
        final List<CompletionItem> items = new ArrayList<>(this.candidates);
        for (int index = 0; index < this.candidates; index++) {
            items.add(CompletionItem.of("option" + index, CompletionKind.PROPERTY)
                    .withDetail("int").withData("option" + index));
        }
        final LanguageFeatures features = LanguageFeatures.builder("completion-benchmark")
                .syntax(HighlightBenchmark.SYNTAX)
                .completion(new Names(List.copyOf(items)))
                .build();
        this.host = AnalysisHost.builder(features).build();
        this.current = LINE.repeat(this.lines) + "opt";
        this.next = "S" + this.current.substring(1);
        this.install(this.current);
        final FileId file = Objects.requireNonNull(this.host.snapshot().fileId(PATH));
        this.caret = new FilePosition(file, this.current.length());
        this.host.snapshot().parse(file, Cancellation.NONE);
    }

    /**
     * Closes the benchmark host after one trial.
     */
    @TearDown(Level.Trial)
    public void tearDown() {
        final AnalysisHost open = this.host;
        if (open != null) {
            open.close();
        }
        this.host = null;
        this.caret = null;
        this.current = null;
        this.next = null;
    }

    /**
     * Completes in an unchanged document whose syntax tree is already known.
     *
     * @return the list for the caret
     */
    @NotNull
    @Benchmark
    public CompletionList warm() {
        return this.host().snapshot().completion(this.caret(), CompletionTrigger.invoked(), Cancellation.NONE);
    }

    /**
     * Changes one character and completes, so that the document is parsed again as it is while a user types.
     *
     * @return the list for the caret
     */
    @NotNull
    @Benchmark
    public CompletionList afterEdit() {
        final String text = Objects.requireNonNull(this.next, "benchmark is not set up");
        this.next = this.current;
        this.current = text;
        this.install(text);
        return this.warm();
    }

    /**
     * Loads the details of one item in an unchanged document.
     *
     * @return the details
     */
    @Nullable
    @Benchmark
    public CompletionDetails resolve() {
        return this.host().snapshot().resolveCompletion(this.caret().file(), "option7", Cancellation.NONE);
    }

    /**
     * Installs a document text.
     *
     * @param text complete document text
     */
    private void install(@NotNull final String text) {
        this.host().apply(WorkspaceChange.builder().setOverlay(PATH, text, List.of()).build());
    }

    /**
     * Returns the host of the trial.
     *
     * @return the open host
     */
    @NotNull
    private AnalysisHost host() {
        return Objects.requireNonNull(this.host, "benchmark is not set up");
    }

    /**
     * Returns the caret of every request.
     *
     * @return the caret behind the typed prefix
     */
    @NotNull
    private FilePosition caret() {
        return Objects.requireNonNull(this.caret, "benchmark is not set up");
    }

    /**
     * Offers a fixed list for the word at the caret.
     *
     * @param items every item
     * @author Erik Pförtner
     * @since 0.2.0
     */
    private record Names(@NotNull List<CompletionItem> items) implements CompletionProvider {

        /**
         * Offers all names in place of the word at the caret.
         *
         * @param context active context
         * @param offset caret offset
         * @param trigger trigger of the request
         * @return every item
         */
        @NotNull
        @Override
        public CompletionList complete(@NotNull final FeatureContext context, final int offset,
                                       @NotNull final CompletionTrigger trigger) {
            return CompletionList.of(
                    CompletionList.wordRange(context.text(), offset, Character::isJavaIdentifierPart), this.items);
        }

        /**
         * Describes an item by its data.
         *
         * @param context active context
         * @param data item data
         * @return the details
         */
        @NotNull
        @Override
        public CompletionDetails resolve(@NotNull final FeatureContext context, @NotNull final String data) {
            return CompletionDetails.of().withDocumentation(Markup.markdown(data));
        }
    }
}
