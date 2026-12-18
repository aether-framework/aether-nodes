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

import de.splatgames.aether.nodes.json.JsonObject;
import de.splatgames.aether.nodes.json.JsonString;
import de.splatgames.aether.nodes.json.JsonValue;
import de.splatgames.aether.nodes.json.rpc.endpoint.JsonRpcEndpoint;
import de.splatgames.aether.nodes.json.rpc.endpoint.OutgoingRequest;
import de.splatgames.aether.nodes.json.rpc.endpoint.RpcWork;
import de.splatgames.aether.nodes.json.rpc.transport.InMemoryTransport;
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
 * Measures complete in-memory JSON-RPC request round trips at one and eight calls per invocation.
 *
 * <p>A trial owns paired endpoints and a compact object containing one thousand ASCII text characters. The server
 * echoes the immutable parameter value. Request creation, JSON serialization, transport queues, dispatch, response
 * serialization, and future completion all remain inside measured time.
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
public class RpcRoundTripBenchmark {

    /**
     * Creates benchmark state populated by {@link #setUp()}.
     */
    public RpcRoundTripBenchmark() {
    }

    /**
     * Number of requests issued before waiting for their results.
     */
    @Param({"1", "8"})
    public int concurrency = 1;

    /**
     * Echo server owned by the current trial.
     */
    @Nullable
    private JsonRpcEndpoint server;

    /**
     * Requesting endpoint owned by the current trial.
     */
    @Nullable
    private JsonRpcEndpoint client;

    /**
     * Immutable parameter object of approximately one kilobyte.
     */
    @NotNull
    private JsonValue params = JsonObject.empty();

    /**
     * Creates and starts paired echo endpoints plus the fixed payload.
     */
    @Setup(Level.Trial)
    public void setUp() {
        final InMemoryTransport.Pair pair = InMemoryTransport.pair();
        this.server = JsonRpcEndpoint.builder(pair.left())
                .onRequest("echo", request -> RpcWork.result(request.params()))
                .build();
        this.client = JsonRpcEndpoint.builder(pair.right()).build();
        this.params = JsonObject.builder().put("text", new JsonString("x".repeat(1_000))).build();
        this.server.start();
        this.client.start();
    }

    /**
     * Issues the configured request group and waits for every result.
     *
     * @return the final echoed parameter value
     * @throws Exception if an endpoint result fails or exceeds the ten-second benchmark safety bound
     */
    @Benchmark
    @NotNull
    public JsonValue roundTrip() throws Exception {
        final JsonRpcEndpoint currentClient = Objects.requireNonNull(this.client, "client");
        final OutgoingRequest[] calls = new OutgoingRequest[this.concurrency];
        for (int index = 0; index < calls.length; index++) {
            calls[index] = currentClient.request("echo", this.params);
        }
        final JsonValue[] results = new JsonValue[calls.length];
        for (int index = 0; index < calls.length; index++) {
            results[index] = calls[index].result().get(10, TimeUnit.SECONDS);
        }
        return Objects.requireNonNull(results[results.length - 1], "last result");
    }

    /**
     * Closes both endpoints after the trial.
     */
    @TearDown(Level.Trial)
    public void tearDown() {
        if (this.client != null) {
            this.client.close();
        }
        if (this.server != null) {
            this.server.close();
        }
    }

    /**
     * Returns the prepared payload for the smoke test.
     *
     * @return the current immutable parameter object
     */
    @NotNull
    JsonValue params() {
        return this.params;
    }
}
