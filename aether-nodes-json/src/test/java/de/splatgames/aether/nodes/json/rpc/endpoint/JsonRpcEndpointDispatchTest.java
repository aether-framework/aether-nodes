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

import de.splatgames.aether.nodes.control.Cancellation;
import de.splatgames.aether.nodes.json.Json;
import de.splatgames.aether.nodes.json.JsonLimits;
import de.splatgames.aether.nodes.json.JsonObject;
import de.splatgames.aether.nodes.json.JsonString;
import de.splatgames.aether.nodes.json.JsonValue;
import de.splatgames.aether.nodes.json.codec.JsonCodecs;
import de.splatgames.aether.nodes.json.rpc.DecodedMessage;
import de.splatgames.aether.nodes.json.rpc.JsonRpcMessages;
import de.splatgames.aether.nodes.json.rpc.RpcCodes;
import de.splatgames.aether.nodes.json.rpc.RpcError;
import de.splatgames.aether.nodes.json.rpc.RpcException;
import de.splatgames.aether.nodes.json.rpc.RpcNotification;
import de.splatgames.aether.nodes.json.rpc.RpcResponse;
import de.splatgames.aether.nodes.json.rpc.transport.InMemoryTransport;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import java.util.concurrent.locks.LockSupport;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies ordered dispatch, protocol fast paths, error isolation, queue bounds, permits, and tracing.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@Timeout(value = 60, unit = TimeUnit.SECONDS)
class JsonRpcEndpointDispatchTest {

    @Test
    @DisplayName("requests and notifications are handled in arrival order and unknown methods follow defaults")
    void dispatchesInArrivalOrder() throws Exception {
        final List<String> handled = Collections.synchronizedList(new ArrayList<>());
        final InMemoryTransport.Pair pair = InMemoryTransport.pair();
        try (RawPeer peer = new RawPeer(pair.right());
             JsonRpcEndpoint endpoint = JsonRpcEndpoint.builder(pair.left())
                     .onNotification("note", notification -> handled.add("n:" + notification.params()))
                     .onRequest("one", request -> {
                         handled.add("r:" + request.method());
                         return RpcWork.result(new JsonString("ok"));
                     })
                     .build()) {
            endpoint.start();
            peer.send("{\"jsonrpc\":\"2.0\",\"method\":\"note\",\"params\":{}}");
            peer.send("{\"jsonrpc\":\"2.0\",\"id\":1,\"method\":\"one\"}");
            peer.send("{\"jsonrpc\":\"2.0\",\"method\":\"unknown\"}");

            assertThat(peer.next()).isEqualTo("{\"jsonrpc\":\"2.0\",\"id\":1,\"result\":\"ok\"}");
            peer.assertSilentFor(Duration.ofMillis(100));
            assertThat(handled).containsExactly("n:{}", "r:one");

            peer.send("{\"jsonrpc\":\"2.0\",\"id\":2,\"method\":\"nope\"}");
            assertThat(peer.next()).isEqualTo(
                    "{\"jsonrpc\":\"2.0\",\"id\":2,\"error\":{\"code\":-32601,"
                            + "\"message\":\"method not found: \\\"nope\\\"\"}}");
        }
    }

    @Test
    @DisplayName("what follows a result reaches the peer behind it, and nothing follows an error")
    void runsFollowUpAfterResult() throws Exception {
        final AtomicReference<JsonRpcEndpoint> running = new AtomicReference<>();
        final Runnable followUp = () -> running.get().notify("followed", null);
        final InMemoryTransport.Pair pair = InMemoryTransport.pair();
        try (RawPeer peer = new RawPeer(pair.right());
             JsonRpcEndpoint endpoint = JsonRpcEndpoint.builder(pair.left())
                     .onRequest("now", request -> RpcWork.result(new JsonString("a")).withFollowUp(followUp))
                     .onRequest("later", request ->
                             RpcWork.async(cancellation -> new JsonString("b")).withFollowUp(followUp))
                     .onRequest("wrong", request -> RpcWork.async(cancellation -> {
                         throw new IllegalStateException("broken");
                     }).withFollowUp(followUp))
                     .onRequest("refused", request ->
                             RpcWork.error(RpcError.of(-32000, "no")).withFollowUp(followUp))
                     .onRequest("breaks", request -> RpcWork.result(new JsonString("c")).withFollowUp(() -> {
                         throw new IllegalStateException("broken");
                     }))
                     .build()) {
            running.set(endpoint);
            endpoint.start();
            for (final String method : List.of("now", "later")) {
                peer.send("{\"jsonrpc\":\"2.0\",\"id\":1,\"method\":\"" + method + "\"}");
                assertThat(peer.next()).contains("\"result\"");
                assertThat(peer.next()).isEqualTo("{\"jsonrpc\":\"2.0\",\"method\":\"followed\"}");
            }
            for (final String method : List.of("wrong", "refused")) {
                peer.send("{\"jsonrpc\":\"2.0\",\"id\":1,\"method\":\"" + method + "\"}");
                assertThat(peer.next()).contains("\"error\"");
            }
            peer.send("{\"jsonrpc\":\"2.0\",\"id\":2,\"method\":\"breaks\"}");
            assertThat(peer.next()).isEqualTo("{\"jsonrpc\":\"2.0\",\"id\":2,\"result\":\"c\"}");
            peer.assertSilentFor(Duration.ofMillis(100));
        }
    }

