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

import de.splatgames.aether.nodes.benchmarks.ide.HighlightBenchmark;
import de.splatgames.aether.nodes.benchmarks.ide.InlayHintBenchmark;
import de.splatgames.aether.nodes.ide.LanguageFeatures;
import de.splatgames.aether.nodes.json.Json;
import de.splatgames.aether.nodes.json.JsonObject;
import de.splatgames.aether.nodes.json.JsonValue;
import de.splatgames.aether.nodes.json.codec.JsonCodec;
import de.splatgames.aether.nodes.json.codec.JsonCodecs;
import de.splatgames.aether.nodes.lsp.LanguageServer;
import de.splatgames.aether.nodes.lsp.protocol.hint.LspInlayHint;
import de.splatgames.aether.nodes.lsp.testing.ClientCapabilityPresets;
import de.splatgames.aether.nodes.lsp.testing.LspTestClient;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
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
import org.openjdk.jmh.annotations.TearDown;
import org.openjdk.jmh.annotations.Warmup;

import java.util.List;
import java.util.Objects;
import java.util.concurrent.TimeUnit;

/**
 * Measures the hints of a whole file on their way to the client.
 *
 * <p>Two hints with data stand in every line, so 5,000 lines have as many as one answer can hold. {@link #hints()} is
 * the whole time that a user waits, without the pipe between editor and server; the target is 50 milliseconds. The
 * result is recorded and does not fail a build.
 *
 * @author Erik Pförtner
 * @since 0.2.0
 */
@State(Scope.Benchmark)
@BenchmarkMode(Mode.AverageTime)
@OutputTimeUnit(TimeUnit.MILLISECONDS)
@Fork(2)
@Warmup(iterations = 5, time = 1)
@Measurement(iterations = 5, time = 1)
public class InlayHintEncodingBenchmark {

    /**
     * Uri of the measured document.
     */
    @NotNull
    private static final String URI = "file:///inlay-hint-benchmark.nodes";

    /**
     * Codec of the answer.
     */
    @NotNull
    private static final JsonCodec<List<LspInlayHint>> HINTS = JsonCodecs.listOf(LspInlayHint.CODEC);

    /**
     * Number of lines; each has two hints.
     */
    @Param({"2500", "5000"})
    public int lines;

    /**
     * Client of an in-memory server.
     */
    @Nullable
    private LspTestClient client;

    /**
     * Decoded hints of one answer.
     */
    @Nullable
    private List<LspInlayHint> decoded;

    /**
     * Creates state for the JMH harness.
     */
    public InlayHintEncodingBenchmark() {
        // JMH creates benchmark state through the public no-argument constructor.
    }

    /**
     * Starts the server, opens the document and asks once.
     */
    @Setup(Level.Trial)
    public void setUp() {
        final LanguageFeatures features = LanguageFeatures.builder("inlay-hint-benchmark")
                .syntax(HighlightBenchmark.SYNTAX)
                .inlayHints(new InlayHintBenchmark.WordHints())
                .build();
        final LspTestClient started = LspTestClient.start(LanguageServer.builder(features));
        this.client = started;
        started.initialize(ClientCapabilityPresets.vscodeLike());
        started.open(URI, "inlay-hint-benchmark", InlayHintBenchmark.LINE.repeat(this.lines));
        this.decoded = HINTS.decode(this.hints());
    }

    /**
     * Closes the session after one trial.
     */
    @TearDown(Level.Trial)
    public void tearDown() {
        final LspTestClient current = this.client;
        if (current != null) {
            current.close();
        }
        this.client = null;
        this.decoded = null;
    }

    /**
     * Asks for the hints of the whole document and waits for the parsed answer.
     *
     * @return the hints
     */
    @NotNull
    @Benchmark
    public JsonValue hints() {
        return Objects.requireNonNull(this.client, "benchmark is not set up").request("textDocument/inlayHint",
                JsonObject.builder()
                        .put("textDocument", JsonObject.builder().put("uri", URI).build())
                        .put("range", JsonObject.builder()
                                .put("start", JsonObject.builder().put("line", 0).put("character", 0).build())
                                .put("end", JsonObject.builder().put("line", this.lines).put("character", 0).build())
                                .build())
                        .build());
    }

    /**
     * Encodes the hints and writes them as JSON text.
     *
     * @return the JSON text
     */
    @NotNull
    @Benchmark
    public String encode() {
        return Json.write(HINTS.encode(Objects.requireNonNull(this.decoded, "benchmark is not set up")));
    }
}
