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

import de.splatgames.aether.nodes.kind.SyntaxKind;
import de.splatgames.aether.nodes.lex.TokenInput;
import de.splatgames.aether.nodes.parse.NodeFactory;
import de.splatgames.aether.nodes.parse.ParseEvents;
import de.splatgames.aether.nodes.parse.SyntaxSink;
import de.splatgames.aether.nodes.parse.TreeMode;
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

import java.util.List;

/**
 * Measures replay into a minimal counting sink, a record-tree building sink and the deterministic dump sink.
 *
 * <p>The immutable event stream is prepared once from the same one-mebibyte configuration input as
 * {@link ParserEventsBenchmark}, keeping parser construction out of each replay measurement.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@State(Scope.Benchmark)
@BenchmarkMode(Mode.Throughput)
@Fork(2)
@Warmup(iterations = 5, time = 1)
@Measurement(iterations = 5, time = 1)
public class ReplayBenchmark {

    /**
     * Prepared immutable event stream replayed by every benchmark method.
     */
    @NotNull
    private ParseEvents events = ParserEventsBenchmark.parse(ParserEventsBenchmark.emptyTokens(), TreeMode.EVENTS);

    /**
     * Creates state for the JMH harness.
     */
    public ReplayBenchmark() {
        // JMH creates benchmark state through the public no-argument constructor.
    }

    /**
     * Builds the shared one-mebibyte event stream once per trial.
     */
    @Setup(Level.Trial)
    public void setUp() {
        final ParserEventsBenchmark parser = new ParserEventsBenchmark();
        parser.setUp();
        this.events = parser.parseEvents();
    }

    /**
     * Replays all events into a sink that counts significant token callbacks.
     *
     * @return the number of token callbacks including EOF
     */
    @Benchmark
    @OperationsPerInvocation(ParserEventsBenchmark.SOURCE_LENGTH)
    public int replayCounting() {
        return this.events.replay(new CountingSink());
    }

    /**
     * Replays all events through the generic stack-based record-tree builder.
     *
     * @return the number of built token and node values
     */
    @Benchmark
    @OperationsPerInvocation(ParserEventsBenchmark.SOURCE_LENGTH)
    public int replayBuilding() {
        return this.events.replay(SyntaxSink.building(this.events.tokens(), new CountingFactory()));
    }

    /**
     * Replays all events into the deterministic text dump sink.
     *
     * @return the complete parser event dump
     */
    @NotNull
    @Benchmark
    @OperationsPerInvocation(ParserEventsBenchmark.SOURCE_LENGTH)
    public String dump() {
        return this.events.dump();
    }

    /**
     * Returns the prepared events for package-local smoke tests.
     *
     * @return the immutable prepared event stream
     */
    @NotNull
    ParseEvents events() {
        return this.events;
    }

    /**
     * Counts token callbacks and ignores structural callbacks.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class CountingSink implements SyntaxSink<Integer> {

        /**
         * Number of token callbacks observed.
         */
        private int tokens;

        /**
         * Creates an empty callback counter.
         */
        private CountingSink() {
        }

        /**
         * Accepts a node start.
         *
         * @param kind the started node kind
         */
        @Override
        public void startNode(@NotNull final SyntaxKind kind) {
        }

        /**
         * Counts one token callback.
         *
         * @param kind the recorded token kind
         * @param firstIndex the first raw token index
         * @param count the represented raw-token count
         */
        @Override
        public void token(@NotNull final SyntaxKind kind, final int firstIndex, final int count) {
            this.tokens++;
        }

        /**
         * Accepts one node finish.
         */
        @Override
        public void finishNode() {
        }

        /**
         * Returns the token callback count.
         *
         * @return the number of token callbacks
         */
        @NotNull
        @Override
        public Integer finish() {
            return this.tokens;
        }
    }

    /**
     * Maps each token to one and each node to one plus its child counts.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class CountingFactory implements NodeFactory<Integer> {

        /**
         * Creates a stateless counting factory.
         */
        private CountingFactory() {
        }

        /**
         * Maps one token callback to one.
         *
         * @param tokens the complete token input
         * @param kind the recorded token kind
         * @param firstIndex the first raw token index
         * @param count the represented raw-token count
         * @return one
         */
        @NotNull
        @Override
        public Integer token(@NotNull final TokenInput tokens, @NotNull final SyntaxKind kind,
                             final int firstIndex, final int count) {
            return 1;
        }

        /**
         * Adds one node to the counts of all direct children.
         *
         * @param kind the completed node kind
         * @param children immutable direct child counts
         * @param start the inclusive node start offset
         * @param end the exclusive node end offset
         * @return one plus all direct child counts
         */
        @NotNull
        @Override
        public Integer node(@NotNull final SyntaxKind kind, @NotNull final List<Integer> children,
                            final int start, final int end) {
            int result = 1;
            for (final int child : children) {
                result += child;
            }
            return result;
        }
    }
}