    @Test
    @DisplayName("parse and message errors are answered while invalid responses are only traced")
    void handlesMalformedPeerDataAsValues() throws Exception {
        final RecordingTrace trace = new RecordingTrace();
        final InMemoryTransport.Pair pair = InMemoryTransport.pair();
        try (RawPeer peer = new RawPeer(pair.right());
             JsonRpcEndpoint endpoint = JsonRpcEndpoint.builder(pair.left()).trace(trace).build()) {
            endpoint.start();
            peer.send("{");
            assertThat(peer.next()).isEqualTo(
                    "{\"jsonrpc\":\"2.0\",\"id\":null,\"error\":{\"code\":-32700,"
                            + "\"message\":\"unexpected end of JSON input, expected a member name or '}'\"}}");
            peer.send(new byte[0]);
            assertThat(response(peer.next()).error().message())
                    .isEqualTo("unexpected end of JSON input, expected a value");
            peer.send(new byte[]{(byte) 0xC3, 0x28});
            assertThat(response(peer.next()).error().code()).isEqualTo(-32700);

            peer.send("{\"jsonrpc\":\"2.0\",\"id\":7,\"method\":42}");
            assertThat(peer.next()).isEqualTo(
                    "{\"jsonrpc\":\"2.0\",\"id\":7,\"error\":{\"code\":-32600,"
                            + "\"message\":\"invalid JSON-RPC message: the method member must be a string\"}}");

            peer.send("[{},{ }]");
            assertThat(response(peer.next()).error().code()).isEqualTo(-32600);
            peer.send("{\"jsonrpc\":\"2.0\",\"id\":1,\"result\":1,\"error\":{}}");
            peer.send("{\"jsonrpc\":\"2.0\",\"id\":null,"
                    + "\"error\":{\"code\":-32700,\"message\":\"x\"}}");
            peer.assertSilentFor(Duration.ofMillis(100));
            trace.awaitSize(12);

            assertAll(
                    () -> assertThat(trace.problems()).extracting(event -> event.problem().id())
                            .contains("AN0921", "AN0929", "AN0944", "AN0945"),
                    () -> assertThat(trace.problems())
                            .filteredOn(event -> event.problem() == RpcCodes.UNKNOWN_RESPONSE_ID)
                            .extracting(RpcTraceEvent::detail)
                            .containsExactly("response for unknown request id null"));
        }
    }

    @Test
    @DisplayName("configured depth limits apply but configured character length is replaced by payload length")
    void appliesJsonLimits() throws Exception {
        final RecordingTrace trace = new RecordingTrace();
        final InMemoryTransport.Pair pair = InMemoryTransport.pair();
        try (RawPeer peer = new RawPeer(pair.right());
             JsonRpcEndpoint endpoint = JsonRpcEndpoint.builder(pair.left())
                     .jsonLimits(JsonLimits.defaults().withMaxDepth(128).withMaxLength(10))
                     .trace(trace)
                     .fallbackRequest(request -> RpcWork.result(JsonObject.empty()))
                     .build()) {
            endpoint.start();
            final String accepted = "{\"jsonrpc\":\"2.0\",\"id\":1,\"method\":\"m\",\"params\":"
                    + "[".repeat(127) + "]".repeat(127) + "}";
            peer.send(accepted);
            assertThat(response(peer.next()).result()).isEqualTo(JsonObject.empty());

            final String rejected = "{\"jsonrpc\":\"2.0\",\"id\":2,\"method\":\"m\",\"params\":"
                    + "[".repeat(128) + "]".repeat(128) + "}";
            peer.send(rejected);
            final RpcResponse error = response(peer.next());
            trace.awaitSize(4);
            assertAll(
                    () -> assertThat(error.error().code()).isEqualTo(-32700),
                    () -> assertThat(error.error().message()).isEqualTo("JSON nesting exceeds the limit of 128"),
                    () -> assertThat(trace.problems()).extracting(event -> event.problem().id())
                            .contains("AN0926"));
        }
    }

    @Test
    @DisplayName("duplicate in-flight ids are rejected without disturbing the original request")
    void rejectsDuplicateInflightId() throws Exception {
        final CountDownLatch release = new CountDownLatch(1);
        final RecordingTrace trace = new RecordingTrace();
        final InMemoryTransport.Pair pair = InMemoryTransport.pair();
        try (RawPeer peer = new RawPeer(pair.right());
             JsonRpcEndpoint endpoint = JsonRpcEndpoint.builder(pair.left())
                     .trace(trace)
                     .onRequest("slow", request -> RpcWork.async(cancellation -> {
                         assertThat(release.await(60, TimeUnit.SECONDS))
                                 .as("slow request released")
                                 .isTrue();
                         return new JsonString("first");
                     }))
                     .build()) {
            endpoint.start();
            peer.send("{\"jsonrpc\":\"2.0\",\"id\":5,\"method\":\"slow\"}");
            peer.send("{\"jsonrpc\":\"2.0\",\"id\":5,\"method\":\"slow\"}");

            assertThat(peer.next()).isEqualTo(
                    "{\"jsonrpc\":\"2.0\",\"id\":5,\"error\":{\"code\":-32600,"
                            + "\"message\":\"duplicate request id 5\"}}");
            release.countDown();
            assertThat(peer.next()).isEqualTo(
                    "{\"jsonrpc\":\"2.0\",\"id\":5,\"result\":\"first\"}");
            peer.send("{\"jsonrpc\":\"2.0\",\"id\":5,\"method\":\"slow\"}");
            assertThat(peer.next()).isEqualTo(
                    "{\"jsonrpc\":\"2.0\",\"id\":5,\"result\":\"first\"}");
            trace.awaitSize(6);
            assertThat(trace.problems()).extracting(event -> event.problem())
                    .contains(RpcCodes.DUPLICATE_REQUEST_ID);
        } finally {
            release.countDown();
        }
    }

