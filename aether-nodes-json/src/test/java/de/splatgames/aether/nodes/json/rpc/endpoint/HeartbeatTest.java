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

import de.splatgames.aether.nodes.json.Json;
import de.splatgames.aether.nodes.json.JsonObject;
import de.splatgames.aether.nodes.json.rpc.DecodedMessage;
import de.splatgames.aether.nodes.json.rpc.JsonRpcMessages;
import de.splatgames.aether.nodes.json.rpc.RpcCodes;
import de.splatgames.aether.nodes.json.rpc.RpcRequest;
import de.splatgames.aether.nodes.json.rpc.transport.InMemoryTransport;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

import java.time.Duration;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies heartbeat policy values, timeout termination, liveness answers, and shared outgoing ids.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@Timeout(value = 60, unit = TimeUnit.SECONDS)
class HeartbeatTest {

    @Test
    @DisplayName("the default heartbeat policy is shared and validates positive durations")
    void validatesPolicy() {
        final HeartbeatPolicy defaults = HeartbeatPolicy.defaults();
        assertAll(
                () -> assertThat(HeartbeatPolicy.METHOD).isEqualTo("$/heartbeat"),
                () -> assertThat(defaults).isSameAs(HeartbeatPolicy.defaults()),
                () -> assertThat(defaults.interval()).isEqualTo(Duration.ofSeconds(5)),
                () -> assertThat(defaults.timeout()).isEqualTo(Duration.ofSeconds(15)),
                () -> assertThatNullPointerException().isThrownBy(
                        () -> new HeartbeatPolicy(null, Duration.ofSeconds(1))).withMessage("interval"),
                () -> assertThatNullPointerException().isThrownBy(
                        () -> new HeartbeatPolicy(Duration.ofSeconds(1), null)).withMessage("timeout"),
                () -> assertThatIllegalArgumentException().isThrownBy(
                        () -> new HeartbeatPolicy(Duration.ZERO, Duration.ofSeconds(1))),
                () -> assertThatIllegalArgumentException().isThrownBy(
                        () -> new HeartbeatPolicy(Duration.ofSeconds(1), Duration.ofNanos(-1))));
    }

    @Test
    @DisplayName("an unanswered heartbeat terminates and fails pending user calls with HEARTBEAT_TIMEOUT")
    void timesOutSilentPeer() throws Exception {
        final RecordingTrace trace = new RecordingTrace();
        final InMemoryTransport.Pair pair = InMemoryTransport.pair();
        try (RawPeer peer = new RawPeer(pair.right());
             JsonRpcEndpoint endpoint = JsonRpcEndpoint.builder(pair.left())
                     .heartbeat(new HeartbeatPolicy(Duration.ofMillis(20), Duration.ofMillis(100)))
                     .trace(trace)
                     .build()) {
            endpoint.start();
            final OutgoingRequest userCall = endpoint.request("pending", null);
            final RpcRequest first = request(peer.next());
            final RpcRequest second = request(peer.next());
            assertThat(List.of(first.method(), second.method()))
                    .containsExactlyInAnyOrder("pending", HeartbeatPolicy.METHOD);

            final EndpointTermination termination = endpoint.termination().get(60, TimeUnit.SECONDS);

            assertAll(
                    () -> assertThat(termination.reason()).isSameAs(TerminationReason.HEARTBEAT_TIMEOUT),
                    () -> assertThat(termination.cause()).isNull(),
                    () -> assertThatThrownBy(() -> userCall.result().get(60, TimeUnit.SECONDS))
                            .isInstanceOf(ExecutionException.class)
                            .satisfies(thrown -> assertThat(
                                    ((EndpointClosedException) thrown.getCause()).reason())
                                    .isSameAs(TerminationReason.HEARTBEAT_TIMEOUT)),
                    () -> assertThat(trace.problems()).filteredOn(
                                    event -> event.problem() == RpcCodes.HEARTBEAT_TIMEOUT)
                            .extracting(RpcTraceEvent::detail)
                            .containsExactly("peer did not answer a heartbeat within 100 ms"));
        }
    }

    @Test
    @DisplayName("a sub-millisecond heartbeat timeout reports a rounded-up millisecond duration")
    void reportsRoundedUpSubMillisecondHeartbeatTimeout() throws Exception {
        final RecordingTrace trace = new RecordingTrace();
        final InMemoryTransport.Pair pair = InMemoryTransport.pair();
        try (RawPeer peer = new RawPeer(pair.right());
             JsonRpcEndpoint endpoint = JsonRpcEndpoint.builder(pair.left())
                     .heartbeat(new HeartbeatPolicy(Duration.ofNanos(500_000), Duration.ofNanos(500_000)))
                     .trace(trace)
                     .build()) {
            endpoint.start();

            assertThat(endpoint.termination().get(60, TimeUnit.SECONDS).reason())
                    .isSameAs(TerminationReason.HEARTBEAT_TIMEOUT);
            assertThat(trace.problems()).filteredOn(event -> event.problem() == RpcCodes.HEARTBEAT_TIMEOUT)
                    .extracting(RpcTraceEvent::detail)
                    .containsExactly("peer did not answer a heartbeat within 1 ms");
        }
    }

