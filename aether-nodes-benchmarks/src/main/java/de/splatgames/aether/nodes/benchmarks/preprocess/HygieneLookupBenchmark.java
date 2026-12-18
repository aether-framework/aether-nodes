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

import de.splatgames.aether.nodes.preprocess.hygiene.HygienePolicy;
import de.splatgames.aether.nodes.preprocess.hygiene.HygieneTable;
import de.splatgames.aether.nodes.source.ExpansionKind;
import de.splatgames.aether.nodes.source.SegmentRole;
import de.splatgames.aether.nodes.source.SourceMap;
import de.splatgames.aether.nodes.source.SourceUnit;
import de.splatgames.aether.nodes.source.hygiene.Hygiene;
import de.splatgames.aether.nodes.source.hygiene.HygieneMode;
import de.splatgames.aether.nodes.source.hygiene.SyntaxContext;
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

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.TimeUnit;

/**
 * Measures memoized and cold hygiene-context lookup across many independent expansions.
 *
 * <p>Setup creates mixed-site expansions with distinct names so source-unit interning does not dominate the measured
 * hygiene operations. Every expansion has a definition token at offset zero and an argument token at offset four.
 * Memoized lookup optionally applies a mixed-site local policy; cold lookup creates a fresh table each invocation.
 *
 * <h2>Thread safety</h2>
 * JMH owns and publishes benchmark state. Setup mutates fields only before measurement, and measured methods read
 * immutable source units and thread-safe hygiene tables.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see HygieneTable
 */
@State(Scope.Benchmark)
@BenchmarkMode(Mode.AverageTime)
@OutputTimeUnit(TimeUnit.NANOSECONDS)
@Fork(2)
@Warmup(iterations = 5, time = 1)
@Measurement(iterations = 5, time = 1)
public class HygieneLookupBenchmark {

    /**
     * Selects the no-hygiene fast path or mark normalization.
     */
    @NotNull
    @Param({"NONE", "MARKS"})
    public String policy = "NONE";

    /**
     * Selects the number of distinct expansion units queried per invocation.
     */
    @Param({"4096"})
    public int expansions = 4_096;

    /**
     * Source-map lineage retaining every benchmark unit.
     */
    @NotNull
    private SourceMap sources = SourceMap.create();

    /**
     * Expansion units queried in stable allocation order.
     */
    @NotNull
    private List<SourceUnit> units = List.of();

    /**
     * Warm table used by {@link #lookup()}.
     */
    @NotNull
    private HygieneTable table = HygieneTable.create(this.sources);

    /**
     * Selected core normalization hook.
     */
    @NotNull
    private Hygiene hygiene = Hygiene.NONE;

    /**
     * Creates state for the JMH harness.
     */
    public HygieneLookupBenchmark() {
        // JMH creates benchmark state through the public no-argument constructor.
    }

    /**
     * Builds source units, selects the policy, and warms every measured context once per trial.
     *
     * @throws IllegalArgumentException if {@link #expansions} is negative or {@link #policy} is unknown
     */
    @Setup(Level.Trial)
    public void setUp() {
        if (this.expansions < 0) {
            throw new IllegalArgumentException("expansions must be non-negative: " + this.expansions);
        }
        this.sources = SourceMap.create();
        final SourceUnit root = this.sources.addRoot(SourceText.of("benchmark.c", "x"));
        final SourceUnit body = this.sources.addSynthetic(SourceText.of("<body>", "t = "), "body", null);
        final ArrayList<SourceUnit> generated = new ArrayList<>(this.expansions);
        for (int index = 0; index < this.expansions; index++) {
            generated.add(this.sources.beginExpansion(
                            root.span(),
                            "hygiene-" + index,
                            ExpansionKind.FUNCTION_MACRO)
                    .hygiene(HygieneMode.MIXED_SITE)
                    .appendCopied(body.span(), SegmentRole.DEFINITION)
                    .appendCopied(root.span(), SegmentRole.ARGUMENT)
                    .finish());
        }
        this.units = List.copyOf(generated);
        this.table = HygieneTable.create(this.sources);
        this.hygiene = switch (this.policy) {
            case "NONE" -> Hygiene.NONE;
            case "MARKS" -> HygienePolicy.mixedSite(this.table, namespace -> namespace == Namespace.LOCAL);
            default -> throw new IllegalArgumentException("unknown hygiene policy: " + this.policy);
        };
        for (final SourceUnit unit : this.units) {
            this.table.contextOf(unit.id(), 0);
            this.table.contextOf(unit.id(), 4);
        }
    }

    /**
     * Looks up every warm definition and argument context and optionally normalizes it for locals.
     *
     * @return the number of non-root binding contexts
     */
    @Benchmark
    public long lookup() {
        long nonRoot = 0L;
        for (final SourceUnit unit : this.units) {
            final int definition = this.binding(this.table.contextOf(unit.id(), 0));
            final int argument = this.binding(this.table.contextOf(unit.id(), 4));
            if (definition != SyntaxContext.ROOT) {
                nonRoot++;
            }
            if (argument != SyntaxContext.ROOT) {
                nonRoot++;
            }
        }
        return nonRoot;
    }

    /**
     * Derives every definition and argument context once in a fresh table.
     *
     * @return the number of non-root raw contexts
     */
    @Benchmark
    public long contextOfCold() {
        final HygieneTable cold = HygieneTable.create(this.sources);
        long nonRoot = 0L;
        for (final SourceUnit unit : this.units) {
            if (cold.contextOf(unit.id(), 0) != SyntaxContext.ROOT) {
                nonRoot++;
            }
            if (cold.contextOf(unit.id(), 4) != SyntaxContext.ROOT) {
                nonRoot++;
            }
        }
        return nonRoot;
    }

    /**
     * Applies the configured no-hygiene fast path or local normalization.
     *
     * @param context raw syntax context
     * @return the binding context
     */
    private int binding(final int context) {
        return this.hygiene == Hygiene.NONE
                ? SyntaxContext.ROOT
                : this.hygiene.normalize(context, Namespace.LOCAL);
    }

    /**
     * Defines the local namespace used by mixed-site normalization.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private enum Namespace {
        /**
         * Local-variable namespace.
         */
        LOCAL
    }
}
