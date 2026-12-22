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
import de.splatgames.aether.nodes.json.rpc.RpcError;
import de.splatgames.aether.nodes.json.rpc.RpcNotification;
import de.splatgames.aether.nodes.json.rpc.RpcResponse;
import de.splatgames.aether.nodes.json.rpc.transport.InMemoryTransport;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executor;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies peer cancellation ordering, id matching, storms, executor propagation, and source cleanup.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@Timeout(value = 60, unit = TimeUnit.SECONDS)
class JsonRpcEndpointCancellationTest {

    @Test
    @DisplayName("cancellation arriving before dispatch answers the queued request without running its handler")
    void cancelsBeforeDispatch() throws Exception {
        final CountDownLatch entered = new CountDownLatch(1);
        final CountDownLatch release = new CountDownLatch(1);
        final CountDownLatch cancellationRead = new CountDownLatch(1);
        final AtomicInteger secondCalls = new AtomicInteger();
        final InMemoryTransport.Pair pair = InMemoryTransport.pair();
        try (RawPeer peer = new RawPeer(pair.right());
             JsonRpcEndpoint endpoint = JsonRpcEndpoint.builder(pair.left())
                     .trace(event -> {
                         if (event.message() instanceof RpcNotification notification
                                 && notification.method().equals(JsonRpcEndpoint.DEFAULT_CANCEL_METHOD)) {
                             cancellationRead.countDown();
                         }
                     })
                     .onRequest("first", request -> {
                         entered.countDown();
                         try {
                             release.await(60, TimeUnit.SECONDS);
                         } catch (final InterruptedException exception) {
                             Thread.currentThread().interrupt();
                         }
                         return RpcWork.result(JsonObject.empty());
                     })
                     .onRequest("second", request -> {
                         secondCalls.incrementAndGet();
                         return RpcWork.result(JsonObject.empty());
                     })
                     .build()) {
            endpoint.start();
            peer.send("{\"jsonrpc\":\"2.0\",\"id\":1,\"method\":\"first\"}");
            assertThat(entered.await(60, TimeUnit.SECONDS)).isTrue();
            peer.send("{\"jsonrpc\":\"2.0\",\"id\":2,\"method\":\"second\"}");
            peer.send("{\"jsonrpc\":\"2.0\",\"method\":\"$/cancelRequest\",\"params\":{\"id\":2}}");
            assertThat(cancellationRead.await(60, TimeUnit.SECONDS)).isTrue();
            release.countDown();

            final RpcResponse first = response(peer.next());
            final RpcResponse second = response(peer.next());

            assertAll(
                    () -> assertThat(first.id().toString()).isEqualTo("1"),
                    () -> assertThat(second.id().toString()).isEqualTo("2"),
                    () -> assertThat(second.error().code()).isEqualTo(-32800),
                    () -> assertThat(second.error().message()).isEqualTo("request cancelled"),
                    () -> assertThat(secondCalls).hasValue(0));
        } finally {
            release.countDown();
        }
    }

    @Test
    @DisplayName("the trace event of a cancellation is delivered after the cancellation took effect")
    void tracesCancellationAfterApplyingIt() throws Exception {
        final CountDownLatch entered = new CountDownLatch(1);
        final CountDownLatch release = new CountDownLatch(1);
        final CountDownLatch secondAnswered = new CountDownLatch(1);
        final AtomicInteger secondCalls = new AtomicInteger();
        final InMemoryTransport.Pair pair = InMemoryTransport.pair();
        try (RawPeer peer = new RawPeer(pair.right());
             JsonRpcEndpoint endpoint = JsonRpcEndpoint.builder(pair.left())
                     .trace(event -> {
                         if (event.direction() == RpcTraceEvent.Direction.OUT
                                 && event.message() instanceof RpcResponse response
                                 && "2".equals(String.valueOf(response.id()))) {
                             secondAnswered.countDown();
                         }
                         if (event.message() instanceof RpcNotification notification
                                 && notification.method().equals(JsonRpcEndpoint.DEFAULT_CANCEL_METHOD)) {
                             // Holding the reader here lets the dispatcher reach request 2 before the listener returns,
                             // so the outcome shows whether the cancellation was applied before this event.
                             release.countDown();
                             try {
                                 secondAnswered.await(60, TimeUnit.SECONDS);
                             } catch (final InterruptedException exception) {
                                 Thread.currentThread().interrupt();
                             }
                         }
                     })
                     .onRequest("first", request -> {
                         entered.countDown();
                         try {
                             release.await(60, TimeUnit.SECONDS);
                         } catch (final InterruptedException exception) {
                             Thread.currentThread().interrupt();
                         }
                         return RpcWork.result(JsonObject.empty());
                     })
                     .onRequest("second", request -> {
                         secondCalls.incrementAndGet();
                         return RpcWork.result(JsonObject.empty());
                     })
                     .build()) {
            endpoint.start();
            peer.send("{\"jsonrpc\":\"2.0\",\"id\":1,\"method\":\"first\"}");
            assertThat(entered.await(60, TimeUnit.SECONDS)).isTrue();
            peer.send("{\"jsonrpc\":\"2.0\",\"id\":2,\"method\":\"second\"}");
            peer.send("{\"jsonrpc\":\"2.0\",\"method\":\"$/cancelRequest\",\"params\":{\"id\":2}}");

            final RpcResponse first = response(peer.next());
            final RpcResponse second = response(peer.next());

            assertAll(
                    () -> assertThat(first.id().toString()).isEqualTo("1"),
                    () -> assertThat(second.id().toString()).isEqualTo("2"),
                    () -> assertThat(second.error()).isNotNull(),
                    () -> assertThat(second.error().code()).isEqualTo(-32800),
                    () -> assertThat(secondCalls).hasValue(0));
        } finally {
            release.countDown();
        }
    }

