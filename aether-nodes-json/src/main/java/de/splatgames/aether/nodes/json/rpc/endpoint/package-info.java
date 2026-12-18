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

/**
 * Provides a concurrent JSON-RPC endpoint with ordered dispatch, bounded asynchronous work, cancellation, heartbeats,
 * tracing, and bounded shutdown.
 *
 * <!-- @formatter:off -->
 * {@snippet lang=java id=endpointRoundTrip :
 * final InMemoryTransport.Pair pair = InMemoryTransport.pair();
 * try (JsonRpcEndpoint server = JsonRpcEndpoint.builder(pair.left())
 *         .onRequest("greet", request -> {
 *             final List<String> names = request.params(JsonCodecs.listOf(JsonCodecs.STRING));
 *             return RpcWork.result(new JsonString("hello " + String.join(" and ", names)));
 *         })
 *         .build();
 *      JsonRpcEndpoint client = JsonRpcEndpoint.builder(pair.right()).build()) {
 *     server.start();
 *     client.start();
 *     final JsonValue params = JsonCodecs.listOf(JsonCodecs.STRING).encode(List.of("Ada", "Grace"));
 *     final JsonValue greeting = client.request("greet", params).result().get(5, TimeUnit.SECONDS);
 *     return Json.write(greeting);
 * }
 * }
 * <!-- @formatter:on -->
 *
 * <p>Each endpoint owns one reader, one ordered dispatcher, and one writer. Request handlers execute in arrival
 * order on
 * the dispatcher; asynchronous tasks execute concurrently under a configurable permit bound. Public endpoint methods
 * are thread-safe. Handler and listener contracts state the thread on which each callback runs.
 */
package de.splatgames.aether.nodes.json.rpc.endpoint;