    @Test
    @DisplayName("heartbeat requests bypass a blocked ordered handler when answering is enabled")
    void answersHeartbeatWhileDispatcherIsBlocked() throws Exception {
        final CountDownLatch entered = new CountDownLatch(1);
        final CountDownLatch release = new CountDownLatch(1);
        final InMemoryTransport.Pair pair = InMemoryTransport.pair();
        try (RawPeer peer = new RawPeer(pair.right());
             JsonRpcEndpoint endpoint = JsonRpcEndpoint.builder(pair.left())
                     .onRequest("block", request -> {
                         entered.countDown();
                         try {
                             assertThat(release.await(60, TimeUnit.SECONDS))
                                     .as("blocked dispatcher released")
                                     .isTrue();
                         } catch (final InterruptedException exception) {
                             Thread.currentThread().interrupt();
                             throw new AssertionError("interrupted while blocking dispatcher", exception);
                         }
                         return RpcWork.result(JsonObject.empty());
                     })
                     .build()) {
            endpoint.start();
            peer.send("{\"jsonrpc\":\"2.0\",\"id\":1,\"method\":\"block\"}");
            assertThat(entered.await(60, TimeUnit.SECONDS)).isTrue();
            peer.send("{\"jsonrpc\":\"2.0\",\"id\":9,\"method\":\"$/heartbeat\"}");

            assertThat(peer.next()).isEqualTo("{\"jsonrpc\":\"2.0\",\"id\":9,\"result\":{}}");
            release.countDown();
            assertThat(response(peer.next()).id().toString()).isEqualTo("1");
        } finally {
            release.countDown();
        }
    }

    @Test
    @DisplayName("disabled heartbeat answering dispatches the request to the ordinary fallback")
    void dispatchesHeartbeatWhenAnsweringIsDisabled() throws Exception {
        final InMemoryTransport.Pair pair = InMemoryTransport.pair();
        try (RawPeer peer = new RawPeer(pair.right());
             JsonRpcEndpoint endpoint = JsonRpcEndpoint.builder(pair.left())
                     .answerHeartbeats(false)
                     .build()) {
            endpoint.start();
            peer.send("{\"jsonrpc\":\"2.0\",\"id\":9,\"method\":\"$/heartbeat\"}");

            final RpcResponse response = response(peer.next());

            assertAll(
                    () -> assertThat(response.id().toString()).isEqualTo("9"),
                    () -> assertThat(response.error().code()).isEqualTo(-32601));
        }
    }

    @Test
    @DisplayName("ordinary handler failures are isolated, traced, and followed by later successful requests")
    void isolatesHandlerFailures() throws Exception {
        final RecordingTrace trace = new RecordingTrace();
        final InMemoryTransport.Pair pair = InMemoryTransport.pair();
        try (RawPeer peer = new RawPeer(pair.right());
             JsonRpcEndpoint endpoint = JsonRpcEndpoint.builder(pair.left())
                     .trace(trace)
                     .onRequest("boom", request -> {
                         throw new IllegalStateException("x");
                     })
                     .onRequest("null", request -> null)
                     .onRequest("long", request -> {
                         throw new IllegalStateException("x".repeat(1_000));
                     })
                     .onRequest("ok", request -> RpcWork.result(new JsonString("yes")))
                     .build()) {
            endpoint.start();
            peer.send("{\"jsonrpc\":\"2.0\",\"id\":1,\"method\":\"boom\"}");
            final RpcResponse failed = response(peer.next());
            peer.send("{\"jsonrpc\":\"2.0\",\"id\":2,\"method\":\"null\"}");
            final RpcResponse nullWork = response(peer.next());
            peer.send("{\"jsonrpc\":\"2.0\",\"id\":3,\"method\":\"long\"}");
            final RpcResponse longFailure = response(peer.next());
            peer.send("{\"jsonrpc\":\"2.0\",\"id\":4,\"method\":\"ok\"}");
            final RpcResponse succeeded = response(peer.next());
            trace.awaitSize(8);

            assertAll(
                    () -> assertThat(failed.error().code()).isEqualTo(-32603),
                    () -> assertThat(failed.error().message()).isEqualTo("internal error in \"boom\""),
                    () -> assertThat(nullWork.error().code()).isEqualTo(-32603),
                    () -> assertThat(longFailure.error().code()).isEqualTo(-32603),
                    () -> assertThat(succeeded.result()).isEqualTo(new JsonString("yes")),
                    () -> assertThat(endpoint.state()).isSameAs(EndpointState.RUNNING),
                    () -> assertThat(trace.problems()).filteredOn(
                                    event -> event.problem() == RpcCodes.HANDLER_FAILED)
                            .extracting(RpcTraceEvent::detail)
                            .contains(
                                    "handler for \"boom\" failed: java.lang.IllegalStateException: x",
                                    "handler for \"null\" failed: java.lang.NullPointerException: "
                                            + "request handler returned null",
                                    "handler for \"long\" failed: java.lang.IllegalStateException: "
                                            + "x".repeat(200) + "..."));
        }
    }

    @Test
    @DisplayName("an unknown long method name uses the bounded JSON string spelling")
    void boundsUnknownMethodName() throws Exception {
        final String method = "x".repeat(1_000);
        final InMemoryTransport.Pair pair = InMemoryTransport.pair();
        try (RawPeer peer = new RawPeer(pair.right());
             JsonRpcEndpoint endpoint = JsonRpcEndpoint.builder(pair.left()).build()) {
            endpoint.start();
            peer.send("{\"jsonrpc\":\"2.0\",\"id\":1,\"method\":\"" + method + "\"}");

            final RpcResponse response = response(peer.next());

            assertAll(
                    () -> assertThat(response.error().code()).isEqualTo(-32601),
                    () -> assertThat(response.error().message())
                            .isEqualTo("method not found: " + new JsonString(method)),
                    () -> assertThat(response.error().message())
                            .hasSize("method not found: ".length() + 259));
        }
    }