    @Test
    @DisplayName("unknown, completed, and type-mismatched cancellation ids are ignored")
    void ignoresUnknownCancellation() throws Exception {
        final CountDownLatch started = new CountDownLatch(1);
        final CountDownLatch release = new CountDownLatch(1);
        final InMemoryTransport.Pair pair = InMemoryTransport.pair();
        try (RawPeer peer = new RawPeer(pair.right());
             JsonRpcEndpoint endpoint = JsonRpcEndpoint.builder(pair.left())
                     .onRequest("ping", request -> RpcWork.async(cancellation -> {
                         started.countDown();
                         release.await(60, TimeUnit.SECONDS);
                         return JsonObject.empty();
                     }))
                     .build()) {
            endpoint.start();
            peer.send("{\"jsonrpc\":\"2.0\",\"id\":1,\"method\":\"ping\"}");
            assertThat(started.await(60, TimeUnit.SECONDS)).isTrue();
            peer.send("{\"jsonrpc\":\"2.0\",\"method\":\"$/cancelRequest\",\"params\":{\"id\":\"1\"}}");
            peer.send("{\"jsonrpc\":\"2.0\",\"method\":\"$/cancelRequest\",\"params\":{\"id\":99}}");
            peer.assertSilentFor(java.time.Duration.ofMillis(100));
            release.countDown();
            assertThat(response(peer.next()).result()).isEqualTo(JsonObject.empty());

            peer.send("{\"jsonrpc\":\"2.0\",\"method\":\"$/cancelRequest\",\"params\":{\"id\":1}}");
            peer.assertSilentFor(java.time.Duration.ofMillis(100));
            assertThat(endpoint.state()).isSameAs(EndpointState.RUNNING);
        } finally {
            release.countDown();
        }
    }

    @Test
    @DisplayName("a cancellation storm produces exactly one response for every request id")
    void handlesCancellationStorm() throws Exception {
        final int count = 1_000;
        final InMemoryTransport.Pair pair = InMemoryTransport.pair(4_096);
        try (RawPeer peer = new RawPeer(pair.right());
             JsonRpcEndpoint endpoint = JsonRpcEndpoint.builder(pair.left())
                     .fallbackRequest(request -> RpcWork.async(cancellation -> JsonObject.empty()))
                     .build()) {
            endpoint.start();
            for (int id = 1; id <= count; id++) {
                peer.send("{\"jsonrpc\":\"2.0\",\"id\":" + id + ",\"method\":\"work\"}");
                peer.send("{\"jsonrpc\":\"2.0\",\"method\":\"$/cancelRequest\",\"params\":{\"id\":"
                        + id + "}}");
            }

            final Map<String, Integer> responses = new HashMap<>();
            for (int index = 0; index < count; index++) {
                final RpcResponse response = response(peer.next());
                responses.merge(response.id().toString(), 1, Integer::sum);
                if (response.error() != null) {
                    assertThat(response.error().code()).isEqualTo(-32800);
                }
            }

            assertThat(responses).hasSize(count);
            assertThat(responses.values()).containsOnly(1);
        }
    }

    @Test
    @DisplayName("peer cancellation reaches an executor task and the mapper observes its peer origin")
    void propagatesCancellationThroughExecutor() throws Exception {
        final CountDownLatch started = new CountDownLatch(1);
        final AtomicBoolean mapperSawPeer = new AtomicBoolean();
        final ExecutorService executor = Executors.newSingleThreadExecutor(
                Thread.ofPlatform().name("rpc-cancel-executor").factory());
        final InMemoryTransport.Pair pair = InMemoryTransport.pair();
        try (RawPeer peer = new RawPeer(pair.right());
             JsonRpcEndpoint endpoint = JsonRpcEndpoint.builder(pair.left())
                     .errorMapper((method, failure, cancelledByPeer) -> {
                         mapperSawPeer.set(cancelledByPeer);
                         return RpcError.of(-32077, "mapped cancellation");
                     })
                     .onRequest("work", request -> RpcWork.async(cancellation -> {
                         started.countDown();
                         while (true) {
                             cancellation.checkCancelled();
                             Thread.onSpinWait();
                         }
                     }, executor))
                     .build()) {
            endpoint.start();
            peer.send("{\"jsonrpc\":\"2.0\",\"id\":\"a\",\"method\":\"work\"}");
            assertThat(started.await(60, TimeUnit.SECONDS)).isTrue();
            peer.send("{\"jsonrpc\":\"2.0\",\"method\":\"$/cancelRequest\",\"params\":{\"id\":\"a\"}}");

            final RpcResponse response = response(peer.next());

            assertAll(
                    () -> assertThat(response.id().toString()).isEqualTo("\"a\""),
                    () -> assertThat(response.error().code()).isEqualTo(-32077),
                    () -> assertThat(mapperSawPeer).isTrue());
        } finally {
            executor.shutdownNow();
            assertThat(executor.awaitTermination(60, TimeUnit.SECONDS)).isTrue();
        }
    }

