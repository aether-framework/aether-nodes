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
 * Provides bounded content-length and newline framing over streams, sockets, standard I/O, and in-memory channels.
 *
 * <!-- @formatter:off -->
 * {@snippet lang=java id=inMemoryPair :
 * final InMemoryTransport.Pair pair = InMemoryTransport.pair();
 * try (MessageTransport left = pair.left(); MessageTransport right = pair.right()) {
 *     left.send("{\"jsonrpc\":\"2.0\",\"method\":\"exit\"}".getBytes(StandardCharsets.UTF_8));
 *     left.close();
 *     final byte[] received = Objects.requireNonNull(right.receive(), "received");
 *     final String first = new String(received, StandardCharsets.UTF_8);
 *     final String second = right.receive() == null ? "end of stream" : "another message";
 *     return first + " then " + second;
 * }
 * }
 * <!-- @formatter:on -->
 *
 * <p>Framework transports serialize receives separately from sends, allowing one of each concurrently. Close is
 * idempotent and never waits for a receive, but closing a pipe or standard input does not wake an already blocked
 * native
 * read; it returns end of stream after the peer next writes or closes.
 */
package de.splatgames.aether.nodes.json.rpc.transport;
