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
import de.splatgames.aether.nodes.ide.FilePosition;
import de.splatgames.aether.nodes.ide.IdeQueries;
import de.splatgames.aether.nodes.ide.LanguageFeatures;
import de.splatgames.aether.nodes.ide.VfsPath;
import de.splatgames.aether.nodes.ide.WorkspaceChange;
import de.splatgames.aether.nodes.ide.WorkspaceEdit;
import de.splatgames.aether.nodes.ide.rename.RenamePreparation;
import de.splatgames.aether.nodes.ide.rename.RenameProvider;
import de.splatgames.aether.nodes.ide.rename.RenameResult;
import de.splatgames.aether.nodes.ide.rename.RenameTarget;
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
import java.util.concurrent.TimeUnit;

/**
 * Measures the check before a rename and the rename of a name that is used once in every line.
 *
 * <p>The target is 50 milliseconds from the request to the encoded answer at 5,000 lines and 5,000 uses. These methods
 * measure the part without a protocol; {@link de.splatgames.aether.nodes.benchmarks.lsp.WorkspaceEditBenchmark}
 * measures the whole. The result is recorded and does not fail a build.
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
public class RenameBenchmark {

    /**
     * Name that is renamed.
     */
    @NotNull
    private static final String NAME = "target";

    /**
     * Line with one use of the name.
     */
    @NotNull
    private static final String LINE = "alpha target gamma delta\n";

    /**
     * Number of files that share the lines in {@link #fiftyFiles()}.
     */
    private static final int FILES = 50;

    /**
     * Number of lines, in one file or in all files together.
     */
    @Param({"5000", "10000"})
    public int lines;

    /**
     * Host with all lines in one file.
     */
    @Nullable
    private AnalysisHost single;

    /**
     * Host with the lines spread over {@value #FILES} files.
     */
    @Nullable
    private AnalysisHost many;

    /**
     * Number of edits so far; makes every text different from the one before.
     */
    private int edits;

    /**
     * Creates state for the JMH harness.
     */
    public RenameBenchmark() {
        // JMH creates benchmark state through the public no-argument constructor.
    }

    /**
     * Creates both hosts once per trial and runs one rename in each.
     */
    @Setup(Level.Trial)
    public void setUp() {
        final LanguageFeatures features = LanguageFeatures.builder("rename-benchmark")
                .syntax(HighlightBenchmark.SYNTAX)
                .rename(new NameRename())
                .build();
        this.single = AnalysisHost.builder(features).build();
        this.many = AnalysisHost.builder(features).build();
        this.edit();
        final WorkspaceChange.Builder change = WorkspaceChange.builder();
        for (int file = 0; file < FILES; file++) {
            change.setOverlay(path(file), LINE.repeat(this.lines / FILES), List.of());
        }
        this.many.apply(change.build());
        this.oneFile();
        this.fiftyFiles();
    }

    /**
     * Closes both hosts after one trial.
     */
    @TearDown(Level.Trial)
    public void tearDown() {
        if (this.single != null) {
            this.single.close();
        }
        if (this.many != null) {
            this.many.close();
        }
        this.single = null;
        this.many = null;
    }

    /**
     * Checks the first use, as an editor does on the key press.
     *
     * @return the target with its placeholder
     */
    @Nullable
    @Benchmark
    public RenamePreparation prepare() {
        final Analysis analysis = host(this.single).snapshot();
        return analysis.prepareRename(caret(analysis), Cancellation.NONE);
    }

    /**
     * Renames all uses in one file.
     *
     * @return one edit per line
     */
    @NotNull
    @Benchmark
    public RenameResult oneFile() {
        return rename(host(this.single));
    }

    /**
     * Renames the same number of uses in {@value #FILES} files.
     *
     * @return one edit per line, spread over the files
     */
    @NotNull
    @Benchmark
    public RenameResult fiftyFiles() {
        return rename(host(this.many));
    }

    /**
     * Changes the first word and renames at once, so the parse is part of the time.
     *
     * @return one edit per line
     */
    @NotNull
    @Benchmark
    public RenameResult afterEdit() {
        this.edit();
        return this.oneFile();
    }

    /**
     * Replaces the text of the one file by one with another first word. Its length stays the same for a million edits.
     */
    private void edit() {
        this.edits++;
        host(this.single).apply(WorkspaceChange.builder().setOverlay(path(0),
                "w" + (1_000_000 + this.edits % 1_000_000) + ' ' + LINE.repeat(this.lines), List.of()).build());
    }

    /**
     * Renames the first use in the first file.
     *
     * @param host host to ask
     * @return the answer
     */
    @NotNull
    private static RenameResult rename(@NotNull final AnalysisHost host) {
        final Analysis analysis = host.snapshot();
        return analysis.rename(caret(analysis), "renamed", Cancellation.NONE);
    }

    /**
     * Finds the first use in the first file.
     *
     * @param analysis current analysis
     * @return the start of the use
     */
    @NotNull
    private static FilePosition caret(@NotNull final Analysis analysis) {
        final FileId file = Objects.requireNonNull(analysis.fileId(path(0)));
        return new FilePosition(file, Objects.requireNonNull(analysis.text(file)).asString().indexOf(NAME));
    }

    /**
     * Names one benchmark file.
     *
     * @param file number of the file
     * @return its path
     */
    @NotNull
    private static VfsPath path(final int file) {
        return VfsPath.of("mem:///rename-benchmark-" + file + ".nodes");
    }

    /**
     * Requires a host that the setup created.
     *
     * @param host host, or {@code null} before the setup
     * @return the host
     * @throws NullPointerException if {@code host} is {@code null}
     */
    @NotNull
    private static AnalysisHost host(@Nullable final AnalysisHost host) {
        return Objects.requireNonNull(host, "benchmark is not set up");
    }

    /**
     * Renames the word {@value RenameBenchmark#NAME} in every open file.
     *
     * @author Erik Pförtner
     * @since 0.2.0
     */
    public static final class NameRename implements RenameProvider {

        /**
         * Creates the provider.
         */
        public NameRename() {
            // The provider has no state.
        }

        /**
         * Accepts the name at the caret.
         *
         * @param context file context
         * @param offset start of a use
         * @return the target, or {@code null} elsewhere
         */
        @Nullable
        @Override
        public RenamePreparation prepare(@NotNull final FeatureContext context, final int offset) {
            return context.text().asString().startsWith(NAME, offset)
                    ? RenameTarget.of(TextRange.of(offset, offset + NAME.length())) : null;
        }

        /**
         * Replaces every use.
         *
         * @param context file context
         * @param offset start of a use
         * @param newName new name
         * @return the edits
         */
        @NotNull
        @Override
        public RenameResult rename(@NotNull final FeatureContext context, final int offset,
                                   @NotNull final String newName) {
            final WorkspaceEdit.Builder edit = WorkspaceEdit.builder();
            for (final FileId file : context.analysis().openFiles()) {
                final String text = context.query(IdeQueries.PARSE, file).text().asString();
                for (int at = text.indexOf(NAME); at >= 0; at = text.indexOf(NAME, at + NAME.length())) {
                    edit.replace(file, TextRange.of(at, at + NAME.length()), newName);
                }
            }
            return RenameResult.of(edit.build());
        }
    }
}
