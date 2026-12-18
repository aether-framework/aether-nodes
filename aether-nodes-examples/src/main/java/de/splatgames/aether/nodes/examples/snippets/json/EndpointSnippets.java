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

package de.splatgames.aether.nodes.examples.snippets.json;

import de.splatgames.aether.nodes.json.Json;
import de.splatgames.aether.nodes.json.JsonString;
import de.splatgames.aether.nodes.json.JsonValue;
import de.splatgames.aether.nodes.json.codec.JsonCodecs;
import de.splatgames.aether.nodes.json.rpc.RpcError;
import de.splatgames.aether.nodes.json.rpc.RpcResponse;
import de.splatgames.aether.nodes.json.rpc.endpoint.JsonRpcEndpoint;
import de.splatgames.aether.nodes.json.rpc.endpoint.OutgoingRequest;
import de.splatgames.aether.nodes.json.rpc.endpoint.RpcWork;
import de.splatgames.aether.nodes.json.rpc.transport.InMemoryTransport;
import org.jetbrains.annotations.NotNull;

import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

/**
 * Supplies complete JSON-RPC endpoint round-trip and cancellation examples.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class EndpointSnippets {

    /**
     * Prevents construction of the snippet container.
     */
    private EndpointSnippets() {
    }

    /**
     * Runs one typed greeting round trip over paired in-memory endpoints.
     *
     * @return the compact JSON string result
     * @throws InterruptedException if waiting for the result is interrupted
     * @throws ExecutionException if endpoint processing fails
     * @throws TimeoutException if the bounded result wait expires
     */
    @NotNull
    public static String endpointRoundTrip() throws InterruptedException, ExecutionException, TimeoutException {
        // @formatter:off
        // @start region="endpointRoundTrip"
        final InMemoryTransport.Pair pair = InMemoryTransport.pair();
        try (JsonRpcEndpoint server = JsonRpcEndpoint.builder(pair.left())
                .onRequest("greet", request -> {
                    final List<String> names = request.params(JsonCodecs.listOf(JsonCodecs.STRING));
                    return RpcWork.result(new JsonString("hello " + String.join(" and ", names)));
                })
                .build();
             JsonRpcEndpoint client = JsonRpcEndpoint.builder(pair.right()).build()) {
            server.start();
            client.start();
            final JsonValue params = JsonCodecs.listOf(JsonCodecs.STRING).encode(List.of("Ada", "Grace"));
            final JsonValue greeting = client.request("greet", params).result().get(5, TimeUnit.SECONDS);
            return Json.write(greeting);
        }
        // @end
        // @formatter:on
    }

    /**
     * Cancels one running request and retains the peer's final cancellation response.
     *
     * @return the local cancellation state and peer error code
     * @throws InterruptedException if a bounded latch or future wait is interrupted
     * @throws ExecutionException if waiting for the final response fails
     * @throws TimeoutException if a bounded wait expires
     */
    @NotNull
    public static String cancelOutgoing() throws InterruptedException, ExecutionException, TimeoutException {
        // @formatter:off
        // @start region="cancelOutgoing"
        final CountDownLatch started = new CountDownLatch(1);
        final InMemoryTransport.Pair pair = InMemoryTransport.pair();
        try (JsonRpcEndpoint server = JsonRpcEndpoint.builder(pair.left())
                .onRequest("index", request -> RpcWork.async(cancellation -> {
                    started.countDown();
                    while (true) {
                        cancellation.checkCancelled();
                        Thread.onSpinWait();
                    }
                }))
                .build();
             JsonRpcEndpoint client = JsonRpcEndpoint.builder(pair.right()).build()) {
            server.start();
            client.start();
            final OutgoingRequest call = client.request("index", null);
            if (!started.await(5, TimeUnit.SECONDS)) {
                return "the task did not start";
            }
            call.cancel();
            final RpcResponse response = call.finalResponse().get(5, TimeUnit.SECONDS);
            final RpcError error = response.error();
            return call.result().isCancelled() + " " + (error == null ? "no error" : String.valueOf(error.code()));
        }
        // @end
        // @formatter:on
    }
}
