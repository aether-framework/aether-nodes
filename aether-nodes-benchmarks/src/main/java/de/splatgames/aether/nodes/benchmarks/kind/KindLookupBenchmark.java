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

package de.splatgames.aether.nodes.benchmarks.kind;

import de.splatgames.aether.nodes.kind.KindSet;
import de.splatgames.aether.nodes.kind.SyntaxKind;
import de.splatgames.aether.nodes.kind.Vocabulary;
import org.jetbrains.annotations.NotNull;
import org.openjdk.jmh.annotations.Benchmark;
import org.openjdk.jmh.annotations.BenchmarkMode;
import org.openjdk.jmh.annotations.Fork;
import org.openjdk.jmh.annotations.Level;
import org.openjdk.jmh.annotations.Measurement;
import org.openjdk.jmh.annotations.Mode;
import org.openjdk.jmh.annotations.OperationsPerInvocation;
import org.openjdk.jmh.annotations.Scope;
import org.openjdk.jmh.annotations.Setup;
import org.openjdk.jmh.annotations.State;
import org.openjdk.jmh.annotations.Warmup;

/**
 * Measures enum, registry, set and keyword lookup paths over one realistic kind vocabulary.
 *
 * <p>Constant and id probes cycle through every declaration. Keyword probes alternate hits with identifiers so the
 * vocabulary lookup measures successful and unsuccessful regions equally. Prepared state is immutable after setup and
 * each invocation folds lookup results to keep the measured work observable.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see BenchmarkKind
 */
@State(Scope.Benchmark)
@BenchmarkMode(Mode.Throughput)
@Fork(2)
@Warmup(iterations = 5, time = 1)
@Measurement(iterations = 5, time = 1)
public class KindLookupBenchmark {

    /**
     * Defines the number of lookups performed by each invocation.
     */
    private static final int PROBES = 256;

    /**
     * Holds enum constants repeated in stable declaration order.
     */
    @NotNull
    private BenchmarkKind[] constantProbes = new BenchmarkKind[0];

    /**
     * Holds registry ids corresponding to mapped kind probes.
     */
    @NotNull
    private int[] ids = new int[0];

    /**
     * Holds every declaration kind for membership checks.
     */
    @NotNull
    private KindSet set = KindSet.empty(BenchmarkKind.KINDS.registry());

    /**
     * Holds fixed text, roles and keyword lookup tables.
     */
    @NotNull
    private Vocabulary vocabulary = BenchmarkKind.KINDS.vocabulary();

    /**
     * Holds space-separated keyword and identifier spellings.
     */
    @NotNull
    private String words = "";

    /**
     * Holds the inclusive start of each spelling in {@link #words}.
     */
    @NotNull
    private int[] starts = new int[0];

    /**
     * Holds the exclusive end of each spelling in {@link #words}.
     */
    @NotNull
    private int[] ends = new int[0];

    /**
     * Creates state for the JMH harness.
     */
    public KindLookupBenchmark() {
        // JMH creates benchmark state through the public no-argument constructor.
    }

    /**
     * Prepares all lookup keys and a balanced keyword hit/miss text once per trial.
     */
    @Setup(Level.Trial)
    public void setUp() {
        final BenchmarkKind[] constants = BenchmarkKind.values();
        final String[] keywords = {"if", "else", "while", "return", "true", "false", "null", "import"};
        this.constantProbes = new BenchmarkKind[PROBES];
        this.ids = new int[PROBES];
        this.set = KindSet.copyOf(BenchmarkKind.KINDS.kinds());
        this.vocabulary = BenchmarkKind.KINDS.vocabulary();
        this.starts = new int[PROBES];
        this.ends = new int[PROBES];
        final StringBuilder text = new StringBuilder(PROBES * 12);
        for (int index = 0; index < PROBES; index++) {
            final BenchmarkKind constant = constants[index % constants.length];
            final SyntaxKind kind = BenchmarkKind.KINDS.kind(constant);
            this.constantProbes[index] = constant;
            this.ids[index] = kind.id();

            if (index > 0) {
                text.append(' ');
            }
            this.starts[index] = text.length();
            if ((index & 1) == 0) {
                text.append(keywords[index / 2 % keywords.length]);
            } else {
                text.append("identifier").append(index);
            }
            this.ends[index] = text.length();
        }
        this.words = text.toString();
    }

    /**
     * Maps declaration constants to syntax kinds and folds their ids.
     *
     * @return the sum of mapped kind ids
     */
    @Benchmark
    @OperationsPerInvocation(PROBES)
    public int kindByConstant() {
        int result = 0;
        for (final BenchmarkKind constant : this.constantProbes) {
            result += BenchmarkKind.KINDS.kind(constant).id();
        }
        return result;
    }

    /**
     * Resolves raw ids through the owning registry and folds the resolved ids.
     *
     * @return the sum of resolved kind ids
     */
    @Benchmark
    @OperationsPerInvocation(PROBES)
    public int kindById() {
        int result = 0;
        for (final int id : this.ids) {
            result += BenchmarkKind.KINDS.registry().kind(id).id();
        }
        return result;
    }

    /**
     * Checks raw ids against a prebuilt immutable kind set.
     *
     * @return the number of ids present in the set
     */
    @Benchmark
    @OperationsPerInvocation(PROBES)
    public int containsId() {
        int result = 0;
        for (final int id : this.ids) {
            if (this.set.containsId(id)) {
                result++;
            }
        }
        return result;
    }

    /**
     * Looks up keyword and identifier regions without allocating substrings.
     *
     * @return the number of regions recognized as keywords
     */
    @Benchmark
    @OperationsPerInvocation(PROBES)
    public int keyword() {
        int result = 0;
        for (int index = 0; index < PROBES; index++) {
            if (this.vocabulary.keyword(this.words, this.starts[index], this.ends[index]) != null) {
                result++;
            }
        }
        return result;
    }
}
