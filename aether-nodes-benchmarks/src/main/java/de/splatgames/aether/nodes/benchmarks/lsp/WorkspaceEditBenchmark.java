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
import de.splatgames.aether.nodes.benchmarks.ide.RenameBenchmark;
import de.splatgames.aether.nodes.ide.LanguageFeatures;
import de.splatgames.aether.nodes.json.Json;
import de.splatgames.aether.nodes.json.JsonObject;
import de.splatgames.aether.nodes.json.JsonValue;
import de.splatgames.aether.nodes.lsp.LanguageServer;
import de.splatgames.aether.nodes.lsp.protocol.action.LspWorkspaceEdit;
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

import java.util.Objects;
import java.util.concurrent.TimeUnit;

/**
 * Measures large workspace edits on their way to the client.
 *
 * <p>A name is used once in every line of one document. {@link #rename()} is the whole time that a user waits, without
 * the pipe between editor and server; the target is 50 milliseconds at 5,000 lines. The result is recorded and does not
 * fail a build.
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
public class WorkspaceEditBenchmark {

    /**
     * Uri of the measured document.
     */
    @NotNull
    private static final String URI = "file:///rename-benchmark.nodes";

    /**
     * Number of lines and of replacements.
     */
    @Param({"5000", "10000"})
    public int lines;

    /**
     * Client of an in-memory server.
     */
    @Nullable
    private LspTestClient client;

    /**
     * Decoded edit of one rename.
     */
    @Nullable
    private LspWorkspaceEdit edit;

    /**
     * Creates state for the JMH harness.
     */
    public WorkspaceEditBenchmark() {
        // JMH creates benchmark state through the public no-argument constructor.
    }

    /**
     * Starts the server, opens the document and renames once.
     */
    @Setup(Level.Trial)
    public void setUp() {
        final LanguageFeatures features = LanguageFeatures.builder("rename-benchmark")
                .syntax(HighlightBenchmark.SYNTAX)
                .rename(new RenameBenchmark.NameRename())
                .build();
        final LspTestClient started = LspTestClient.start(LanguageServer.builder(features));
        this.client = started;
        started.initialize(ClientCapabilityPresets.vscodeLike());
        started.open(URI, "rename-benchmark", "alpha target gamma delta\n".repeat(this.lines));
        this.edit = LspWorkspaceEdit.CODEC.decode(this.rename());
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
        this.edit = null;
    }

    /**
     * Sends a rename and waits for its parsed answer.
     *
     * @return the workspace edit
     */
    @NotNull
    @Benchmark
    public JsonValue rename() {
        return Objects.requireNonNull(this.client, "benchmark is not set up").request("textDocument/rename",
                JsonObject.builder()
                        .put("textDocument", JsonObject.builder().put("uri", URI).build())
                        .put("position", JsonObject.builder().put("line", 0).put("character", 6).build())
                        .put("newName", "renamed")
                        .build());
    }

    /**
     * Encodes the edit and writes it as JSON text.
     *
     * @return the JSON text
     */
    @NotNull
    @Benchmark
    public String encode() {
        return Json.write(LspWorkspaceEdit.CODEC.encode(
                Objects.requireNonNull(this.edit, "benchmark is not set up")));
    }
}
