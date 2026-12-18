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
import de.splatgames.aether.nodes.lex.TokenBuffer;
import de.splatgames.aether.nodes.parse.ParseEvents;
import de.splatgames.aether.nodes.syntax.SyntaxTree;
import de.splatgames.aether.nodes.syntax.green.GreenCache;
import de.splatgames.aether.nodes.syntax.green.GreenTreeSink;
import org.jetbrains.annotations.NotNull;
import org.openjdk.jmh.annotations.AuxCounters;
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

import java.util.Objects;
import java.util.concurrent.TimeUnit;

/**
 * Measures fresh and warmed green-cache construction on repetitive and realistic configuration corpora.
 *
 * <p>Tokenization and parsing are prepared outside the measurement. The warm cache is populated once per trial, while
 * the fresh variant creates an independent cache on every invocation. The secondary {@code entries} counter records the
 * retained entry count after the most recent build; it is not a hit count. Mutable builders and caches are confined to
 * one benchmark thread, so the benchmark must run with one thread.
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
public class GreenCacheBenchmark {

    /**
     * Requested lower bound for generated source characters.
     */
    @Param({"1048576"})
    public int sourceChars;

    /**
     * Corpus name: {@code REPETITIVE} or {@code REALISTIC}.
     */
    @NotNull
    @Param({"REPETITIVE", "REALISTIC"})
    public String corpus = "";

    /**
     * Prepared immutable event stream.
     */
    @NotNull
    private ParseEvents events = ConfigSyntax.parse(ConfigSyntax.tokenize(""));

    /**
     * Builder used only by the fresh-cache measurement.
     */
    @NotNull
    private GreenTreeSink.Builder freshBuilder = GreenTreeSink.builder(ConfigSyntax.tokenize(""));

    /**
     * Builder permanently bound to the warmed cache.
     */
    @NotNull
    private GreenTreeSink.Builder warmBuilder = GreenTreeSink.builder(ConfigSyntax.tokenize(""));

    /**
     * Trial-wide cache populated before measurements begin.
     */
    @NotNull
    private GreenCache warm = GreenCache.create();

    /**
     * Creates state for the JMH harness.
     */
    public GreenCacheBenchmark() {
        // JMH creates benchmark state through the public no-argument constructor.
    }

    /**
     * Builds the selected corpus and populates the trial-wide warm cache.
     *
     * @throws IllegalArgumentException if {@link #corpus} is unknown
     */
    @Setup(Level.Trial)
    public void setUp() {
        final String text = switch (this.corpus) {
            case "REPETITIVE" -> ConfigSyntax.repeated(this.sourceChars);
            case "REALISTIC" -> BenchmarkInputs.config(this.sourceChars);
            default -> throw new IllegalArgumentException("unknown corpus: " + this.corpus);
        };
        final TokenBuffer tokens = ConfigSyntax.tokenize(text);
        this.events = ConfigSyntax.parse(tokens);
        this.freshBuilder = GreenTreeSink.builder(tokens);
        this.warm = GreenCache.create();
        this.warmBuilder = GreenTreeSink.builder(tokens).cache(this.warm);
        this.events.replay(this.warmBuilder.build());
    }

    /**
     * Builds a tree through a new empty cache and records its retained entry count.
     *
     * @param sharing the iteration-local secondary counters
     * @return the newly built attached tree
     * @throws NullPointerException if {@code sharing} is {@code null}
     */
    @NotNull
    @Benchmark
    public SyntaxTree buildFresh(@NotNull final Sharing sharing) {
        Objects.requireNonNull(sharing, "sharing");
        final GreenCache cache = GreenCache.create();
        final SyntaxTree tree = this.events.replay(this.freshBuilder.cache(cache).build());
        sharing.entries = cache.entryCount();
        return tree;
    }

    /**
     * Builds a tree through the populated trial-wide cache and records its retained entry count.
     *
     * @param sharing the iteration-local secondary counters
     * @return the newly built attached tree
     * @throws NullPointerException if {@code sharing} is {@code null}
     */
    @NotNull
    @Benchmark
    public SyntaxTree buildWarm(@NotNull final Sharing sharing) {
        Objects.requireNonNull(sharing, "sharing");
        final SyntaxTree tree = this.events.replay(this.warmBuilder.build());
        sharing.entries = this.warm.entryCount();
        return tree;
    }

    /**
     * Holds the retained-entry secondary metric for one JMH worker thread.
     *
     * <p>JMH reads the public field after each measurement iteration. The field is assigned per invocation rather than
     * accumulated because an auxiliary event score sums the iteration values.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @State(Scope.Thread)
    @AuxCounters(AuxCounters.Type.EVENTS)
    public static class Sharing {

        /**
         * Number of entries retained by the cache used for the most recent build.
         */
        public long entries;

        /**
         * Creates zeroed secondary counters for the JMH harness.
         */
        public Sharing() {
            // JMH creates auxiliary state through the public no-argument constructor.
        }

        /**
         * Clears the retained-entry counter before each measurement iteration.
         */
        @Setup(Level.Iteration)
        public void clear() {
            this.entries = 0L;
        }
    }
}
