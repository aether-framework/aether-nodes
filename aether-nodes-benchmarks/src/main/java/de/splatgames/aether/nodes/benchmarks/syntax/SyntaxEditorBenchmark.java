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

package de.splatgames.aether.nodes.benchmarks.syntax;

import de.splatgames.aether.nodes.benchmarks.inputs.BenchmarkInputs;
import de.splatgames.aether.nodes.benchmarks.inputs.ConfigSyntax;
import de.splatgames.aether.nodes.diagnostic.suggest.TextEdit;
import de.splatgames.aether.nodes.syntax.SyntaxNode;
import de.splatgames.aether.nodes.syntax.SyntaxToken;
import de.splatgames.aether.nodes.syntax.SyntaxTree;
import de.splatgames.aether.nodes.syntax.edit.SyntaxEdit;
import de.splatgames.aether.nodes.syntax.edit.SyntaxEditor;
import de.splatgames.aether.nodes.syntax.green.GreenElement;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Unmodifiable;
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
import java.util.concurrent.TimeUnit;

/**
 * Measures batch syntax editing and conversion of structural edits to source-text edits.
 *
 * <p>The one-mebibyte attached tree, red target tokens and green replacements are prepared outside the measurement.
 * Each invocation creates a new editor because an editor can finish only once, records 1, 100 or 10,000 distinct key
 * replacements, and returns a result derived from finishing. Mutable editor state is confined to one benchmark thread.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@State(Scope.Benchmark)
@BenchmarkMode(Mode.AverageTime)
@OutputTimeUnit(TimeUnit.MICROSECONDS)
@Fork(2)
@Warmup(iterations = 5, time = 1)
@Measurement(iterations = 5, time = 1)
public class SyntaxEditorBenchmark {

    /**
     * Requested lower bound for generated source characters.
     */
    @Param({"1048576"})
    public int sourceChars;

    /**
     * Number of distinct key tokens replaced per invocation.
     */
    @Param({"1", "100", "10000"})
    public int edits;

    /**
     * Prepared attached source tree.
     */
    @NotNull
    private SyntaxTree tree = ConfigSyntax.emptyTree();

    /**
     * Distinct red key tokens selected for replacement.
     */
    @NotNull
    private SyntaxToken[] targets = new SyntaxToken[0];

    /**
     * Position-independent replacement tokens matching {@link #targets}.
     */
    @NotNull
    private GreenElement[] replacements = new GreenElement[0];

    /**
     * Creates state for the JMH harness.
     */
    public SyntaxEditorBenchmark() {
        // JMH creates benchmark state through the public no-argument constructor.
    }

    /**
     * Builds the attached tree and selects evenly spaced entry keys and their replacements.
     *
     * @throws IllegalStateException if fewer entries exist than requested edits
     * @throws IllegalArgumentException if {@link #edits} is less than one
     */
    @Setup(Level.Trial)
    public void setUp() {
        if (this.edits < 1) {
            throw new IllegalArgumentException("edits must be positive: " + this.edits);
        }
        this.tree = ConfigSyntax.tree(BenchmarkInputs.config(this.sourceChars));
        final List<SyntaxNode> entries = ConfigSyntax.entries(this.tree);
        if (entries.size() < this.edits) {
            throw new IllegalStateException(
                    "source has " + entries.size() + " entries, fewer than requested edits " + this.edits);
        }
        final int step = entries.size() / this.edits;
        this.targets = new SyntaxToken[this.edits];
        this.replacements = new GreenElement[this.edits];
        for (int index = 0; index < this.edits; index++) {
            final SyntaxToken target = entries.get(index * step).firstToken();
            if (target == null) {
                throw new IllegalStateException("entry has no key token at index " + index * step);
            }
            this.targets[index] = target;
            this.replacements[index] = target.green().withTokenText("renamed_key");
        }
    }

    /**
     * Applies all prepared replacements and finishes one fresh editor.
     *
     * @return the structural edit and its new tree
     */
    @NotNull
    @Benchmark
    public SyntaxEdit finish() {
        return finishEdit();
    }

    /**
     * Applies all prepared replacements, finishes one fresh editor and derives source-text edits.
     *
     * @return the unmodifiable text edits in source order
     */
    @NotNull
    @Benchmark
    public @Unmodifiable List<TextEdit> finishWithTextEdits() {
        return finishEdit().textEdits();
    }

    /**
     * Records every prepared replacement in a new editor and finishes it once.
     *
     * @return the completed structural edit
     */
    @NotNull
    private SyntaxEdit finishEdit() {
        final SyntaxEditor editor = SyntaxEditor.on(this.tree);
        for (int index = 0; index < this.targets.length; index++) {
            editor.replace(this.targets[index], this.replacements[index]);
        }
        return editor.finish();
    }
}
