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

package de.splatgames.aether.nodes.json.rpc;

/**
 * Represents one JSON-RPC 2.0 request, notification, or response.
 *
 * <p>The permitted set is frozen, so pattern switches may be exhaustive. All implementations are immutable and
 * thread-safe. {@link JsonRpcMessages} converts messages to and from their deterministic JSON wire shape.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see JsonRpcMessages
 */
public sealed interface JsonRpcMessage permits RpcRequest, RpcNotification, RpcResponse {
}