    @Test
    @DisplayName("a virtual-machine error receives a best-effort response and terminates with the same cause")
    void terminatesOnVirtualMachineError() throws Exception {
        final OutOfMemoryError failure = new OutOfMemoryError("simulated");
        final InMemoryTransport.Pair pair = InMemoryTransport.pair();
        try (RawPeer peer = new RawPeer(pair.right());
             JsonRpcEndpoint endpoint = JsonRpcEndpoint.builder(pair.left())
                     .onRequest("boom", request -> {
                         throw failure;
                     })
                     .build()) {
            endpoint.start();
            peer.send("{\"jsonrpc\":\"2.0\",\"id\":1,\"method\":\"boom\"}");

            final RpcResponse response = response(peer.next());
            final EndpointTermination termination = endpoint.termination().get(60, TimeUnit.SECONDS);

            assertAll(
                    () -> assertThat(response.error().code()).isEqualTo(-32603),
                    () -> assertThat(termination.reason()).isSameAs(TerminationReason.FATAL_ERROR),
                    () -> assertThat(termination.cause()).isSameAs(failure));
        }
    }

    @Test
    @DisplayName("an asynchronous task virtual-machine error receives a response before fatal termination")
    void terminatesOnAsyncVirtualMachineError() throws Exception {
        final OutOfMemoryError failure = new OutOfMemoryError("async simulated");
        final InMemoryTransport.Pair pair = InMemoryTransport.pair();
        try (RawPeer peer = new RawPeer(pair.right());
             JsonRpcEndpoint endpoint = JsonRpcEndpoint.builder(pair.left())
                     .onRequest("boom", request -> RpcWork.async(cancellation -> {
                         throw failure;
                     }))
                     .build()) {
            endpoint.start();
            peer.send("{\"jsonrpc\":\"2.0\",\"id\":1,\"method\":\"boom\"}");

            final RpcResponse response = response(peer.next());
            final EndpointTermination termination = endpoint.termination().get(60, TimeUnit.SECONDS);

            assertAll(
                    () -> assertThat(response.error().code()).isEqualTo(-32603),
                    () -> assertThat(termination.reason()).isSameAs(TerminationReason.FATAL_ERROR),
                    () -> assertThat(termination.cause()).isSameAs(failure));
        }
    }

    @Test
    @DisplayName("a handler stack overflow receives a response before fatal termination")
    void terminatesOnHandlerStackOverflow() throws Exception {
        final StackOverflowError failure = new StackOverflowError("simulated");
        final InMemoryTransport.Pair pair = InMemoryTransport.pair();
        try (RawPeer peer = new RawPeer(pair.right());
             JsonRpcEndpoint endpoint = JsonRpcEndpoint.builder(pair.left())
                     .onRequest("boom", request -> {
                         throw failure;
                     })
                     .build()) {
            endpoint.start();
            peer.send("{\"jsonrpc\":\"2.0\",\"id\":1,\"method\":\"boom\"}");

            final RpcResponse response = response(peer.next());
            final EndpointTermination termination = endpoint.termination().get(60, TimeUnit.SECONDS);

            assertAll(
                    () -> assertThat(response.error().code()).isEqualTo(-32603),
                    () -> assertThat(termination.reason()).isSameAs(TerminationReason.FATAL_ERROR),
                    () -> assertThat(termination.cause()).isSameAs(failure));
        }
    }

    @Test
    @DisplayName("a virtual-machine error from the error mapper terminates with the mapper failure")
    void terminatesOnMapperVirtualMachineError() throws Exception {
        final OutOfMemoryError failure = new OutOfMemoryError("mapper simulated");
        final InMemoryTransport.Pair pair = InMemoryTransport.pair();
        try (RawPeer peer = new RawPeer(pair.right());
             JsonRpcEndpoint endpoint = JsonRpcEndpoint.builder(pair.left())
                     .errorMapper((method, thrown, cancelledByPeer) -> {
                         throw failure;
                     })
                     .onRequest("boom", request -> {
                         throw new IllegalStateException("handler");
                     })
                     .build()) {
            endpoint.start();
            peer.send("{\"jsonrpc\":\"2.0\",\"id\":1,\"method\":\"boom\"}");

            final RpcResponse response = response(peer.next());
            final EndpointTermination termination = endpoint.termination().get(60, TimeUnit.SECONDS);

            assertAll(
                    () -> assertThat(response.error().code()).isEqualTo(-32603),
                    () -> assertThat(termination.reason()).isSameAs(TerminationReason.FATAL_ERROR),
                    () -> assertThat(termination.cause()).isSameAs(failure));
        }
    }

    @Test
    @DisplayName("filters reject requests and notifications before handler lookup")
    void appliesDispatchFilter() throws Exception {
        final AtomicInteger requestCalls = new AtomicInteger();
        final AtomicInteger notificationCalls = new AtomicInteger();
        final InMemoryTransport.Pair pair = InMemoryTransport.pair();
        try (RawPeer peer = new RawPeer(pair.right());
             JsonRpcEndpoint endpoint = JsonRpcEndpoint.builder(pair.left())
                     .dispatchFilter(new DispatchFilter() {
                         /**
                          * Rejects the request for this filter test.
                          *
                          * @param request the filtered request
                          * @return the test rejection
                          */
                         @Override
                         @NotNull
                         @SuppressWarnings("NotJavadoc")
                         public RpcError beforeRequest(@NotNull final IncomingRequest request) {
                             return RpcError.of(-32002, "server not initialized");
                         }

                         /**
                          * Rejects the notification for this filter test.
                          *
                          * @param notification the filtered notification
                          * @return {@code false}
                          */
                         @Override
                         @SuppressWarnings("NotJavadoc")
                         public boolean beforeNotification(@NotNull final IncomingNotification notification) {
                             return false;
                         }
                     })
                     .fallbackRequest(request -> {
                         requestCalls.incrementAndGet();
                         return RpcWork.result(null);
                     })
                     .fallbackNotification(notification -> notificationCalls.incrementAndGet())
                     .build()) {
            endpoint.start();
            peer.send("{\"jsonrpc\":\"2.0\",\"id\":1,\"method\":\"m\"}");
            peer.send("{\"jsonrpc\":\"2.0\",\"method\":\"n\"}");
            peer.send("{\"jsonrpc\":\"2.0\",\"id\":2,\"method\":\"m\"}");

            final RpcResponse firstResponse = response(peer.next());
            final RpcResponse secondResponse = response(peer.next());

            assertAll(
                    () -> assertThat(firstResponse.error().code()).isEqualTo(-32002),
                    () -> assertThat(secondResponse.error().code()).isEqualTo(-32002),
                    () -> assertThat(requestCalls).hasValue(0),
                    () -> assertThat(notificationCalls).hasValue(0));
        }
    }

