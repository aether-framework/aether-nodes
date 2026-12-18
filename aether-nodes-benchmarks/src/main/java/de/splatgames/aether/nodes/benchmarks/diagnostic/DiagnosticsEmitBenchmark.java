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

package de.splatgames.aether.nodes.benchmarks.diagnostic;

import de.splatgames.aether.nodes.diagnostic.Diagnostic;
import de.splatgames.aether.nodes.diagnostic.Label;
import de.splatgames.aether.nodes.diagnostic.Severity;
import de.splatgames.aether.nodes.diagnostic.message.Message;
import de.splatgames.aether.nodes.diagnostic.report.DiagnosticPolicy;
import de.splatgames.aether.nodes.diagnostic.report.Diagnostics;
import de.splatgames.aether.nodes.source.Span;
import org.jetbrains.annotations.NotNull;
import org.openjdk.jmh.annotations.Benchmark;
import org.openjdk.jmh.annotations.BenchmarkMode;
import org.openjdk.jmh.annotations.Fork;
import org.openjdk.jmh.annotations.Level;
import org.openjdk.jmh.annotations.Measurement;
import org.openjdk.jmh.annotations.Mode;
import org.openjdk.jmh.annotations.OperationsPerInvocation;
import org.openjdk.jmh.annotations.Param;
import org.openjdk.jmh.annotations.Scope;
import org.openjdk.jmh.annotations.Setup;
import org.openjdk.jmh.annotations.State;
import org.openjdk.jmh.annotations.TearDown;
import org.openjdk.jmh.annotations.Warmup;

/**
 * Measures diagnostic acceptance with exact deduplication, no deduplication and small or larger label lists.
 *
 * <p>Each invocation creates a non-retaining collector with a discarding sink and emits 256 prepared errors. Distinct
 * inputs exercise ordinary membership insertion. Half-duplicate inputs repeat each of 128 values once and therefore
 * separate exact-deduplication savings from the testing preset. One-label and eight-label inputs expose structural hash
 * cost; diagnostic hashes are cached before measurement by setup.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see Diagnostics#emit(Diagnostic)
 */
@State(Scope.Benchmark)
@BenchmarkMode(Mode.AverageTime)
@Fork(2)
@Warmup(iterations = 5, time = 1)
@Measurement(iterations = 5, time = 1)
public class DiagnosticsEmitBenchmark {

    /**
     * Number of emissions performed per measured invocation.
     */
    private static final int EMISSIONS = 256;

    /**
     * Selects exact default collection or duplicate-preserving testing collection.
     */
    @NotNull
    @Param({"DEFAULT", "TESTING"})
    public String policyName = "DEFAULT";

    /**
     * Policy selected for the current trial.
     */
    @NotNull
    private DiagnosticPolicy policy = DiagnosticPolicy.DEFAULT;

    /**
     * Distinct diagnostics with one primary label.
     */
    @NotNull
    private Diagnostic[] distinctOne = new Diagnostic[0];

    /**
     * Fifty-percent duplicate diagnostics with one primary label.
     */
    @NotNull
    private Diagnostic[] duplicateOne = new Diagnostic[0];

    /**
     * Distinct diagnostics with one primary and seven secondary labels.
     */
    @NotNull
    private Diagnostic[] distinctEight = new Diagnostic[0];

    /**
     * Fifty-percent duplicate diagnostics with eight labels.
     */
    @NotNull
    private Diagnostic[] duplicateEight = new Diagnostic[0];

    /**
     * Creates state for the JMH harness.
     */
    public DiagnosticsEmitBenchmark() {
        // JMH creates benchmark state through the public no-argument constructor.
    }

    /**
     * Prepares immutable input arrays and warms their cached structural hashes once per trial.
     */
    @Setup(Level.Trial)
    public void setUp() {
        this.policy = "TESTING".equals(this.policyName)
                ? DiagnosticPolicy.TESTING
                : DiagnosticPolicy.DEFAULT;
        this.distinctOne = createDistinct(1);
        this.duplicateOne = duplicateHalf(this.distinctOne);
        this.distinctEight = createDistinct(8);
        this.duplicateEight = duplicateHalf(this.distinctEight);
        warmHashes(this.distinctOne);
        warmHashes(this.distinctEight);
    }

