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
 * Defines immutable JSON-RPC 2.0 messages, deterministic JSON conversion, and structured protocol failures.
 *
 * <!-- @formatter:off -->
 * {@snippet lang=java id=rpcMessageRoundTrip :
 * final RpcRequest request = new RpcRequest(RequestId.of(1), "shutdown", null);
 * final String wire = Json.write(JsonRpcMessages.toJson(request));
 * final DecodedMessage decoded = JsonRpcMessages.fromJson(Json.parse(wire));
 * return wire + " -> " + request.equals(decoded.message());
 * }
 * <!-- @formatter:on -->
 *
 * <p>Message values are immutable and thread-safe. Decoding malformed message shapes produces a
 * {@link de.splatgames.aether.nodes.json.rpc.DecodedMessage} rather than throwing. Concurrent dispatch, cancellation,
 * heartbeats, and endpoint lifecycle are provided by {@code de.splatgames.aether.nodes.json.rpc.endpoint}.
 */
package de.splatgames.aether.nodes.json.rpc;