    @Test
    @DisplayName("the error mapper precedes built-in decode and cancellation mappings")
    void appliesErrorMapperPrecedence() throws Exception {
        final InMemoryTransport.Pair pair = InMemoryTransport.pair();
        try (RawPeer peer = new RawPeer(pair.right());
             JsonRpcEndpoint endpoint = JsonRpcEndpoint.builder(pair.left())
                     .errorMapper((method, failure, cancelledByPeer) -> {
                         if (method.equals("mapper-fails")) {
                             throw new IllegalArgumentException("mapper failed");
                         }
                         return RpcError.of(-32099, "mapped");
                     })
                     .onRequest("decode", request -> {
                         JsonCodecs.listOf(JsonCodecs.STRING).decode(request.params());
                         return RpcWork.result(null);
                     })
                     .onRequest("custom", request -> {
                         throw new RpcException(RpcError.of(-32098, "custom"));
                     })
                     .onRequest("mapper-fails", request -> {
                         throw new IllegalStateException("handler failed");
                     })
                     .build()) {
            endpoint.start();
            peer.send("{\"jsonrpc\":\"2.0\",\"id\":1,\"method\":\"decode\",\"params\":{}}");
            final RpcResponse mapped = response(peer.next());
            peer.send("{\"jsonrpc\":\"2.0\",\"id\":2,\"method\":\"custom\"}");
            final RpcResponse custom = response(peer.next());
            peer.send("{\"jsonrpc\":\"2.0\",\"id\":3,\"method\":\"mapper-fails\"}");
            final RpcResponse fallback = response(peer.next());

            assertAll(
                    () -> assertThat(mapped.error().code()).isEqualTo(-32099),
                    () -> assertThat(mapped.error().message()).isEqualTo("mapped"),
                    () -> assertThat(custom.error().code()).isEqualTo(-32098),
                    () -> assertThat(custom.error().message()).isEqualTo("custom"),
                    () -> assertThat(fallback.error().code()).isEqualTo(-32603),
                    () -> assertThat(fallback.error().message())
                            .isEqualTo("internal error in \"mapper-fails\""));
        }
    }

    @Test
    @DisplayName("typed parameter views map requests and isolate notification decode failures")
    void mapsTypedParameterFailures() throws Exception {
        final RecordingTrace trace = new RecordingTrace();
        final InMemoryTransport.Pair pair = InMemoryTransport.pair();
        try (RawPeer peer = new RawPeer(pair.right());
             JsonRpcEndpoint endpoint = JsonRpcEndpoint.builder(pair.left())
                     .trace(trace)
                     .onRequest("decode", request -> {
                         request.params(JsonCodecs.listOf(JsonCodecs.STRING));
                         return RpcWork.result(null);
                     })
                     .onRequest("absent", request -> RpcWork.result(request.params(JsonCodecs.RAW)))
                     .onNotification("note", notification ->
                             notification.params(JsonCodecs.listOf(JsonCodecs.STRING)))
                     .onRequest("ping", request -> RpcWork.result(new JsonString("pong")))
                     .build()) {
            endpoint.start();
            peer.send("{\"jsonrpc\":\"2.0\",\"id\":1,\"method\":\"decode\",\"params\":{}}");
            final RpcResponse invalid = response(peer.next());
            peer.send("{\"jsonrpc\":\"2.0\",\"id\":2,\"method\":\"absent\"}");
            final RpcResponse absent = response(peer.next());
            peer.send("{\"jsonrpc\":\"2.0\",\"method\":\"note\",\"params\":{}}");
            peer.send("{\"jsonrpc\":\"2.0\",\"id\":3,\"method\":\"ping\"}");
            final RpcResponse ping = response(peer.next());
            trace.awaitSize(8);

            assertAll(
                    () -> assertThat(invalid.error().code()).isEqualTo(-32602),
                    () -> assertThat(invalid.error().message()).startsWith("invalid params: "),
                    () -> assertThat(absent.result())
                            .isSameAs(de.splatgames.aether.nodes.json.JsonNull.INSTANCE),
                    () -> assertThat(ping.result()).isEqualTo(new JsonString("pong")),
                    () -> assertThat(trace.problems()).filteredOn(
                                    event -> event.problem() == RpcCodes.HANDLER_FAILED)
                            .extracting(RpcTraceEvent::message)
                            .anyMatch(message -> message instanceof RpcNotification notification
                                    && notification.method().equals("note")));
        }
    }

    @Test
    @DisplayName("asynchronous responses are written in completion rather than request order")
    void writesAsyncResponsesInCompletionOrder() throws Exception {
        final CountDownLatch firstStarted = new CountDownLatch(1);
        final CountDownLatch releaseFirst = new CountDownLatch(1);
        final InMemoryTransport.Pair pair = InMemoryTransport.pair();
        try (RawPeer peer = new RawPeer(pair.right());
             JsonRpcEndpoint endpoint = JsonRpcEndpoint.builder(pair.left())
                     .onRequest("work", request -> RpcWork.async(cancellation -> {
                         if (request.id().toString().equals("1")) {
                             firstStarted.countDown();
                             assertThat(releaseFirst.await(60, TimeUnit.SECONDS))
                                     .as("first asynchronous request released")
                                     .isTrue();
                         }
                         return new JsonString(request.id().toString());
                     }))
                     .build()) {
            endpoint.start();
            peer.send("{\"jsonrpc\":\"2.0\",\"id\":1,\"method\":\"work\"}");
            assertThat(firstStarted.await(60, TimeUnit.SECONDS)).isTrue();
            peer.send("{\"jsonrpc\":\"2.0\",\"id\":2,\"method\":\"work\"}");

            assertThat(response(peer.next()).id().toString()).isEqualTo("2");
            releaseFirst.countDown();
            assertThat(response(peer.next()).id().toString()).isEqualTo("1");
        } finally {
            releaseFirst.countDown();
        }
    }

