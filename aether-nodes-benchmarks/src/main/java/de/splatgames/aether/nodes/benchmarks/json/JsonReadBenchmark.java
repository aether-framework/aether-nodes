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

package de.splatgames.aether.nodes.benchmarks.json;

import de.splatgames.aether.nodes.json.Json;
import de.splatgames.aether.nodes.json.JsonLimits;
import de.splatgames.aether.nodes.json.JsonReader;
import de.splatgames.aether.nodes.json.JsonToken;
import de.splatgames.aether.nodes.json.JsonValue;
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
 * Measures tree-building and pull-token reading for deterministic LSP-shaped JSON documents.
 *
 * <p>Each parameter is the exact UTF-16 length of a compact document. The large text member repeats JSON escape
 * sequences while the surrounding shape includes nested objects and arrays representative of an editor notification.
 * Input construction happens once per trial and is excluded from measured time.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@State(Scope.Benchmark)
@BenchmarkMode(Mode.AverageTime)
@OutputTimeUnit(TimeUnit.MILLISECONDS)
@Fork(2)
@Warmup(iterations = 5, time = 1)
@Measurement(iterations = 5, time = 1)
public class JsonReadBenchmark {

    /**
     * Fixed document prefix ending at the start of the escaped editor text.
     */
    @NotNull
    private static final String PREFIX = "{\"jsonrpc\":\"2.0\",\"method\":\"textDocument/didOpen\","
            + "\"params\":{\"textDocument\":{\"uri\":\"file:///workspace/input.aether\","
            + "\"languageId\":\"aether\",\"version\":1,\"text\":\"";

    /**
     * Fixed document suffix containing a nested range array and closing delimiters.
     */
    @NotNull
    private static final String SUFFIX = "\"},\"range\":[{\"start\":{\"line\":0,\"character\":0},"
            + "\"end\":{\"line\":1,\"character\":8}},[true,null,1.25e3]]}}";

    /**
     * Valid escaped source fragment repeated to fill the text member.
     */
    @NotNull
    private static final String TEXT_FRAGMENT = "line\\nbeta\\t\\\"quoted\\\"\\\\path;";

    /**
     * Exact input length selected by the JMH harness.
     */
    @Param({"1024", "102400", "1048576"})
    public int size = 1024;

    /**
     * Complete compact JSON input prepared for the current trial.
     */
    @NotNull
    private String input = "{}";

    /**
     * Creates state for the JMH harness.
     */
    public JsonReadBenchmark() {
        // JMH creates benchmark state through the public no-argument constructor.
    }

    /**
     * Builds one exact-size deterministic input for the current trial.
     *
     * @throws IllegalArgumentException if {@link #size} cannot contain the fixed document shape
     */
    @Setup(Level.Trial)
    public void setUp() {
        this.input = buildInput(this.size);
    }

    /**
     * Parses the prepared document into the immutable JSON value model.
     *
     * @return the parsed root object
     * @throws de.splatgames.aether.nodes.json.JsonSyntaxException if benchmark input construction is defective
     */
    @NotNull
    @Benchmark
    public JsonValue tree() {
        return Json.read(this.input).valueOrThrow();
    }

    /**
     * Pulls every token, including the terminal end token, without building a tree.
     *
     * @return the deterministic token count
     * @throws IllegalStateException if benchmark input construction is defective
     */
    @Benchmark
    public int pull() {
        final JsonReader reader = JsonReader.of(this.input, JsonLimits.defaults());
        int count = 0;
        while (true) {
            final JsonToken token = reader.next();
            count++;
            if (token == JsonToken.END) {
                return count;
            }
            if (token == JsonToken.ERROR) {
                throw new IllegalStateException("invalid benchmark input: " + reader.error());
            }
        }
    }

    /**
     * Builds a compact document with exactly the requested UTF-16 length.
     *
     * @param targetSize the requested positive document length
     * @return the exact-size valid JSON document
     * @throws IllegalArgumentException if the requested size is too small for the fixed shape
     */
    @NotNull
    private static String buildInput(final int targetSize) {
        final int fixedLength = PREFIX.length() + SUFFIX.length();
        if (targetSize < fixedLength) {
            throw new IllegalArgumentException(
                    "size must be at least " + fixedLength + ": " + targetSize);
        }
        final StringBuilder result = new StringBuilder(targetSize).append(PREFIX);
        while (result.length() + TEXT_FRAGMENT.length() + SUFFIX.length() <= targetSize) {
            result.append(TEXT_FRAGMENT);
        }
        result.append("x".repeat(targetSize - result.length() - SUFFIX.length()));
        return result.append(SUFFIX).toString();
    }
}