    @Test
    @DisplayName("an answering endpoint remains running after five heartbeats")
    void remainsAliveWithAnswers() throws Exception {
        final CountDownLatch received = new CountDownLatch(5);
        final InMemoryTransport.Pair pair = InMemoryTransport.pair();
        try (JsonRpcEndpoint server = JsonRpcEndpoint.builder(pair.left())
                .trace(event -> {
                    if (event.direction() == RpcTraceEvent.Direction.IN
                            && event.message() instanceof RpcRequest request
                            && request.method().equals(HeartbeatPolicy.METHOD)) {
                        received.countDown();
                    }
                })
                .build();
             JsonRpcEndpoint client = JsonRpcEndpoint.builder(pair.right())
                     .heartbeat(new HeartbeatPolicy(Duration.ofMillis(10), Duration.ofMillis(200)))
                     .build()) {
            server.start();
            client.start();

            assertThat(received.await(60, TimeUnit.SECONDS)).isTrue();
            assertAll(
                    () -> assertThat(server.state()).isSameAs(EndpointState.RUNNING),
                    () -> assertThat(client.state()).isSameAs(EndpointState.RUNNING));
        }
    }

    @Test
    @DisplayName("an error response proves heartbeat liveness and permits the next heartbeat")
    void countsErrorResponseAsAlive() throws Exception {
        final InMemoryTransport.Pair pair = InMemoryTransport.pair();
        try (RawPeer peer = new RawPeer(pair.right());
             JsonRpcEndpoint endpoint = JsonRpcEndpoint.builder(pair.left())
                     .heartbeat(new HeartbeatPolicy(Duration.ofMillis(20), Duration.ofMillis(200)))
                     .build()) {
            endpoint.start();
            final RpcRequest first = request(peer.next());
            peer.send("{\"jsonrpc\":\"2.0\",\"id\":" + first.id()
                    + ",\"error\":{\"code\":-32601,\"message\":\"not found\"}}");

            final RpcRequest second = request(peer.next());

            assertAll(
                    () -> assertThat(first.method()).isEqualTo(HeartbeatPolicy.METHOD),
                    () -> assertThat(second.method()).isEqualTo(HeartbeatPolicy.METHOD),
                    () -> assertThat(second.id()).isNotEqualTo(first.id()),
                    () -> assertThat(endpoint.state()).isSameAs(EndpointState.RUNNING));
        }
    }

    @Test
    @DisplayName("heartbeat and user requests allocate from one increasing id counter")
    void sharesOutgoingIdCounter() throws Exception {
        final InMemoryTransport.Pair pair = InMemoryTransport.pair();
        try (RawPeer peer = new RawPeer(pair.right());
             JsonRpcEndpoint endpoint = JsonRpcEndpoint.builder(pair.left())
                     .heartbeat(new HeartbeatPolicy(Duration.ofMillis(20), Duration.ofSeconds(2)))
                     .build()) {
            endpoint.start();
            final RpcRequest heartbeat = request(peer.next());
            peer.send("{\"jsonrpc\":\"2.0\",\"id\":" + heartbeat.id() + ",\"result\":{}}");
            final OutgoingRequest user = endpoint.request("user", null);
            RpcRequest userRequest = null;
            for (int attempt = 0; attempt < 64 && userRequest == null; attempt++) {
                final RpcRequest next = request(peer.next());
                if (next.method().equals(HeartbeatPolicy.METHOD)) {
                    peer.send("{\"jsonrpc\":\"2.0\",\"id\":" + next.id() + ",\"result\":{}}");
                } else if (next.id().equals(user.id()) && next.method().equals("user")) {
                    userRequest = next;
                } else {
                    throw new AssertionError("unexpected outgoing request: " + next);
                }
            }
            assertThat(userRequest).isNotNull();
            final RpcRequest sentUserRequest = java.util.Objects.requireNonNull(userRequest, "user request");

            assertAll(
                    () -> assertThat(heartbeat.id().toString()).isEqualTo("1"),
                    () -> assertThat(Long.parseLong(user.id().toString())).isGreaterThan(1),
                    () -> assertThat(sentUserRequest.id()).isEqualTo(user.id()),
                    () -> assertThat(sentUserRequest.method()).isEqualTo("user"));
            peer.send("{\"jsonrpc\":\"2.0\",\"id\":" + user.id() + ",\"result\":{}}");
            assertThat(user.result().get(60, TimeUnit.SECONDS)).isEqualTo(JsonObject.empty());
        }
    }

    /**
     * Decodes one raw request payload.
     *
     * @param json the complete request JSON
     * @return the valid request
     */
    @NotNull
    private static RpcRequest request(@NotNull final String json) {
        final DecodedMessage decoded = JsonRpcMessages.fromJson(Json.parse(json));
        assertThat(decoded.isValid()).isTrue();
        return (RpcRequest) decoded.message();
    }
}
