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

import de.splatgames.aether.nodes.ide.LanguageFeatures;
import de.splatgames.aether.nodes.ide.ParsedFile;
import de.splatgames.aether.nodes.ide.completion.CompletionItem;
import de.splatgames.aether.nodes.ide.completion.CompletionKind;
import de.splatgames.aether.nodes.ide.completion.CompletionList;
import de.splatgames.aether.nodes.json.Json;
import de.splatgames.aether.nodes.json.JsonValue;
import de.splatgames.aether.nodes.lsp.LanguageServer;
import de.splatgames.aether.nodes.lsp.protocol.LspPosition;
import de.splatgames.aether.nodes.lsp.protocol.completion.LspCompletionList;
import de.splatgames.aether.nodes.lsp.protocol.document.LspTextDocumentIdentifier;
import de.splatgames.aether.nodes.lsp.protocol.document.LspTextDocumentPositionParams;
import de.splatgames.aether.nodes.lsp.testing.ClientCapabilityPresets;
import de.splatgames.aether.nodes.lsp.testing.LspTestClient;
import de.splatgames.aether.nodes.source.text.TextRange;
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

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.TimeUnit;

/**
 * Measures how long a completion list takes from the provider to the client.
 *
 * <p>The document is tiny and the provider returns a list made in advance, so that the conversion to protocol values
 * and JSON remains. Every item has an edit, a detail and resolve data, as in a real answer.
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
public class CompletionEncodingBenchmark {

    /**
     * Stable benchmark document URI.
     */
    private static final String URI = "file:///benchmark.tiny";

    /**
     * Parameters of every request.
     */
    @NotNull
    private static final JsonValue PARAMS = LspTextDocumentPositionParams.CODEC.encode(
            new LspTextDocumentPositionParams(new LspTextDocumentIdentifier(URI), new LspPosition(0, 3)));

    /**
     * Number of items in every answer, at most the default bound of the host.
     */
    @Param({"500"})
    public int items = 500;

    /**
     * Trial-local in-memory client and server session.
     */
    @Nullable
    private LspTestClient client;

    /**
     * Answer of the server as a protocol value.
     */
    @Nullable
    private LspCompletionList answer;

    /**
     * Creates benchmark state for JMH.
     */
    public CompletionEncodingBenchmark() {
        // JMH creates state through the public no-argument constructor.
    }

    /**
     * Starts one server, opens the document and keeps one answer.
     */
    @Setup(Level.Trial)
    public void setUp() {
        final List<CompletionItem> proposals = new ArrayList<>(this.items);
        for (int index = 0; index < this.items; index++) {
            proposals.add(CompletionItem.of("option" + index, CompletionKind.PROPERTY)
                    .withDetail("int").withData("option" + index));
        }
        final CompletionList list = CompletionList.of(TextRange.of(0, 6), proposals);
        final LanguageFeatures features = LanguageFeatures.builder("tiny")
                .fileExtensions("tiny")
                .syntax((text, sources, unit, diagnostics, cancellation) ->
                        new ParsedFile(text, DidChangeBenchmark.LANGUAGE.parse(unit, diagnostics, cancellation)))
                .completion((context, offset, trigger) -> list)
                .build();
        final LspTestClient started = LspTestClient.start(LanguageServer.builder(features));
        try {
            started.initialize(ClientCapabilityPresets.vscodeLike());
            started.open(URI, "tiny", "option");
            this.client = started;
            this.answer = LspCompletionList.CODEC.decode(this.request());
        } catch (final RuntimeException | Error failure) {
            started.close();
            throw failure;
        }
    }

    /**
     * Closes the session after one trial.
     */
    @TearDown(Level.Trial)
    public void tearDown() {
        final LspTestClient open = this.client;
        if (open != null) {
            open.close();
        }
        this.client = null;
        this.answer = null;
    }

    /**
     * Encodes one answer to JSON text.
     *
     * @return the JSON text
     */
    @NotNull
    @Benchmark
    public String encode() {
        return Json.write(LspCompletionList.CODEC.encode(
                Objects.requireNonNull(this.answer, "benchmark is not set up")));
    }

    /**
     * Sends one request and reads its answer, which includes parsing the JSON text in the client.
     *
     * @return the answer
     */
    @NotNull
    @Benchmark
    public JsonValue request() {
        return Objects.requireNonNull(this.client, "benchmark is not set up")
                .request("textDocument/completion", PARAMS);
    }
}
