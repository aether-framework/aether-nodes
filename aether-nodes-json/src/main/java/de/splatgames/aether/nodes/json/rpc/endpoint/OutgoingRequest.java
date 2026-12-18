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

package de.splatgames.aether.nodes.json.rpc.endpoint;

import de.splatgames.aether.nodes.json.JsonValue;
import de.splatgames.aether.nodes.json.rpc.RequestId;
import de.splatgames.aether.nodes.json.rpc.RpcResponse;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.NotNull;

import java.util.concurrent.CompletableFuture;

/**
 * Tracks the local result and eventual peer response of one outgoing request.
 *
 * <h2>Cancellation</h2>
 * <!-- @formatter:off -->
 * {@snippet lang=java id=cancelOutgoing :
 * final CountDownLatch started = new CountDownLatch(1);
 * final InMemoryTransport.Pair pair = InMemoryTransport.pair();
 * try (JsonRpcEndpoint server = JsonRpcEndpoint.builder(pair.left())
 *         .onRequest("index", request -> RpcWork.async(cancellation -> {
 *             started.countDown();
 *             while (true) {
 *                 cancellation.checkCancelled();
 *                 Thread.onSpinWait();
 *             }
 *         }))
 *         .build();
 *      JsonRpcEndpoint client = JsonRpcEndpoint.builder(pair.right()).build()) {
 *     server.start();
 *     client.start();
 *     final OutgoingRequest call = client.request("index", null);
 *     if (!started.await(5, TimeUnit.SECONDS)) {
 *         return "the task did not start";
 *     }
 *     call.cancel();
 *     final RpcResponse response = call.finalResponse().get(5, TimeUnit.SECONDS);
 *     final RpcError error = response.error();
 *     return call.result().isCancelled() + " " + (error == null ? "no error" : String.valueOf(error.code()));
 * }
 * }
 * <!-- @formatter:on -->
 *
 * <p>The result future completes with a peer result, {@link de.splatgames.aether.nodes.json.rpc.RpcException},
 * {@link java.util.concurrent.CancellationException}, {@link java.util.concurrent.TimeoutException}, or
 * {@link EndpointClosedException}; the first outcome wins. Cancelling that future behaves exactly like
 * {@link #cancel()}. Cancellation and timeout keep the pending protocol entry until a peer response arrives, so
 * {@link #finalResponse()} can still observe it. The final-response future fails only when the endpoint terminates.
 *
 * <p>Methods are thread-safe and return the same future instances on every call. Application code must not provide
 * implementations.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see JsonRpcEndpoint#request(String, JsonValue)
 */
@ApiStatus.NonExtendable
public interface OutgoingRequest {

    /**
     * Returns the endpoint-assigned request id.
     *
     * @return the numeric id sent to the peer
     */
    @NotNull
    RequestId id();

    /**
     * Returns the exact requested method name.
     *
     * @return the method sent to the peer
     */
    @NotNull
    String method();

    /**
     * Returns the cancellable local result future.
     *
     * @return the same result future on every call
     */
    @NotNull
    CompletableFuture<JsonValue> result();

    /**
     * Cancels the local result and, when configured and still running, sends one peer cancellation notification.
     *
     * <p>The method is idempotent and never blocks. When cancellation wins, the result becomes cancelled synchronously
     * on the calling thread. Calling it after a response has arrived has no effect.
     */
    void cancel();

    /**
     * Returns the eventual success or error response from the peer, including one arriving after cancellation or
     * timeout.
     *
     * @return the same final-response future on every call
     */
    @NotNull
    CompletableFuture<RpcResponse> finalResponse();
}
