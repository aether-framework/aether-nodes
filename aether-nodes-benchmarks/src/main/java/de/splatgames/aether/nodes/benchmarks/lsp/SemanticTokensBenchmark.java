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
package de.splatgames.aether.nodes.benchmarks.lsp;

import de.splatgames.aether.nodes.ide.highlight.HighlightKind;
import de.splatgames.aether.nodes.ide.highlight.HighlightLegend;
import de.splatgames.aether.nodes.ide.highlight.HighlightToken;
import de.splatgames.aether.nodes.lsp.convert.SemanticTokensEncoder;
import de.splatgames.aether.nodes.source.text.SourceText;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.openjdk.jmh.annotations.Benchmark;
import org.openjdk.jmh.annotations.BenchmarkMode;
import org.openjdk.jmh.annotations.Fork;
import org.openjdk.jmh.annotations.Level;
import org.openjdk.jmh.annotations.Measurement;
import org.openjdk.jmh.annotations.Mode;
import org.openjdk.jmh.annotations.Param;
import org.openjdk.jmh.annotations.Scope;
import org.openjdk.jmh.annotations.Setup;
import org.openjdk.jmh.annotations.State;
import org.openjdk.jmh.annotations.Warmup;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/**
 * Measures relative semantic-token encoding with five percent multiline comment tokens.
 *
 * <p>Every twentieth token spans two one-code-unit lines and therefore emits two protocol pieces. Other tokens emit one
 * piece and are separated by an unhighlighted space. Setup constructs the text and normalized token list outside the
 * measured invocation.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@State(Scope.Benchmark)
@BenchmarkMode(Mode.AverageTime)
@Fork(2)
@Warmup(iterations = 5, time = 1)
@Measurement(iterations = 5, time = 1)
public class SemanticTokensBenchmark {

    /**
     * Shared standard highlight legend.
     */
    @NotNull
    private static final HighlightLegend LEGEND = HighlightLegend.standard();

    /**
     * Number of normalized input tokens.
     */
    @Param({"10000", "100000"})
    public int tokenCount = 10_000;

    /**
     * Trial-local source text.
     */
    @Nullable
    private SourceText text;

    /**
     * Trial-local normalized tokens.
     */
    @Nullable
    private List<HighlightToken> tokens;

    /**
     * Creates benchmark state for JMH.
     */
    public SemanticTokensBenchmark() {
        // JMH creates state through the public no-argument constructor.
    }

    /**
     * Builds the deterministic text and token sequence.
     *
     * @throws IllegalArgumentException if {@link #tokenCount} is not positive
     */
    @Setup(Level.Trial)
    public void setUp() {
        if (this.tokenCount <= 0) {
            throw new IllegalArgumentException("tokenCount must be positive: " + this.tokenCount);
        }
        final StringBuilder source = new StringBuilder(this.tokenCount * 2 + this.tokenCount / 10);
        final List<HighlightToken> built = new ArrayList<>(this.tokenCount);
        for (int index = 0; index < this.tokenCount; index++) {
            final int start = source.length();
            if (index % 20 == 0) {
                source.append("a\nb ");
                built.add(new HighlightToken(start, start + 3, HighlightKind.COMMENT, 0));
            } else {
                source.append("x ");
                built.add(new HighlightToken(start, start + 1, HighlightKind.VARIABLE, 0));
            }
        }
        this.text = SourceText.of("semantic-token-benchmark", source.toString());
        this.tokens = List.copyOf(built);
    }

    /**
     * Encodes the complete normalized trial token list.
     *
     * @return newly allocated relative semantic-token data
     * @throws NullPointerException if called before setup
     */
    @Benchmark
    public int @NotNull [] encode() {
        return SemanticTokensEncoder.encode(
                Objects.requireNonNull(this.tokens, "benchmark is not set up"),
                Objects.requireNonNull(this.text, "benchmark is not set up"),
                LEGEND);
    }

    /**
     * Returns the exact emitted piece count of the configured trial shape.
     *
     * @return input tokens plus one extra piece for every twentieth token
     */
    public int expectedPieces() {
        return this.tokenCount + (this.tokenCount + 19) / 20;
    }
}