    @Test
    @DisplayName("work permits bound asynchronous tasks without blocking ordered dispatch")
    void boundsAsyncWorkWithoutBlockingDispatcher() throws Exception {
        final AtomicInteger running = new AtomicInteger();
        final AtomicInteger highWater = new AtomicInteger();
        final CountDownLatch twoStarted = new CountDownLatch(2);
        final CountDownLatch release = new CountDownLatch(1);
        final InMemoryTransport.Pair pair = InMemoryTransport.pair();
        try (RawPeer peer = new RawPeer(pair.right());
             JsonRpcEndpoint endpoint = JsonRpcEndpoint.builder(pair.left())
                     .maxConcurrentWork(2)
                     .onRequest("work", request -> RpcWork.async(cancellation -> {
                         final int current = running.incrementAndGet();
                         highWater.accumulateAndGet(current, Math::max);
                         twoStarted.countDown();
                         try {
                             assertThat(release.await(60, TimeUnit.SECONDS))
                                     .as("bounded asynchronous work released")
                                     .isTrue();
                         } finally {
                             running.decrementAndGet();
                         }
                         return new JsonString("done");
                     }))
                     .onRequest("ping", request -> RpcWork.result(new JsonString("pong")))
                     .build()) {
            endpoint.start();
            for (int id = 1; id <= 4; id++) {
                peer.send("{\"jsonrpc\":\"2.0\",\"id\":" + id + ",\"method\":\"work\"}");
            }
            peer.send("{\"jsonrpc\":\"2.0\",\"id\":5,\"method\":\"ping\"}");
            assertThat(twoStarted.await(60, TimeUnit.SECONDS)).isTrue();

            final RpcResponse ping = response(peer.next());
            assertAll(
                    () -> assertThat(ping.id().toString()).isEqualTo("5"),
                    () -> assertThat(ping.result()).isEqualTo(new JsonString("pong")),
                    () -> assertThat(highWater).hasValue(2));
            release.countDown();
            final List<String> ids = new ArrayList<>();
            for (int index = 0; index < 4; index++) {
                ids.add(response(peer.next()).id().toString());
            }
            assertThat(ids).containsExactlyInAnyOrder("1", "2", "3", "4");
        } finally {
            release.countDown();
        }
    }

    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    @DisplayName("a task that waits without its permit lets another request run and takes a permit again")
    void runsAnotherRequestDuringAWaitWithoutPermit(final boolean again) throws Exception {
        final CountDownLatch waiting = new CountDownLatch(1);
        final CountDownLatch secondRan = new CountDownLatch(1);
        final AtomicInteger running = new AtomicInteger();
        final InMemoryTransport.Pair pair = InMemoryTransport.pair();
        try (RawPeer peer = new RawPeer(pair.right());
             JsonRpcEndpoint endpoint = JsonRpcEndpoint.builder(pair.left())
                     .maxConcurrentWork(1)
                     .onRequest("first", request -> RpcWork.async(cancellation -> {
                         final JsonValue result = request.endpoint().waitWithoutPermit(again, cancellation, () -> {
                             waiting.countDown();
                             assertThat(secondRan.await(60, TimeUnit.SECONDS)).as("the second request ran").isTrue();
                             return new JsonString("first");
                         });
                         assertThat(running.incrementAndGet()).isEqualTo(1);
                         running.decrementAndGet();
                         return result;
                     }))
                     .onRequest("second", request -> RpcWork.async(cancellation -> {
                         assertThat(running.incrementAndGet()).isEqualTo(1);
                         running.decrementAndGet();
                         secondRan.countDown();
                         return new JsonString("second");
                     }))
                     .build()) {
            endpoint.start();
            peer.send("{\"jsonrpc\":\"2.0\",\"id\":1,\"method\":\"first\"}");
            assertThat(waiting.await(60, TimeUnit.SECONDS)).isTrue();
            peer.send("{\"jsonrpc\":\"2.0\",\"id\":2,\"method\":\"second\"}");

            final List<JsonValue> results = List.of(
                    Objects.requireNonNull(response(peer.next()).result(), "result"),
                    Objects.requireNonNull(response(peer.next()).result(), "result"));

            assertThat(results).containsExactlyInAnyOrder(new JsonString("first"), new JsonString("second"));
        }
    }

    @Test
    @DisplayName("a wait that fails costs the endpoint no permit")
    void keepsThePermitsAfterAFailedWait() throws Exception {
        final InMemoryTransport.Pair pair = InMemoryTransport.pair();
        try (RawPeer peer = new RawPeer(pair.right());
             JsonRpcEndpoint endpoint = JsonRpcEndpoint.builder(pair.left())
                     .maxConcurrentWork(1)
                     .onRequest("failing", request -> RpcWork.async(cancellation ->
                             request.endpoint().waitWithoutPermit(false, cancellation, () -> {
                                 throw new RpcException(-32000, "no result");
                             })))
                     .onRequest("work", request -> RpcWork.async(cancellation -> new JsonString("done")))
                     .build()) {
            endpoint.start();
            for (int id = 1; id <= 3; id++) {
                peer.send("{\"jsonrpc\":\"2.0\",\"id\":" + id + ",\"method\":\"failing\"}");
                assertThat(response(peer.next()).error().message()).isEqualTo("no result");
            }
            peer.send("{\"jsonrpc\":\"2.0\",\"id\":4,\"method\":\"work\"}");

            assertThat(response(peer.next()).result()).isEqualTo(new JsonString("done"));
        }
    }