    @Test
    @DisplayName("cancellation after an executor task starts waits for its actual result")
    void doesNotTreatStartedExecutorWorkAsUnstarted() throws Exception {
        final CountDownLatch started = new CountDownLatch(1);
        final CountDownLatch release = new CountDownLatch(1);
        final ExecutorService executor = Executors.newSingleThreadExecutor(
                Thread.ofPlatform().name("rpc-started-executor").factory());
        final InMemoryTransport.Pair pair = InMemoryTransport.pair();
        try (RawPeer peer = new RawPeer(pair.right());
             JsonRpcEndpoint endpoint = JsonRpcEndpoint.builder(pair.left())
                     .onRequest("work", request -> RpcWork.async(cancellation -> {
                         started.countDown();
                         if (!release.await(60, TimeUnit.SECONDS)) {
                             throw new AssertionError("task release within 2 s");
                         }
                         return JsonObject.empty();
                     }, executor))
                     .build()) {
            endpoint.start();
            peer.send("{\"jsonrpc\":\"2.0\",\"id\":1,\"method\":\"work\"}");
            assertThat(started.await(60, TimeUnit.SECONDS)).isTrue();
            peer.send("{\"jsonrpc\":\"2.0\",\"method\":\"$/cancelRequest\",\"params\":{\"id\":1}}");
            peer.assertSilentFor(java.time.Duration.ofMillis(100));
            release.countDown();

            final RpcResponse response = response(peer.next());
            assertAll(
                    () -> assertThat(response.error()).isNull(),
                    () -> assertThat(response.result()).isEqualTo(JsonObject.empty()));
        } finally {
            release.countDown();
            executor.shutdownNow();
            assertThat(executor.awaitTermination(60, TimeUnit.SECONDS)).isTrue();
        }
    }

    @Test
    @DisplayName("cancelling work queued in a non-running executor responds without invoking its task")
    void cancelsWorkQueuedInExecutor() throws Exception {
        final CountDownLatch submitted = new CountDownLatch(1);
        final AtomicInteger taskCalls = new AtomicInteger();
        final Executor executor = command -> submitted.countDown();
        final InMemoryTransport.Pair pair = InMemoryTransport.pair();
        try (RawPeer peer = new RawPeer(pair.right());
             JsonRpcEndpoint endpoint = JsonRpcEndpoint.builder(pair.left())
                     .maxConcurrentWork(1)
                     .onRequest("work", request -> RpcWork.async(cancellation -> {
                         taskCalls.incrementAndGet();
                         return JsonObject.empty();
                     }, executor))
                     .build()) {
            endpoint.start();
            peer.send("{\"jsonrpc\":\"2.0\",\"id\":1,\"method\":\"work\"}");
            assertThat(submitted.await(60, TimeUnit.SECONDS)).isTrue();
            peer.send("{\"jsonrpc\":\"2.0\",\"method\":\"$/cancelRequest\",\"params\":{\"id\":1}}");

            final RpcResponse response = response(peer.next());

            assertAll(
                    () -> assertThat(response.id().toString()).isEqualTo("1"),
                    () -> assertThat(response.error().code()).isEqualTo(-32800),
                    () -> assertThat(taskCalls).hasValue(0),
                    () -> assertThat(endpoint.inflightCount()).isZero(),
                    () -> assertThat(endpoint.openRequestSources()).isZero());
        }
    }

    @Test
    @DisplayName("ten thousand completed requests detach every linked request source")
    void doesNotLeakRequestSources() throws Exception {
        final int count = 10_000;
        final InMemoryTransport.Pair pair = InMemoryTransport.pair(16_384);
        try (RawPeer peer = new RawPeer(pair.right());
             JsonRpcEndpoint endpoint = JsonRpcEndpoint.builder(pair.left())
                     .fallbackRequest(request -> RpcWork.result(JsonObject.empty()))
                     .build()) {
            endpoint.start();
            for (int id = 1; id <= count; id++) {
                peer.send("{\"jsonrpc\":\"2.0\",\"id\":" + id + ",\"method\":\"m\"}");
            }
            for (int index = 0; index < count; index++) {
                assertThat(response(peer.next()).error()).isNull();
            }

            assertAll(
                    () -> assertThat(endpoint.inflightCount()).isZero(),
                    () -> assertThat(endpoint.openRequestSources()).isZero());
        }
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
}
