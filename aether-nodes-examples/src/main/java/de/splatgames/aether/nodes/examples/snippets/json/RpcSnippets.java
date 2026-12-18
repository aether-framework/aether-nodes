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
import de.splatgames.aether.nodes.json.rpc.DecodedMessage;
import de.splatgames.aether.nodes.json.rpc.JsonRpcMessages;
import de.splatgames.aether.nodes.json.rpc.RequestId;
import de.splatgames.aether.nodes.json.rpc.RpcRequest;
import de.splatgames.aether.nodes.json.rpc.RpcResponse;
import de.splatgames.aether.nodes.json.rpc.transport.InMemoryTransport;
import de.splatgames.aether.nodes.json.rpc.transport.MessageTransport;
import de.splatgames.aether.nodes.json.rpc.transport.StreamTransport;
import org.jetbrains.annotations.NotNull;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.Objects;

/**
 * Supplies complete JSON-RPC message and transport examples.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class RpcSnippets {

    /**
     * Prevents construction of the snippet container.
     */
    private RpcSnippets() {
    }

    /**
     * Encodes and decodes one typed request.
     *
     * @return the deterministic wire text and equality result
     */
    @NotNull
    public static String rpcMessageRoundTrip() {
        // @formatter:off
        // @start region="rpcMessageRoundTrip"
        final RpcRequest request = new RpcRequest(RequestId.of(1), "shutdown", null);
        final String wire = Json.write(JsonRpcMessages.toJson(request));
        final DecodedMessage decoded = JsonRpcMessages.fromJson(Json.parse(wire));
        return wire + " -> " + request.equals(decoded.message());
        // @end
        // @formatter:on
    }

    /**
     * Converts an invalid request shape to its protocol error reply.
     *
     * @return the deterministic error response JSON
     */
    @NotNull
    public static String invalidMessageReply() {
        // @formatter:off
        // @start region="invalidMessageReply"
        final DecodedMessage decoded = JsonRpcMessages.fromJson(
                Json.parse("{\"jsonrpc\":\"2.0\",\"id\":7,\"method\":42}"));
        final RpcResponse reply = decoded.reply();
        return reply == null ? "no reply" : Json.write(JsonRpcMessages.toJson(reply));
        // @end
        // @formatter:on
    }

    /**
     * Exchanges one payload and observes peer closure through an in-memory pair.
     *
     * @return the received payload followed by the end-of-stream observation
     * @throws IOException if an in-memory operation fails
     */
    @NotNull
    public static String inMemoryPair() throws IOException {
        // @formatter:off
        // @start region="inMemoryPair"
        final InMemoryTransport.Pair pair = InMemoryTransport.pair();
        try (MessageTransport left = pair.left(); MessageTransport right = pair.right()) {
            left.send("{\"jsonrpc\":\"2.0\",\"method\":\"exit\"}".getBytes(StandardCharsets.UTF_8));
            left.close();
            final byte[] received = Objects.requireNonNull(right.receive(), "received");
            final String first = new String(received, StandardCharsets.UTF_8);
            final String second = right.receive() == null ? "end of stream" : "another message";
            return first + " then " + second;
        }
        // @end
        // @formatter:on
    }

    /**
     * Writes one UTF-8 payload with a byte-counted content-length header.
     *
     * @return the exact frame with CRLF made visible
     * @throws IOException if the in-memory output fails
     */
    @NotNull
    public static String contentLengthFrame() throws IOException {
        // @formatter:off
        // @start region="contentLengthFrame"
        final ByteArrayOutputStream buffer = new ByteArrayOutputStream();
        try (StreamTransport transport = StreamTransport.of(InputStream.nullInputStream(), buffer)) {
            transport.send("{\"x\":\"ä\"}".getBytes(StandardCharsets.UTF_8));
        }
        return buffer.toString(StandardCharsets.UTF_8).replace("\r\n", "\\r\\n");
        // @end
        // @formatter:on
    }
}