    @Test
    @DisplayName("only an asynchronous task of the endpoint can wait without its permit")
    void rejectsAWaitOutsideATask() {
        final InMemoryTransport.Pair pair = InMemoryTransport.pair();
        try (JsonRpcEndpoint endpoint = JsonRpcEndpoint.builder(pair.left()).build()) {
            assertThatThrownBy(() -> endpoint.waitWithoutPermit(false, Cancellation.none(), () -> "result"))
                    .isInstanceOf(IllegalStateException.class)
                    .hasMessage("the thread runs no asynchronous task of this endpoint");
        }
    }

    @Test
    @DisplayName("requests run in the order of their arrival however long they wait for a permit")
    void keepsTheOrderOfWaitingRequests() throws Exception {
        final CountDownLatch release = new CountDownLatch(1);
        final List<String> order = new CopyOnWriteArrayList<>();
        final InMemoryTransport.Pair pair = InMemoryTransport.pair();
        try (RawPeer peer = new RawPeer(pair.right());
             JsonRpcEndpoint endpoint = JsonRpcEndpoint.builder(pair.left())
                     .maxConcurrentWork(1)
                     .onRequest("hold", request -> RpcWork.async(cancellation -> {
                         assertThat(release.await(60, TimeUnit.SECONDS)).as("the permit is released").isTrue();
                         return null;
                     }))
                     .onRequest("work", request -> RpcWork.async(cancellation -> {
                         order.add(request.id().toString());
                         return null;
                     }))
                     .build()) {
            endpoint.start();
            peer.send("{\"jsonrpc\":\"2.0\",\"id\":0,\"method\":\"hold\"}");
            // The pauses spread the waits over time. They decide nothing: the order has to hold for every timing.
            for (int id = 1; id <= 9; id++) {
                peer.send("{\"jsonrpc\":\"2.0\",\"id\":" + id + ",\"method\":\"work\"}");
                LockSupport.parkNanos(TimeUnit.MILLISECONDS.toNanos(13));
            }
            release.countDown();
            for (int index = 0; index <= 9; index++) {
                assertThat(response(peer.next()).error()).isNull();
            }

            assertThat(order).containsExactly("1", "2", "3", "4", "5", "6", "7", "8", "9");
        } finally {
            release.countDown();
        }
    }

    @Test
    @DisplayName("executor rejection becomes an isolated internal error and direct execution works")
    void supportsExecutorOverload() throws Exception {
        final RecordingTrace trace = new RecordingTrace();
        final CountDownLatch handlerTraceEntered = new CountDownLatch(1);
        final CountDownLatch releaseHandlerTrace = new CountDownLatch(1);
        final RpcTraceListener delayedTrace = event -> {
            if (event.problem() == RpcCodes.HANDLER_FAILED) {
                handlerTraceEntered.countDown();
                try {
                    assertThat(releaseHandlerTrace.await(60, TimeUnit.SECONDS))
                            .as("handler-failure trace released")
                            .isTrue();
                } catch (final InterruptedException exception) {
                    Thread.currentThread().interrupt();
                    throw new AssertionError("interrupted while holding handler-failure trace", exception);
                }
            }
            trace.event(event);
        };
        final InMemoryTransport.Pair pair = InMemoryTransport.pair();
        try (RawPeer peer = new RawPeer(pair.right());
             JsonRpcEndpoint endpoint = JsonRpcEndpoint.builder(pair.left())
                     .trace(delayedTrace)
                     .onRequest("direct", request -> RpcWork.async(
                             cancellation -> new JsonString(Thread.currentThread().getName()), Runnable::run))
                     .onRequest("reject", request -> RpcWork.async(cancellation -> JsonObject.empty(), command -> {
                         throw new RejectedExecutionException("no");
                     }))
                     .build()) {
            endpoint.start();
            peer.send("{\"jsonrpc\":\"2.0\",\"id\":1,\"method\":\"direct\"}");
            final RpcResponse direct = response(peer.next());
            peer.send("{\"jsonrpc\":\"2.0\",\"id\":2,\"method\":\"reject\"}");
            final RpcResponse rejected = response(peer.next());
            try {
                assertThat(handlerTraceEntered.await(60, TimeUnit.SECONDS))
                        .as("handler-failure trace callback entered")
                        .isTrue();
                releaseHandlerTrace.countDown();
                trace.awaitSize(4);
                assertAll(
                        () -> assertThat(((JsonString) direct.result()).value())
                                .startsWith("aether-rpc-endpoint-work-"),
                        () -> assertThat(rejected.error().code()).isEqualTo(-32603),
                        () -> assertThat(trace.problems()).extracting(event -> event.problem())
                                .contains(RpcCodes.HANDLER_FAILED));
            } finally {
                releaseHandlerTrace.countDown();
            }
        }
    }

    @Test
    @DisplayName("a throwing trace listener cannot change request handling")
    void isolatesTraceListener() throws Exception {
        final InMemoryTransport.Pair pair = InMemoryTransport.pair();
        try (RawPeer peer = new RawPeer(pair.right());
             JsonRpcEndpoint endpoint = JsonRpcEndpoint.builder(pair.left())
                     .trace(event -> {
                         throw new IllegalStateException("trace failed");
                     })
                     .fallbackRequest(request -> RpcWork.result(JsonObject.empty()))
                     .build()) {
            endpoint.start();
            peer.send("{\"jsonrpc\":\"2.0\",\"id\":1,\"method\":\"m\"}");
            assertThat(response(peer.next()).result()).isEqualTo(JsonObject.empty());
            assertThat(endpoint.state()).isSameAs(EndpointState.RUNNING);
        }
    }

