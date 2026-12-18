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

package de.splatgames.aether.nodes.benchmarks.lex;

import de.splatgames.aether.nodes.kind.EnumKinds;
import de.splatgames.aether.nodes.kind.KindDeclaration;
import de.splatgames.aether.nodes.kind.KindSpec;
import de.splatgames.aether.nodes.lex.Token;
import de.splatgames.aether.nodes.lex.TokenBuffer;
import de.splatgames.aether.nodes.source.SourceUnit;
import de.splatgames.aether.nodes.source.text.SourceText;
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
 * Measures token offset lookup, allocating token views and derived-flag construction.
 *
 * <p>The prepared buffer contains 100,000 one-code-unit tokens alternating significant identifiers and whitespace
 * trivia. Offset lookups use a deterministic pseudo-random sequence so every invocation performs identical work without
 * measuring a random-number generator.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see TokenBuffer
 */
@State(Scope.Benchmark)
@BenchmarkMode(Mode.Throughput)
@Fork(2)
@Warmup(iterations = 5, time = 1)
@Measurement(iterations = 5, time = 1)
public class TokenBufferBenchmark {

    /**
     * Number of real tokens in the prepared buffer.
     */
    private static final int TOKENS = 100_000;

    /**
     * Number of offset lookups in one benchmark invocation.
     */
    private static final int OFFSETS = 1_024;

    /**
     * Captured source unit reused by rebuild measurements.
     */
    @NotNull
    private SourceUnit unit = SourceUnit.standalone(SourceText.of("uninitialized.lex", ""));

    /**
     * Immutable prepared token buffer.
     */
    @NotNull
    private TokenBuffer buffer = TokenBuffer.builder(this.unit, BenchmarkKind.KINDS.vocabulary()).build(0);

    /**
     * Deterministic offsets spread over the prepared text.
     */
    @NotNull
    private int[] offsets = new int[0];

    /**
     * Creates state for the JMH harness.
     */
    public TokenBufferBenchmark() {
        // JMH creates benchmark state through the public no-argument constructor.
    }

    /**
     * Builds deterministic source text, tokens and lookup offsets once per trial.
     */
    @Setup(Level.Trial)
    public void setUp() {
        final StringBuilder text = new StringBuilder(TOKENS);
        for (int index = 0; index < TOKENS; index++) {
            text.append((index & 1) == 0 ? 'x' : ' ');
        }
        this.unit = SourceUnit.standalone(SourceText.of("tokens.lex", text.toString()));
        this.buffer = build();
        this.offsets = new int[OFFSETS];
        int value = 17;
        for (int index = 0; index < OFFSETS; index++) {
            value = value * 1_103_515_245 + 12_345;
            this.offsets[index] = Math.floorMod(value, TOKENS + 1);
        }
    }

    /**
     * Finds deterministic random offsets through logarithmic upper-bound search.
     *
     * @return the checksum of resolved token indices
     */
    @Benchmark
    @OperationsPerInvocation(OFFSETS)
    public long indexAt() {
        long result = 0L;
        for (final int offset : this.offsets) {
            result += this.buffer.indexAt(offset);
        }
        return result;
    }

    /**
     * Iterates allocating token record views through {@link TokenBuffer#asList()}.
     *
     * @return the checksum of kind ids
     */
    @Benchmark
    @OperationsPerInvocation(TOKENS)
    public long asListIteration() {
        long result = 0L;
        for (final Token token : this.buffer.asList()) {
            result += token.kind().id();
        }
        return result;
    }

    /**
     * Iterates primitive kind ids directly by token index.
     *
     * @return the checksum of kind ids
     */
    @Benchmark
    @OperationsPerInvocation(TOKENS)
    public long indexedAccess() {
        long result = 0L;
        for (int index = 0; index < this.buffer.size(); index++) {
            result += this.buffer.kindId(index);
        }
        return result;
    }

    /**
     * Rebuilds all token arrays and derived flags from the prepared source.
     *
     * @return the completed immutable buffer
     */
    @NotNull
    @Benchmark
    @OperationsPerInvocation(TOKENS)
    public TokenBuffer buildDerivedFlags() {
        return build();
    }

    /**
     * Resolves prepared offsets through a literal linear upper-bound scan for the smoke-test oracle.
     *
     * @return the checksum of linearly resolved indices
     */
    long linearIndexAt() {
        long result = 0L;
        for (final int offset : this.offsets) {
            int found = 0;
            for (int index = 0; index < this.buffer.size(); index++) {
                if (this.buffer.start(index) <= offset) {
                    found = index;
                }
            }
            result += found;
        }
        return result;
    }

    /**
     * Builds one complete token buffer over the retained source unit.
     *
     * @return the immutable buffer containing {@value #TOKENS} real tokens and EOF
     */
    @NotNull
    private TokenBuffer build() {
        final TokenBuffer.Builder builder = TokenBuffer.builder(this.unit, BenchmarkKind.KINDS.vocabulary());
        for (int index = 0; index < TOKENS; index++) {
            final BenchmarkKind declaration = (index & 1) == 0
                    ? BenchmarkKind.IDENT : BenchmarkKind.WHITESPACE;
            builder.add(BenchmarkKind.KINDS.kind(declaration), index, 0);
        }
        return builder.build(TOKENS);
    }

    /**
     * Declares the minimal complete vocabulary used by the benchmark.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @SuppressWarnings("ImmutableEnumChecker")
    private enum BenchmarkKind implements KindDeclaration {

        /**
         * Significant identifier token.
         */
        IDENT(KindSpec.token()),

        /**
         * Whitespace trivia token.
         */
        WHITESPACE(KindSpec.trivia()),

        /**
         * Required error token.
         */
        ERROR_TOKEN(KindSpec.errorToken()),

        /**
         * Required EOF token.
         */
        EOF(KindSpec.eof()),

        /**
         * Ordinary root node.
         */
        ROOT(KindSpec.node()),

        /**
         * Required error node.
         */
        ERROR_NODE(KindSpec.errorNode());

        /**
         * Enum-to-kind mapping and vocabulary.
         */
        private static final EnumKinds<BenchmarkKind> KINDS = EnumKinds.of(BenchmarkKind.class);

        /**
         * Immutable kind properties copied during registration.
         */
        @NotNull
        private final KindSpec spec;

        /**
         * Creates one declaration.
         *
         * @param spec the immutable properties
         */
        BenchmarkKind(@NotNull final KindSpec spec) {
            this.spec = spec;
        }

        /**
         * Returns the immutable declaration properties.
         *
         * @return the specification copied into the registry
         */
        @NotNull
        @Override
        public KindSpec spec() {
            return this.spec;
        }
    }
}
