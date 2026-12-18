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

import com.code_intelligence.jazzer.junit.FuzzTest;
import de.splatgames.aether.nodes.json.Json;
import de.splatgames.aether.nodes.json.JsonString;
import de.splatgames.aether.nodes.json.JsonValue;
import de.splatgames.aether.nodes.json.rpc.DecodedMessage;
import de.splatgames.aether.nodes.json.rpc.JsonRpcMessages;
import de.splatgames.aether.nodes.json.rpc.RequestId;
import de.splatgames.aether.nodes.json.rpc.RpcRequest;
import de.splatgames.aether.nodes.json.rpc.RpcResponse;
import de.splatgames.aether.nodes.json.rpc.transport.InMemoryTransport;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.HashSet;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Fuzzes arbitrary payload sequences against the endpoint's malformed-input isolation boundary.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class JsonRpcEndpointFuzzTest {

    @Test
    void avoidsAUserSuppliedFuzzSentinelId() throws Exception {
        this.payloadsNeverBreakTheEndpoint(
                "{\"jsonrpc\":\"2.0\",\"id\":\"end\",\"method\":\"unknown\"}"
                        .getBytes(StandardCharsets.UTF_8));
    }

    @Test
    void avoidsAnEscapedUserSuppliedFuzzSentinelId() throws Exception {
        this.payloadsNeverBreakTheEndpoint(
                "{\"jsonrpc\":\"2.0\",\"id\":\"\\u0061ether-fuzz-sentinel-0\",\"method\":\"unknown\"}"
                        .getBytes(StandardCharsets.UTF_8));
    }

    @FuzzTest
    void payloadsNeverBreakTheEndpoint(@NotNull final byte[] data) throws Exception {
        final InMemoryTransport.Pair pair = InMemoryTransport.pair();
        try (RawPeer peer = new RawPeer(pair.right());
             JsonRpcEndpoint endpoint = JsonRpcEndpoint.builder(pair.left())
                     .onRequest("ping", request -> RpcWork.result(new JsonString("pong")))
                     .build()) {
            endpoint.start();
            int start = 0;
            int separators = 0;
            for (int index = 0; index < data.length && separators < 63; index++) {
                if (data[index] == 0) {
                    peer.send(Arrays.copyOfRange(data, start, index));
                    start = index + 1;
                    separators++;
                }
            }
            peer.send(Arrays.copyOfRange(data, start, data.length));
            final RequestId sentinelId = unusedSentinel(data);
            peer.send(("{\"jsonrpc\":\"2.0\",\"id\":" + sentinelId
                    + ",\"method\":\"ping\"}").getBytes(StandardCharsets.UTF_8));

            final RpcResponse finalResponse = awaitFinal(peer, separators + 2, sentinelId);

            assertThat(finalResponse.result()).isEqualTo(new JsonString("pong"));
            assertThat(endpoint.state()).isSameAs(EndpointState.RUNNING);
        }
    }

    /**
     * Reads no more than the number of possible responses until the final ping response appears.
     *
     * @param peer the raw endpoint peer
     * @param attempts the positive response bound
     * @param sentinelId the id reserved for the final ping
     * @return the response carrying the sentinel id
     */
    @NotNull
    private static RpcResponse awaitFinal(@NotNull final RawPeer peer,
            final int attempts,
            @NotNull final RequestId sentinelId) {
        for (int attempt = 0; attempt < attempts; attempt++) {
            final DecodedMessage decoded = JsonRpcMessages.fromJson(Json.parse(peer.next()));
            if (decoded.message() instanceof RpcResponse response
                    && sentinelId.equals(response.id())) {
                return response;
            }
        }
        throw new AssertionError("final ping response did not arrive within the response bound");
    }

    /**
     * Finds a numeric id absent from the decoded ids of every fuzz payload sent to the endpoint.
     *
     * @param data the arbitrary input payload sequence
     * @return a safe final-ping id absent from the decoded input requests
     */
    @NotNull
    private static RequestId unusedSentinel(@NotNull final byte[] data) {
        final Set<RequestId> ids = new HashSet<>();
        int start = 0;
        int separators = 0;
        for (int index = 0; index < data.length && separators < 63; index++) {
            if (data[index] == 0) {
                collectRequestId(ids, Arrays.copyOfRange(data, start, index));
                start = index + 1;
                separators++;
            }
        }
        collectRequestId(ids, Arrays.copyOfRange(data, start, data.length));
        for (long candidate = 0; candidate >= 0; candidate++) {
            final RequestId id = RequestId.of(candidate);
            if (!ids.contains(id)) {
                return id;
            }
        }
        throw new AssertionError("fuzz input exhausted every non-negative numeric request id");
    }

    /**
     * Adds one valid incoming request's decoded id to the sentinel exclusion set.
     *
     * @param ids the mutable exclusion set
     * @param payload one raw fuzz payload
     */
    private static void collectRequestId(@NotNull final Set<RequestId> ids, @NotNull final byte @NotNull [] payload) {
        final JsonValue value = Json.read(new String(payload, StandardCharsets.UTF_8)).value();
        if (value == null) {
            return;
        }
        final DecodedMessage decoded = JsonRpcMessages.fromJson(value);
        if (decoded.message() instanceof RpcRequest request) {
            ids.add(request.id());
        }
    }
}
