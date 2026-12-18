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
import de.splatgames.aether.nodes.syntax.TriviaPolicy;
import de.splatgames.aether.nodes.syntax.green.GreenCache;
import de.splatgames.aether.nodes.syntax.green.GreenTreeSink;
import org.jetbrains.annotations.Contract;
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

import java.util.concurrent.TimeUnit;

/**
 * Measures replay of parser events into a lossless green tree under trivia and cache policies.
 *
 * <p>Tokenization and event construction are prepared outside the measurement. The one-mebibyte input is replayed with
 * same-line or all-leading trivia and with a fresh, warmed shared, or newly bounded cache. The bounded mode creates a
 * 16-entry cache for every invocation. State is confined to one benchmark thread, and the benchmark uses one thread.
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
public class GreenTreeSinkBenchmark {

    /**
     * Requested lower bound for generated source characters.
     */
    @Param({"1048576"})
    public int sourceChars;

    /**
     * Trivia policy name: {@code SAME_LINE} or {@code ALL_LEADING}.
     */
    @NotNull
    @Param({"SAME_LINE", "ALL_LEADING"})
    public String policy = "";

    /**
     * Cache mode name: {@code FRESH}, {@code SHARED} or {@code BOUNDED}.
     */
    @NotNull
    @Param({"FRESH", "SHARED", "BOUNDED"})
    public String cache = "";

    /**
     * Prepared immutable token buffer.
     */
    @NotNull
    private TokenBuffer tokens = ConfigSyntax.tokenize("");

    /**
     * Prepared immutable parser event stream.
     */
    @NotNull
    private ParseEvents events = ConfigSyntax.parse(this.tokens);

    /**
     * Builder carrying the selected trivia policy and optional shared cache.
     */
    @NotNull
    private GreenTreeSink.Builder builder = GreenTreeSink.builder(this.tokens);

    /**
     * Whether each measured build installs a new bounded cache.
     */
    private boolean bounded;

    /**
     * Creates state for the JMH harness.
     */
    public GreenTreeSinkBenchmark() {
        // JMH creates benchmark state through the public no-argument constructor.
    }

    /**
     * Tokenizes and parses the source, then configures and optionally warms the selected sink builder.
     *
     * @throws IllegalArgumentException if {@link #policy} or {@link #cache} is unknown
     */
    @Setup(Level.Trial)
    public void setUp() {
        this.tokens = ConfigSyntax.tokenize(BenchmarkInputs.config(this.sourceChars));
        this.events = ConfigSyntax.parse(this.tokens);
        final TriviaPolicy selectedPolicy = switch (this.policy) {
            case "SAME_LINE" -> TriviaPolicy.sameLine();
            case "ALL_LEADING" -> TriviaPolicy.allLeading();
            default -> throw new IllegalArgumentException("unknown policy: " + this.policy);
        };
        this.builder = GreenTreeSink.builder(this.tokens).triviaPolicy(selectedPolicy);
        this.bounded = false;
        switch (this.cache) {
            case "FRESH" -> {
                // A builder with no configured cache creates a fresh cache for each sink.
            }
            case "SHARED" -> {
                final GreenCache shared = GreenCache.create();
                this.builder.cache(shared);
                this.events.replay(this.builder.build());
            }
            case "BOUNDED" -> this.bounded = true;
            default -> throw new IllegalArgumentException("unknown cache: " + this.cache);
        }
    }

    /**
     * Replays the prepared event stream with the selected cache and trivia policy.
     *
     * @return the newly built attached syntax tree
     */
    @NotNull
    @Benchmark
    public SyntaxTree build() {
        if (this.bounded) {
            return this.events.replay(this.builder.cache(GreenCache.withMaxEntries(16)).build());
        }
        return this.events.replay(this.builder.build());
    }

    /**
     * Reports whether the selected cache mode installs a new bounded cache for each build.
     *
     * @return whether the selected cache mode is bounded
     */
    @Contract(pure = true)
    boolean bounded() {
        return this.bounded;
    }
}
