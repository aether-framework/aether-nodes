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

import de.splatgames.aether.nodes.control.CancellationSource;
import de.splatgames.aether.nodes.json.Json;
import de.splatgames.aether.nodes.json.JsonObject;
import de.splatgames.aether.nodes.json.rpc.DecodedMessage;
import de.splatgames.aether.nodes.json.rpc.JsonRpcMessages;
import de.splatgames.aether.nodes.json.rpc.RpcCodes;
import de.splatgames.aether.nodes.json.rpc.RpcRequest;
import de.splatgames.aether.nodes.json.rpc.RpcResponse;
import de.splatgames.aether.nodes.json.rpc.transport.FramingException;
import de.splatgames.aether.nodes.json.rpc.transport.InMemoryTransport;
import de.splatgames.aether.nodes.json.rpc.transport.StreamTransport;
import de.splatgames.aether.nodes.json.rpc.transport.RejectedFrameException;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.PipedInputStream;
import java.io.PipedOutputStream;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies endpoint state transitions, first-wins termination, transport failures, and bounded close paths.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class JsonRpcEndpointLifecycleTest {

    @Test
    @DisplayName("closing a new endpoint closes its transport and completes termination before return")
    void closesBeforeStart() throws Exception {
        final InMemoryTransport.Pair pair = InMemoryTransport.pair();
        final JsonRpcEndpoint endpoint = JsonRpcEndpoint.builder(pair.left()).name("new").build();
        final CompletableFuture<EndpointTermination> copy = endpoint.termination();
        final CompletableFuture<EndpointTermination> independent = endpoint.termination();
        copy.complete(new EndpointTermination(TerminationReason.FATAL_ERROR, null));

        endpoint.close();

        assertAll(
                () -> assertThat(endpoint.state()).isSameAs(EndpointState.CLOSED),
                () -> assertThat(endpoint.toString()).isEqualTo("JsonRpcEndpoint[name=new, state=CLOSED]"),
                () -> assertThat(independent.get(60, TimeUnit.SECONDS).reason())
                        .isSameAs(TerminationReason.CLOSED_LOCALLY),
                () -> assertThat(pair.right().receive()).isNull());
        pair.right().close();
    }

    @Test
    @DisplayName("operations enforce running state and start is single-use")
    void enforcesLifecycle() throws Exception {
        final InMemoryTransport.Pair pair = InMemoryTransport.pair();
        try (JsonRpcEndpoint endpoint = JsonRpcEndpoint.builder(pair.left()).name("life").build()) {
            assertAll(
                    () -> assertThatThrownBy(() -> endpoint.request("m", null))
                            .isInstanceOf(IllegalStateException.class).hasMessage("endpoint life is NEW"),
                    () -> assertThatThrownBy(() -> endpoint.notify("n", null))
                            .isInstanceOf(IllegalStateException.class).hasMessage("endpoint life is NEW"));
            endpoint.start();
            assertThat(endpoint.state()).isSameAs(EndpointState.RUNNING);
            assertThatThrownBy(endpoint::start)
                    .isInstanceOf(IllegalStateException.class)
                    .hasMessage("endpoint life cannot start in state RUNNING");
        }
        assertAll(
                () -> assertThatThrownBy(JsonRpcEndpointLifecycleTest::endpointRequestAfterClose)
                        .isInstanceOf(IllegalStateException.class),
                () -> assertThat(pair.right().receive()).isNull());
        pair.right().close();
    }

    @Test
    @DisplayName("clean peer end produces PEER_CLOSED without a cause")
    void observesPeerClosure() throws Exception {
        final InMemoryTransport.Pair pair = InMemoryTransport.pair();
        try (JsonRpcEndpoint endpoint = JsonRpcEndpoint.builder(pair.left()).build()) {
            endpoint.start();
            pair.right().close();

            final EndpointTermination termination = endpoint.termination().get(60, TimeUnit.SECONDS);

            assertAll(
                    () -> assertThat(termination.reason()).isSameAs(TerminationReason.PEER_CLOSED),
                    () -> assertThat(termination.cause()).isNull(),
                    () -> assertThat(endpoint.state()).isSameAs(EndpointState.CLOSED));
        }
    }

    @Test
    @DisplayName("checked and unchecked receive failures preserve TRANSPORT_FAILED causes")
    void preservesReceiveFailure() throws Exception {
        final IOException checked = new IOException("read failed");
        final FakeTransport firstTransport = new FakeTransport();
        firstTransport.receiveFailure(checked);
        try (JsonRpcEndpoint endpoint = JsonRpcEndpoint.builder(firstTransport).build()) {
            endpoint.start();
            final EndpointTermination termination = endpoint.termination().get(60, TimeUnit.SECONDS);
            assertAll(
                    () -> assertThat(termination.reason()).isSameAs(TerminationReason.TRANSPORT_FAILED),
                    () -> assertThat(termination.cause()).isSameAs(checked));
        }

        final IllegalStateException unchecked = new IllegalStateException("broken transport");
        final FakeTransport secondTransport = new FakeTransport();
        secondTransport.receiveFailure(unchecked);
        try (JsonRpcEndpoint endpoint = JsonRpcEndpoint.builder(secondTransport).build()) {
            endpoint.start();
            final EndpointTermination termination = endpoint.termination().get(60, TimeUnit.SECONDS);
            assertAll(
                    () -> assertThat(termination.reason()).isSameAs(TerminationReason.TRANSPORT_FAILED),
                    () -> assertThat(termination.cause()).isSameAs(unchecked));
        }
    }

    @Test
    @DisplayName("a rejected frame is answered and the reader continues with the next request")
    void recoversFromRejectedFrame() throws Exception {
        final FakeTransport transport = new FakeTransport();
        final RecordingTrace trace = new RecordingTrace();
        transport.receiveFailure(new RejectedFrameException(
                RpcCodes.MESSAGE_TOO_LARGE, "message too large", 70_000_000L));
        transport.receivePayload(
                "{\"jsonrpc\":\"2.0\",\"id\":1,\"method\":\"ping\"}"
                        .getBytes(StandardCharsets.UTF_8));
        try (JsonRpcEndpoint endpoint = JsonRpcEndpoint.builder(transport)
                .trace(trace)
                .fallbackRequest(request -> RpcWork.result(JsonObject.empty()))
                .build()) {
            endpoint.start();
            final byte[] rejectedBytes = transport.sent(Duration.ofSeconds(60));
            final byte[] resultBytes = transport.sent(Duration.ofSeconds(60));
            final RpcResponse rejected = response(new String(
                    java.util.Objects.requireNonNull(rejectedBytes, "rejected response"), StandardCharsets.UTF_8));
            final RpcResponse result = response(new String(
                    java.util.Objects.requireNonNull(resultBytes, "result response"), StandardCharsets.UTF_8));

            assertAll(
                    () -> assertThat(rejected.error().code()).isEqualTo(-32700),
                    () -> assertThat(rejected.error().message()).isEqualTo("message too large"),
                    () -> assertThat(result.id().toString()).isEqualTo("1"),
                    () -> assertThat(result.result()).isEqualTo(JsonObject.empty()),
                    () -> assertThat(endpoint.state()).isSameAs(EndpointState.RUNNING),
                    () -> assertThat(trace.problems()).extracting(RpcTraceEvent::problem)
                            .contains(RpcCodes.MESSAGE_TOO_LARGE),
                    () -> assertThat(trace.problems())
                            .filteredOn(event -> event.problem() == RpcCodes.MESSAGE_TOO_LARGE)
                            .extracting(RpcTraceEvent::bytes)
                            .containsExactly(70_000_000));
        }
    }

    @Test
    @DisplayName("a real stream transport exposes rejected charset bytes in the endpoint trace")
    void tracesStreamTransportRejectedCharsetBytes() throws Exception {
        final PipedInputStream input = new PipedInputStream(1_024);
        final PipedOutputStream peer = new PipedOutputStream(input);
        final RecordingTrace trace = new RecordingTrace();
        try (JsonRpcEndpoint endpoint = JsonRpcEndpoint.builder(StreamTransport.of(input, new ByteArrayOutputStream()))
                .trace(trace)
                .build()) {
            endpoint.start();
            peer.write("Content-Type: x; charset=latin1\r\nContent-Length: 2\r\n\r\n{}"
                    .getBytes(StandardCharsets.US_ASCII));
            peer.flush();
            trace.awaitSize(1);

            final RpcTraceEvent rejected = trace.problems().getFirst();
            assertAll(
                    () -> assertThat(rejected.problem()).isSameAs(RpcCodes.UNSUPPORTED_CHARSET),
                    () -> assertThat(rejected.bytes()).isEqualTo(2),
                    () -> assertThat(rejected.detail()).isEqualTo("unsupported message charset `latin1`"));
            peer.close();
            assertThat(endpoint.termination().get(60, TimeUnit.SECONDS).reason())
                    .isSameAs(TerminationReason.PEER_CLOSED);
        } finally {
            peer.close();
        }
    }

    @Test
    @DisplayName("an unrecoverable framing failure is preserved as the transport termination cause")
    void preservesFramingFailure() throws Exception {
        final FramingException failure = new FramingException(RpcCodes.MALFORMED_FRAME, "bad frame");
        final FakeTransport transport = new FakeTransport();
        final RecordingTrace trace = new RecordingTrace();
        transport.receiveFailure(failure);
        try (JsonRpcEndpoint endpoint = JsonRpcEndpoint.builder(transport).trace(trace).build()) {
            endpoint.start();

            final EndpointTermination termination = endpoint.termination().get(60, TimeUnit.SECONDS);

            assertAll(
                    () -> assertThat(termination.reason()).isSameAs(TerminationReason.TRANSPORT_FAILED),
                    () -> assertThat(termination.cause()).isSameAs(failure),
                    () -> assertThat(trace.problems()).singleElement().satisfies(event -> assertAll(
                            () -> assertThat(event.problem()).isSameAs(RpcCodes.MALFORMED_FRAME),
                            () -> assertThat(event.bytes()).isZero())));
        }
    }

    @Test
    @DisplayName("writer failure terminates the endpoint and fails a pending call with the same reason")
    void preservesWriterFailure() throws Exception {
        final IOException failure = new IOException("send failed");
        final FakeTransport transport = new FakeTransport();
        transport.failSendsWith(failure);
        try (JsonRpcEndpoint endpoint = JsonRpcEndpoint.builder(transport).build()) {
            endpoint.start();
            final OutgoingRequest call = endpoint.request("m", null);

            final EndpointTermination termination = endpoint.termination().get(60, TimeUnit.SECONDS);

            assertAll(
                    () -> assertThat(termination.reason()).isSameAs(TerminationReason.TRANSPORT_FAILED),
                    () -> assertThat(termination.cause()).isSameAs(failure),
                    () -> assertThatThrownBy(() -> call.result().get(60, TimeUnit.SECONDS))
                            .isInstanceOf(ExecutionException.class)
                            .hasCauseInstanceOf(EndpointClosedException.class));
        }
    }

    @Test
    @DisplayName("close from a handler returns without self-deadlock and its response is drained")
    void closesFromHandler() throws Exception {
        final InMemoryTransport.Pair pair = InMemoryTransport.pair();
        try (JsonRpcEndpoint server = JsonRpcEndpoint.builder(pair.left())
                .onRequest("stop", request -> {
                    request.endpoint().close();
                    return RpcWork.result(JsonObject.empty());
                })
                .build();
             JsonRpcEndpoint client = JsonRpcEndpoint.builder(pair.right()).build()) {
            server.start();
            client.start();

            final Object result = client.request("stop", null).result().get(60, TimeUnit.SECONDS);
            final EndpointTermination termination = server.termination().get(60, TimeUnit.SECONDS);

            assertAll(
                    () -> assertThat(result).isEqualTo(JsonObject.empty()),
                    () -> assertThat(termination.reason()).isSameAs(TerminationReason.CLOSED_LOCALLY));
        }
    }

    @Test
    @DisplayName("close from asynchronous executor work returns without waiting and drains its response")
    void closesFromAsynchronousExecutorWork() throws Exception {
        final ExecutorService executor = Executors.newSingleThreadExecutor(
                Thread.ofPlatform().name("rpc-close-executor").factory());
        final InMemoryTransport.Pair pair = InMemoryTransport.pair();
        try (RawPeer peer = new RawPeer(pair.right());
             JsonRpcEndpoint endpoint = JsonRpcEndpoint.builder(pair.left())
                     .closeTimeout(Duration.ofSeconds(2))
                     .onRequest("stop", request -> RpcWork.async(cancellation -> {
                         request.endpoint().close();
                         return JsonObject.empty();
                     }, executor))
                     .build()) {
            endpoint.start();
            peer.send("{\"jsonrpc\":\"2.0\",\"id\":1,\"method\":\"stop\"}");

            final RpcResponse response = response(peer.next());
            final EndpointTermination termination = endpoint.termination().get(60, TimeUnit.SECONDS);

            assertAll(
                    () -> assertThat(response.id().toString()).isEqualTo("1"),
                    () -> assertThat(response.result()).isEqualTo(JsonObject.empty()),
                    () -> assertThat(termination.reason()).isSameAs(TerminationReason.CLOSED_LOCALLY));
        } finally {
            executor.shutdownNow();
            assertThat(executor.awaitTermination(60, TimeUnit.SECONDS)).isTrue();
        }
    }

    @Test
    @DisplayName("two concurrent external close calls observe one completed termination")
    void closesConcurrently() throws Exception {
        final CountDownLatch ready = new CountDownLatch(2);
        final CountDownLatch start = new CountDownLatch(1);
        final InMemoryTransport.Pair pair = InMemoryTransport.pair();
        final JsonRpcEndpoint endpoint = JsonRpcEndpoint.builder(pair.left()).build();
        endpoint.start();
        final Runnable close = () -> {
            ready.countDown();
            try {
                if (!start.await(60, TimeUnit.SECONDS)) {
                    throw new AssertionError("concurrent close start was not released");
                }
            } catch (final InterruptedException exception) {
                Thread.currentThread().interrupt();
                throw new AssertionError("concurrent close was interrupted", exception);
            }
            endpoint.close();
        };
        final Thread first = Thread.ofVirtual().unstarted(close);
        final Thread second = Thread.ofVirtual().unstarted(close);
        first.start();
        second.start();
        try {
            assertThat(ready.await(60, TimeUnit.SECONDS)).isTrue();
            start.countDown();
            first.join(Duration.ofSeconds(60));
            second.join(Duration.ofSeconds(60));

            assertAll(
                    () -> assertThat(first.isAlive()).isFalse(),
                    () -> assertThat(second.isAlive()).isFalse(),
                    () -> assertThat(endpoint.termination().get(60, TimeUnit.SECONDS).reason())
                            .isSameAs(TerminationReason.CLOSED_LOCALLY),
                    () -> assertThat(endpoint.state()).isSameAs(EndpointState.CLOSED));
        } finally {
            start.countDown();
            endpoint.close();
            pair.right().close();
        }
    }

    @Test
    @Timeout(value = 60, unit = TimeUnit.SECONDS)
    @DisplayName("close respects its dispatcher timeout when an ordered handler is blocked")
    void boundsBlockedDispatcherClose() throws Exception {
        final CountDownLatch entered = new CountDownLatch(1);
        final CountDownLatch release = new CountDownLatch(1);
        final InMemoryTransport.Pair pair = InMemoryTransport.pair();
        try (RawPeer peer = new RawPeer(pair.right());
             JsonRpcEndpoint endpoint = JsonRpcEndpoint.builder(pair.left())
                     .closeTimeout(Duration.ofMillis(100))
                     .onRequest("block", request -> {
                         entered.countDown();
                         try {
                             release.await(60, TimeUnit.SECONDS);
                         } catch (final InterruptedException exception) {
                             Thread.currentThread().interrupt();
                         }
                         return RpcWork.result(null);
                     })
                     .build()) {
            endpoint.start();
            peer.send("{\"jsonrpc\":\"2.0\",\"id\":1,\"method\":\"block\"}");
            assertThat(entered.await(60, TimeUnit.SECONDS)).isTrue();
            final Thread closer = Thread.ofVirtual().start(endpoint::close);
            try {
                closer.join(Duration.ofSeconds(60));
                assertAll(
                        () -> assertThat(closer.isAlive()).isFalse(),
                        () -> assertThat(endpoint.state()).isSameAs(EndpointState.CLOSED));
            } finally {
                release.countDown();
            }
        }
    }

    @Test
    @Timeout(value = 60, unit = TimeUnit.SECONDS)
    @DisplayName("termination cancels active work and drains queued requests as cancellation errors")
    void cancelsWorkAndDrainsQueuedRequests() throws Exception {
        final CountDownLatch activeStarted = new CountDownLatch(1);
        final CountDownLatch activeCancelled = new CountDownLatch(1);
        final CountDownLatch blockEntered = new CountDownLatch(1);
        final CountDownLatch queuedRead = new CountDownLatch(1);
        final CountDownLatch releaseBlock = new CountDownLatch(1);
        final InMemoryTransport.Pair pair = InMemoryTransport.pair();
        try (RawPeer peer = new RawPeer(pair.right());
             JsonRpcEndpoint endpoint = JsonRpcEndpoint.builder(pair.left())
                     .trace(event -> {
                         if (event.message() instanceof RpcRequest request
                                 && request.id().toString().equals("3")) {
                             queuedRead.countDown();
                         }
                     })
                     .onRequest("active", request -> RpcWork.async(cancellation -> {
                         activeStarted.countDown();
                         // Sleeping rather than spinning releases the carrier: with one carrier a spinning virtual
                         // thread would starve the virtual thread that closes the endpoint.
                         final long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(2);
                         while (!cancellation.isCancelled() && System.nanoTime() - deadline < 0) {
                             Thread.sleep(1);
                         }
                         if (cancellation.isCancelled()) {
                             activeCancelled.countDown();
                         }
                         cancellation.checkCancelled();
                         return JsonObject.empty();
                     }))
                     .onRequest("block", request -> {
                         blockEntered.countDown();
                         try {
                             releaseBlock.await(60, TimeUnit.SECONDS);
                         } catch (final InterruptedException exception) {
                             Thread.currentThread().interrupt();
                         }
                         return RpcWork.result(JsonObject.empty());
                     })
                     .onRequest("queued", request -> RpcWork.result(JsonObject.empty()))
                     .build()) {
            endpoint.start();
            peer.send("{\"jsonrpc\":\"2.0\",\"id\":1,\"method\":\"active\"}");
            assertThat(activeStarted.await(60, TimeUnit.SECONDS)).isTrue();
            peer.send("{\"jsonrpc\":\"2.0\",\"id\":2,\"method\":\"block\"}");
            assertThat(blockEntered.await(60, TimeUnit.SECONDS)).isTrue();
            peer.send("{\"jsonrpc\":\"2.0\",\"id\":3,\"method\":\"queued\"}");
            assertThat(queuedRead.await(60, TimeUnit.SECONDS)).isTrue();

            final Thread closer = Thread.ofVirtual().start(endpoint::close);
            assertThat(activeCancelled.await(60, TimeUnit.SECONDS)).isTrue();
            final RpcResponse activeResponse = response(peer.next());
            releaseBlock.countDown();
            closer.join(Duration.ofSeconds(60));
            assertThat(closer.isAlive()).isFalse();

            final Map<String, RpcResponse> responses = new HashMap<>();
            responses.put(activeResponse.id().toString(), activeResponse);
            for (int index = 0; index < 2; index++) {
                final RpcResponse response = response(peer.next());
                responses.put(response.id().toString(), response);
            }
            assertAll(
                    () -> assertThat(responses.get("1").error().code()).isEqualTo(-32800),
                    () -> assertThat(responses.get("2").result()).isEqualTo(JsonObject.empty()),
                    () -> assertThat(responses.get("3").error().code()).isEqualTo(-32800),
                    () -> assertThat(endpoint.inflightCount()).isZero(),
                    () -> assertThat(endpoint.openRequestSources()).isZero());
        } finally {
            releaseBlock.countDown();
        }
    }

    @Test
    @Timeout(value = 60, unit = TimeUnit.SECONDS)
    @DisplayName("a registered request that termination keeps out of the queue is answered as cancelled")
    void answersRequestRefusedByStoppedQueue() throws Exception {
        final CountDownLatch blockEntered = new CountDownLatch(1);
        final CountDownLatch releaseBlock = new CountDownLatch(1);
        final AtomicReference<JsonRpcEndpoint> reference = new AtomicReference<>();
        final AtomicInteger queuedCalls = new AtomicInteger();
        final InMemoryTransport.Pair pair = InMemoryTransport.pair();
        try (RawPeer peer = new RawPeer(pair.right());
             JsonRpcEndpoint endpoint = JsonRpcEndpoint.builder(pair.left())
                     .trace(event -> {
                         // Closing from the reader's own trace callback stops the queue after request 2 is registered
                         // and before the reader offers it; close returns at once on an endpoint thread.
                         if (event.direction() == RpcTraceEvent.Direction.IN
                                 && event.message() instanceof RpcRequest request
                                 && request.id().toString().equals("2")) {
                             java.util.Objects.requireNonNull(reference.get(), "endpoint").close();
                         }
                     })
                     .onRequest("block", request -> {
                         blockEntered.countDown();
                         try {
                             releaseBlock.await(60, TimeUnit.SECONDS);
                         } catch (final InterruptedException exception) {
                             Thread.currentThread().interrupt();
                         }
                         return RpcWork.result(JsonObject.empty());
                     })
                     .onRequest("queued", request -> {
                         queuedCalls.incrementAndGet();
                         return RpcWork.result(JsonObject.empty());
                     })
                     .build()) {
            reference.set(endpoint);
            endpoint.start();
            peer.send("{\"jsonrpc\":\"2.0\",\"id\":1,\"method\":\"block\"}");
            assertThat(blockEntered.await(60, TimeUnit.SECONDS)).isTrue();
            peer.send("{\"jsonrpc\":\"2.0\",\"id\":2,\"method\":\"queued\"}");

            final RpcResponse refused = response(peer.next());
            releaseBlock.countDown();

            assertAll(
                    () -> assertThat(refused.id().toString()).isEqualTo("2"),
                    () -> assertThat(refused.error()).isNotNull(),
                    () -> assertThat(refused.error().code()).isEqualTo(-32800),
                    () -> assertThat(refused.error().message()).isEqualTo("request cancelled"),
                    () -> assertThat(queuedCalls).hasValue(0),
                    () -> assertThat(endpoint.termination().get(60, TimeUnit.SECONDS).reason())
                            .isSameAs(TerminationReason.CLOSED_LOCALLY),
                    () -> assertThat(endpoint.inflightCount()).isZero(),
                    () -> assertThat(endpoint.openRequestSources()).isZero());
        } finally {
            releaseBlock.countDown();
        }
    }

    @Test
    @Timeout(value = 60, unit = TimeUnit.SECONDS)
    @DisplayName("close drains dispatched asynchronous work before stopping the writer")
    void drainsDispatchedAsynchronousWorkBeforeStoppingWriter() throws Exception {
        final CountDownLatch activeStarted = new CountDownLatch(1);
        final CountDownLatch activeCancelled = new CountDownLatch(1);
        final CountDownLatch dispatched = new CountDownLatch(2);
        final CountDownLatch releaseResponse = new CountDownLatch(1);
        final InMemoryTransport.Pair pair = InMemoryTransport.pair();
        try (RawPeer peer = new RawPeer(pair.right());
             JsonRpcEndpoint endpoint = JsonRpcEndpoint.builder(pair.left())
                     .maxConcurrentWork(1)
                     .onRequest("work", request -> {
                         dispatched.countDown();
                         return RpcWork.async(cancellation -> {
                             activeStarted.countDown();
                             // Sleeping rather than spinning releases the carrier: with one carrier a spinning virtual
                             // thread would starve the virtual thread that closes the endpoint.
                             final long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(2);
                             while (!cancellation.isCancelled() && System.nanoTime() - deadline < 0) {
                                 Thread.sleep(1);
                             }
                             if (cancellation.isCancelled()) {
                                 activeCancelled.countDown();
                             }
                             if (!releaseResponse.await(60, TimeUnit.SECONDS)) {
                                 throw new AssertionError("test did not release cancelled work");
                             }
                             cancellation.checkCancelled();
                             return JsonObject.empty();
                         });
                     })
                     .build()) {
            endpoint.start();
            peer.send("{\"jsonrpc\":\"2.0\",\"id\":1,\"method\":\"work\"}");
            assertThat(activeStarted.await(60, TimeUnit.SECONDS)).isTrue();
            peer.send("{\"jsonrpc\":\"2.0\",\"id\":2,\"method\":\"work\"}");
            assertThat(dispatched.await(60, TimeUnit.SECONDS)).isTrue();
            final Thread closer = Thread.ofVirtual().start(endpoint::close);
            try {
                assertThat(activeCancelled.await(60, TimeUnit.SECONDS)).isTrue();
                closer.join(Duration.ofMillis(100));
                assertThat(closer.isAlive()).isTrue();
                releaseResponse.countDown();
                closer.join(Duration.ofSeconds(60));
                assertThat(closer.isAlive()).isFalse();
            } finally {
                releaseResponse.countDown();
                closer.interrupt();
                closer.join(Duration.ofSeconds(60));
            }

            final Map<String, RpcResponse> responses = new HashMap<>();
            for (int index = 0; index < 2; index++) {
                final RpcResponse response = response(peer.next());
                responses.put(response.id().toString(), response);
            }
            assertAll(
                    () -> assertThat(responses.get("1").error().code()).isEqualTo(-32800),
                    () -> assertThat(responses.get("2").error().code()).isEqualTo(-32800),
                    () -> assertThat(endpoint.inflightCount()).isZero());
        }
    }

    @Test
    @Timeout(value = 60, unit = TimeUnit.SECONDS)
    @DisplayName("close from a termination trace callback returns without deadlock")
    void closesFromTerminationTraceCallback() throws Exception {
        final AtomicReference<JsonRpcEndpoint> reference = new AtomicReference<>();
        final InMemoryTransport.Pair pair = InMemoryTransport.pair();
        final JsonRpcEndpoint endpoint = JsonRpcEndpoint.builder(pair.left())
                .closeTimeout(Duration.ofMillis(100))
                .trace(event -> {
                    if (event.problem() == RpcCodes.PENDING_REQUESTS_ABANDONED) {
                        java.util.Objects.requireNonNull(reference.get(), "endpoint").close();
                    }
                })
                .build();
        reference.set(endpoint);
        try (RawPeer peer = new RawPeer(pair.right())) {
            endpoint.start();
            endpoint.request("pending", null);
            peer.next();
            final Thread closer = Thread.ofVirtual().start(endpoint::close);
            try {
                closer.join(Duration.ofMillis(500));
                assertThat(closer.isAlive()).isFalse();
            } finally {
                closer.interrupt();
                closer.join(Duration.ofSeconds(60));
            }
        } finally {
            endpoint.close();
        }
    }

    @Test
    @Timeout(value = 60, unit = TimeUnit.SECONDS)
    @DisplayName("close from a local-cancellation listener returns without deadlock")
    void closesFromLocalCancellationListener() throws Exception {
        final AtomicReference<JsonRpcEndpoint> reference = new AtomicReference<>();
        final AtomicReference<CancellationSource> listenerSource = new AtomicReference<>();
        final CountDownLatch listenerInstalled = new CountDownLatch(1);
        final InMemoryTransport.Pair pair = InMemoryTransport.pair();
        final JsonRpcEndpoint endpoint = JsonRpcEndpoint.builder(pair.left())
                .closeTimeout(Duration.ofMillis(100))
                .onRequest("listen", request -> {
                    final CancellationSource source = CancellationSource.linkedTo(request.cancellation());
                    source.onCancel(() -> {
                        java.util.Objects.requireNonNull(reference.get(), "endpoint").close();
                    });
                    listenerSource.set(source);
                    listenerInstalled.countDown();
                    return RpcWork.async(cancellation -> {
                        while (!cancellation.isCancelled()) {
                            Thread.onSpinWait();
                        }
                        cancellation.checkCancelled();
                        return JsonObject.empty();
                    });
                })
                .build();
        reference.set(endpoint);
        try (RawPeer peer = new RawPeer(pair.right())) {
            endpoint.start();
            peer.send("{\"jsonrpc\":\"2.0\",\"id\":1,\"method\":\"listen\"}");
            assertThat(listenerInstalled.await(60, TimeUnit.SECONDS)).isTrue();
            final Thread closer = Thread.ofVirtual().start(endpoint::close);
            try {
                closer.join(Duration.ofMillis(500));
                assertThat(closer.isAlive()).isFalse();
            } finally {
                closer.interrupt();
                closer.join(Duration.ofSeconds(60));
            }
        } finally {
            endpoint.close();
            final CancellationSource source = listenerSource.get();
            if (source != null) {
                source.close();
            }
        }
    }

    @Test
    @Timeout(value = 60, unit = TimeUnit.SECONDS)
    @DisplayName("termination finishes and fails pending calls after the shutdown trace listener throws an error")
    void finishesAfterShutdownTraceListenerError() throws Exception {
        final CountDownLatch traced = new CountDownLatch(1);
        final InMemoryTransport.Pair pair = InMemoryTransport.pair();
        try (RawPeer peer = new RawPeer(pair.right());
             JsonRpcEndpoint endpoint = JsonRpcEndpoint.builder(pair.left())
                     .trace(event -> {
                         if (event.problem() == RpcCodes.PENDING_REQUESTS_ABANDONED) {
                             traced.countDown();
                             throw new AssertionError("trace listener failed");
                         }
                     })
                     .build()) {
            endpoint.start();
            final OutgoingRequest call = endpoint.request("pending", null);
            peer.next();

            endpoint.close();

            assertAll(
                    () -> assertThat(traced.getCount()).isZero(),
                    () -> assertThat(endpoint.state()).isSameAs(EndpointState.CLOSED),
                    () -> assertThat(endpoint.termination().get(60, TimeUnit.SECONDS).reason())
                            .isSameAs(TerminationReason.CLOSED_LOCALLY),
                    () -> assertThatThrownBy(() -> call.result().get(60, TimeUnit.SECONDS))
                            .isInstanceOf(ExecutionException.class)
                            .hasCauseInstanceOf(EndpointClosedException.class),
                    () -> assertThatThrownBy(() -> call.finalResponse().get(60, TimeUnit.SECONDS))
                            .isInstanceOf(ExecutionException.class)
                            .hasCauseInstanceOf(EndpointClosedException.class));
        }
    }

    @Test
    @Timeout(value = 60, unit = TimeUnit.SECONDS)
    @DisplayName("termination finishes after a linked cancellation listener throws an error")
    void finishesAfterCancellationListenerError() throws Exception {
        final CountDownLatch started = new CountDownLatch(1);
        final CountDownLatch release = new CountDownLatch(1);
        final AtomicReference<CancellationSource> descendant = new AtomicReference<>();
        final InMemoryTransport.Pair pair = InMemoryTransport.pair();
        try (RawPeer peer = new RawPeer(pair.right());
             JsonRpcEndpoint endpoint = JsonRpcEndpoint.builder(pair.left())
                     .onRequest("work", request -> {
                         final CancellationSource source = CancellationSource.linkedTo(request.cancellation());
                         source.onCancel(() -> {
                             throw new AssertionError("listener failed");
                         });
                         descendant.set(source);
                         return RpcWork.async(cancellation -> {
                             started.countDown();
                             release.await(60, TimeUnit.SECONDS);
                             cancellation.checkCancelled();
                             return JsonObject.empty();
                         });
                     })
                     .build()) {
            endpoint.start();
            peer.send("{\"jsonrpc\":\"2.0\",\"id\":1,\"method\":\"work\"}");
            assertThat(started.await(60, TimeUnit.SECONDS)).isTrue();

            endpoint.close();

            assertAll(
                    () -> assertThat(endpoint.state()).isSameAs(EndpointState.CLOSED),
                    () -> assertThat(endpoint.termination().get(60, TimeUnit.SECONDS).reason())
                            .isSameAs(TerminationReason.CLOSED_LOCALLY));
        } finally {
            release.countDown();
            final CancellationSource source = descendant.get();
            if (source != null) {
                source.close();
            }
        }
    }

    @Test
    @DisplayName("close leaves an uncloseable blocked reader daemon behind within the configured bounds")
    void boundsBlockedReaderClose() throws Exception {
        final FakeTransport transport = new FakeTransport();
        transport.blockReceiveIgnoringClose();
        final JsonRpcEndpoint endpoint = JsonRpcEndpoint.builder(transport)
                .closeTimeout(Duration.ofMillis(100))
                .build();
        endpoint.start();
        final Thread closer = Thread.ofVirtual().start(endpoint::close);
        try {
            closer.join(Duration.ofSeconds(60));
            assertAll(
                    () -> assertThat(closer.isAlive()).isFalse(),
                    () -> assertThat(endpoint.state()).isSameAs(EndpointState.CLOSED),
                    () -> assertThat(transport.isClosed()).isTrue());
        } finally {
            transport.releaseBlockedReceive();
            endpoint.close();
        }
    }

    @Test
    @DisplayName("interrupting the dispatcher terminates fatally without an interrupt spin")
    void terminatesOnDispatcherInterrupt() throws Exception {
        final InMemoryTransport.Pair pair = InMemoryTransport.pair();
        try (JsonRpcEndpoint endpoint = JsonRpcEndpoint.builder(pair.left()).name("interrupt-test").build()) {
            endpoint.start();
            final Thread dispatcher = awaitThread("aether-rpc-interrupt-test-dispatcher-");

            dispatcher.interrupt();
            final EndpointTermination termination = endpoint.termination().get(60, TimeUnit.SECONDS);
            dispatcher.join(Duration.ofSeconds(60));

            assertAll(
                    () -> assertThat(termination.reason()).isSameAs(TerminationReason.FATAL_ERROR),
                    () -> assertThat(termination.cause()).isInstanceOf(InterruptedException.class),
                    () -> assertThat(dispatcher.isAlive()).isFalse(),
                    () -> assertThat(endpoint.state()).isSameAs(EndpointState.CLOSED));
        } finally {
            pair.right().close();
        }
    }

    /**
     * Finds one endpoint platform thread within a two-second bound.
     *
     * @param prefix the unique thread-name prefix
     * @return the live matching thread
     * @throws AssertionError if no matching thread appears within the bound
     */
    @NotNull
    private static Thread awaitThread(@NotNull final String prefix) {
        final long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(2);
        while (System.nanoTime() - deadline < 0) {
            for (final Thread thread : Thread.getAllStackTraces().keySet()) {
                if (thread.isAlive() && thread.getName().startsWith(prefix)) {
                    return thread;
                }
            }
            Thread.onSpinWait();
        }
        throw new AssertionError("endpoint thread did not appear: " + prefix);
    }

    /**
     * Decodes one raw response payload.
     *
     * @param json the complete response JSON
     * @return the valid response
     */
    @NotNull
    private static RpcResponse response(@NotNull final String json) {
        final DecodedMessage decoded = JsonRpcMessages.fromJson(Json.parse(json));
        assertThat(decoded.isValid()).isTrue();
        return (RpcResponse) decoded.message();
    }

    /**
     * Builds and closes a small endpoint before attempting a rejected request.
     */
    private static void endpointRequestAfterClose() {
        final JsonRpcEndpoint endpoint = JsonRpcEndpoint.builder(new FakeTransport()).build();
        endpoint.close();
        endpoint.request("m", null);
    }
}
