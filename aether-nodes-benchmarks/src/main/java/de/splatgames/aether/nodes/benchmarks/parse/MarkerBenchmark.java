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

package de.splatgames.aether.nodes.benchmarks.parse;

import de.splatgames.aether.nodes.diagnostic.report.Diagnostics;
import de.splatgames.aether.nodes.lex.TokenBuffer;
import de.splatgames.aether.nodes.parse.CompletedMarker;
import de.splatgames.aether.nodes.parse.Marker;
import de.splatgames.aether.nodes.parse.ParseEvents;
import de.splatgames.aether.nodes.parse.ParseOptions;
import de.splatgames.aether.nodes.parse.Parser;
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
 * Measures ordinary completion, forward-parent wrapping and abandonment over a fixed marker count.
 *
 * <p>Every invocation creates a fresh parser over an EOF-only input. Completed child nodes sit inside one root,
 * preceding nodes form one left-deep chain, and abandoned markers exercise the safe trailing-pop path.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@State(Scope.Benchmark)
@BenchmarkMode(Mode.Throughput)
@Fork(2)
@Warmup(iterations = 5, time = 1)
@Measurement(iterations = 5, time = 1)
public class MarkerBenchmark {

    /**
     * Marker operations executed by each benchmark invocation.
     */
    static final int NODE_COUNT = 10_000;

    /**
     * EOF-only input excluding token traversal from marker measurements.
     */
    @NotNull
    private TokenBuffer tokens = ParserEventsBenchmark.emptyTokens();

    /**
     * Creates state for the JMH harness.
     */
    public MarkerBenchmark() {
        // JMH creates benchmark state through the public no-argument constructor.
    }

    /**
     * Recreates the immutable EOF-only fixture once per trial.
     */
    @Setup(Level.Trial)
    public void setUp() {
        this.tokens = ParserEventsBenchmark.emptyTokens();
    }

    /**
     * Opens and completes independent empty child nodes.
     *
     * @return the finalized flat event stream
     */
    @NotNull
    @Benchmark
    @OperationsPerInvocation(NODE_COUNT)
    public ParseEvents openComplete() {
        final Parser parser = parser();
        final Marker root = parser.open();
        for (int index = 0; index < NODE_COUNT; index++) {
            parser.open().complete(ParserEventsBenchmark.expressionKind());
        }
        root.complete(ParserEventsBenchmark.rootKind());
        return parser.finish();
    }

    /**
     * Wraps one completed node in a fixed-length forward-parent chain.
     *
     * @return the finalized left-deep event stream
     */
    @NotNull
    @Benchmark
    @OperationsPerInvocation(NODE_COUNT)
    public ParseEvents precedeComplete() {
        final Parser parser = parser();
        final Marker root = parser.open();
        CompletedMarker completed = parser.open().complete(ParserEventsBenchmark.expressionKind());
        for (int index = 1; index < NODE_COUNT; index++) {
            completed = completed.precede().complete(ParserEventsBenchmark.expressionKind());
        }
        root.complete(ParserEventsBenchmark.rootKind());
        return parser.finish();
    }

    /**
     * Opens and immediately abandons independent trailing markers.
     *
     * @return the finalized root-only event stream
     */
    @NotNull
    @Benchmark
    @OperationsPerInvocation(NODE_COUNT)
    public ParseEvents abandonTrailing() {
        final Parser parser = parser();
        final Marker root = parser.open();
        for (int index = 0; index < NODE_COUNT; index++) {
            parser.open().abandon();
        }
        root.complete(ParserEventsBenchmark.rootKind());
        return parser.finish();
    }

    /**
     * Creates one fresh event-mode parser over the retained fixture.
     *
     * @return a new parser
     */
    @NotNull
    private Parser parser() {
        return Parser.create(this.tokens, ParseOptions.tree(), Diagnostics.create());
    }
}