    @Test
    @DisplayName("ordinary trace events retain exact UTF-8 byte counts and monotonic per-thread timestamps")
    void tracesMessageBytesAndTimes() throws Exception {
        final RecordingTrace trace = new RecordingTrace();
        final InMemoryTransport.Pair pair = InMemoryTransport.pair();
        try (RawPeer peer = new RawPeer(pair.right());
             JsonRpcEndpoint endpoint = JsonRpcEndpoint.builder(pair.left())
                     .trace(trace)
                     .onRequest("echo", request -> RpcWork.result(request.params()))
                     .build()) {
            endpoint.start();
            final String firstPayload = "{\"jsonrpc\":\"2.0\",\"id\":1,\"method\":\"echo\","
                    + "\"params\":{\"text\":\"é\"}}";
            final String secondPayload = "{\"jsonrpc\":\"2.0\",\"id\":2,\"method\":\"echo\","
                    + "\"params\":{\"text\":\"two\"}}";
            peer.send(firstPayload);
            final String firstResponse = peer.next();
            peer.send(secondPayload);
            final String secondResponse = peer.next();
            trace.awaitSize(4);

            final List<RpcTraceEvent> incoming = trace.events().stream()
                    .filter(event -> event.direction() == RpcTraceEvent.Direction.IN)
                    .toList();
            final List<RpcTraceEvent> outgoing = trace.events().stream()
                    .filter(event -> event.direction() == RpcTraceEvent.Direction.OUT)
                    .toList();
            assertAll(
                    () -> assertThat(incoming).extracting(RpcTraceEvent::bytes).containsExactly(
                            firstPayload.getBytes(StandardCharsets.UTF_8).length,
                            secondPayload.getBytes(StandardCharsets.UTF_8).length),
                    () -> assertThat(outgoing).extracting(RpcTraceEvent::bytes).containsExactly(
                            firstResponse.getBytes(StandardCharsets.UTF_8).length,
                            secondResponse.getBytes(StandardCharsets.UTF_8).length),
                    () -> assertThat(incoming.get(1).nanoTime()).isGreaterThanOrEqualTo(
                            incoming.get(0).nanoTime()),
                    () -> assertThat(outgoing.get(1).nanoTime()).isGreaterThanOrEqualTo(
                            outgoing.get(0).nanoTime()),
                    () -> assertThat(trace.events()).allSatisfy(event -> assertAll(
                            () -> assertThat(event.message()).isNotNull(),
                            () -> assertThat(event.problem()).isNull(),
                            () -> assertThat(event.detail()).isNull())));
        }
    }

    @Test
    @DisplayName("the inbound byte budget backpressures later fast-path messages until dispatch advances")
    void appliesInboundByteBudget() throws Exception {
        final CountDownLatch entered = new CountDownLatch(1);
        final CountDownLatch release = new CountDownLatch(1);
        final InMemoryTransport.Pair pair = InMemoryTransport.pair();
        try (RawPeer peer = new RawPeer(pair.right());
             JsonRpcEndpoint endpoint = JsonRpcEndpoint.builder(pair.left())
                     .inboundQueueBytes(1)
                     .fallbackRequest(request -> {
                         if (request.id().toString().equals("1")) {
                             entered.countDown();
                             try {
                                 assertThat(release.await(60, TimeUnit.SECONDS))
                                         .as("byte-budget dispatcher released")
                                         .isTrue();
                             } catch (final InterruptedException exception) {
                                 Thread.currentThread().interrupt();
                                 throw new AssertionError(
                                         "interrupted while blocking byte-budget dispatcher", exception);
                             }
                         }
                         return RpcWork.result(JsonObject.empty());
                     })
                     .build()) {
            endpoint.start();
            peer.send("{\"jsonrpc\":\"2.0\",\"id\":1,\"method\":\"m\"}");
            assertThat(entered.await(60, TimeUnit.SECONDS)).isTrue();
            peer.send("{\"jsonrpc\":\"2.0\",\"id\":2,\"method\":\"m\"}");
            peer.send("{\"jsonrpc\":\"2.0\",\"id\":3,\"method\":\"m\"}");
            peer.send("{\"jsonrpc\":\"2.0\",\"id\":9,\"method\":\"$/heartbeat\"}");
            peer.assertSilentFor(Duration.ofMillis(100));

            release.countDown();
            final List<String> ids = new ArrayList<>();
            for (int index = 0; index < 4; index++) {
                ids.add(response(peer.next()).id().toString());
            }
            assertThat(ids).containsExactlyInAnyOrder("1", "2", "3", "9");
        } finally {
            release.countDown();
        }
    }

    @Test
    @DisplayName("outgoing request and notification parameters reject scalar JSON values")
    void validatesOutgoingParameters() throws Exception {
        final InMemoryTransport.Pair pair = InMemoryTransport.pair();
        try (JsonRpcEndpoint endpoint = JsonRpcEndpoint.builder(pair.left()).build()) {
            endpoint.start();
            assertAll(
                    () -> assertThatIllegalArgumentException().isThrownBy(
                            () -> endpoint.request("m", de.splatgames.aether.nodes.json.JsonNull.INSTANCE)),
                    () -> assertThatIllegalArgumentException().isThrownBy(
                            () -> endpoint.notify("m", new JsonString("x"))));
        } finally {
            pair.right().close();
        }
    }

    /**
     * Decodes one exact raw response payload.
     *
     * @param json the complete response JSON
     * @return the valid response
     */
    @NotNull
    private static RpcResponse response(@NotNull final String json) {
        final DecodedMessage decoded = JsonRpcMessages.fromJson(Json.parse(json));
        assertThat(decoded.isValid()).isTrue();
        assertThat(decoded.message()).isInstanceOf(RpcResponse.class);
        return (RpcResponse) decoded.message();
    }
}