    /**
     * Clears prepared arrays after a trial; repeated calls remain valid.
     */
    @TearDown(Level.Trial)
    public void tearDown() {
        this.distinctOne = new Diagnostic[0];
        this.duplicateOne = new Diagnostic[0];
        this.distinctEight = new Diagnostic[0];
        this.duplicateEight = new Diagnostic[0];
        this.policy = DiagnosticPolicy.DEFAULT;
    }

    /**
     * Emits 256 distinct one-label errors.
     *
     * @return the accepted error count
     */
    @Benchmark
    @OperationsPerInvocation(EMISSIONS)
    public int distinctOneLabel() {
        return this.emit(this.distinctOne);
    }

    /**
     * Emits 128 one-label values twice each.
     *
     * @return the accepted error count after configured deduplication
     */
    @Benchmark
    @OperationsPerInvocation(EMISSIONS)
    public int halfDuplicateOneLabel() {
        return this.emit(this.duplicateOne);
    }

    /**
     * Emits 256 distinct eight-label errors.
     *
     * @return the accepted error count
     */
    @Benchmark
    @OperationsPerInvocation(EMISSIONS)
    public int distinctEightLabels() {
        return this.emit(this.distinctEight);
    }

    /**
     * Emits 128 eight-label values twice each.
     *
     * @return the accepted error count after configured deduplication
     */
    @Benchmark
    @OperationsPerInvocation(EMISSIONS)
    public int halfDuplicateEightLabels() {
        return this.emit(this.duplicateEight);
    }

    /**
     * Emits one prepared array through a fresh non-retaining collector.
     *
     * @param diagnostics the prepared diagnostic sequence
     * @return the accepted error count
     */
    private int emit(@NotNull final Diagnostic[] diagnostics) {
        final Diagnostics collector = Diagnostics.builder()
                .policy(this.policy)
                .retain(false)
                .build();
        for (final Diagnostic diagnostic : diagnostics) {
            collector.emit(diagnostic);
        }
        collector.finish();
        return collector.errorCount();
    }

    /**
     * Creates 256 distinct errors with the requested label count.
     *
     * @param labelCount one or eight labels
     * @return the prepared array
     */
    @NotNull
    private static Diagnostic[] createDistinct(final int labelCount) {
        final Diagnostic[] diagnostics = new Diagnostic[EMISSIONS];
        for (int index = 0; index < diagnostics.length; index++) {
            final Span anchor = Span.of(0, index, index + 1);
            final Diagnostic.Builder builder = Diagnostic.builder(
                    Severity.ERROR, Message.text("error " + index)).label(Label.primary(anchor));
            for (int label = 1; label < labelCount; label++) {
                final Span support = Span.of(label, index + label, index + label + 1);
                addSecondary(builder, support, label);
            }
            diagnostics[index] = builder.build();
        }
        return diagnostics;
    }

    /**
     * Appends one secondary label while deliberately consuming the fluent return.
     *
     * @param builder the mutable diagnostic builder
     * @param support the supporting span
     * @param label the stable label number
     */
    @SuppressWarnings("CheckReturnValue")
    private static void addSecondary(@NotNull final Diagnostic.Builder builder, @NotNull final Span support,
                                     final int label) {
        builder.label(Label.secondary(support, "label " + label));
    }

    /**
     * Repeats each value from the first half exactly twice.
     *
     * @param distinct the 256 distinct values
     * @return a 256-element sequence containing 50 percent duplicates
     */
    @NotNull
    private static Diagnostic[] duplicateHalf(@NotNull final Diagnostic[] distinct) {
        final Diagnostic[] duplicates = new Diagnostic[EMISSIONS];
        for (int index = 0; index < duplicates.length; index++) {
            duplicates[index] = distinct[index / 2];
        }
        return duplicates;
    }

    /**
     * Computes every deterministic hash before benchmark measurement.
     *
     * @param diagnostics the values to warm
     */
    private static void warmHashes(@NotNull final Diagnostic[] diagnostics) {
        for (final Diagnostic diagnostic : diagnostics) {
            final int _ = diagnostic.hashCode();
        }
    }
}
