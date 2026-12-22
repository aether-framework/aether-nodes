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

import de.splatgames.aether.nodes.json.JsonObject;
import de.splatgames.aether.nodes.json.JsonString;
import de.splatgames.aether.nodes.json.JsonValue;
import de.splatgames.aether.nodes.json.codec.JsonCodec;
import de.splatgames.aether.nodes.json.codec.JsonCodecs;
import de.splatgames.aether.nodes.json.codec.JsonDecodeException;
import de.splatgames.aether.nodes.json.rpc.RpcCodes;
import de.splatgames.aether.nodes.json.rpc.RpcException;
import de.splatgames.aether.nodes.json.rpc.RpcResponse;
import de.splatgames.aether.nodes.json.rpc.transport.InMemoryTransport;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

import java.time.Duration;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies outgoing ids, cancellation retention, timeouts, typed decoding, closure, and completion threads.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@Timeout(value = 60, unit = TimeUnit.SECONDS)
class OutgoingRequestTest {

    @Test
    @DisplayName("request ids start at one, increase by one, and handles retain stable futures")
    void allocatesIdsAndStableFutures() throws Exception {
        final InMemoryTransport.Pair pair = InMemoryTransport.pair();
        try (RawPeer peer = new RawPeer(pair.right());
             JsonRpcEndpoint endpoint = JsonRpcEndpoint.builder(pair.left()).build()) {
            endpoint.start();
            final OutgoingRequest first = endpoint.request("one", null);
            final OutgoingRequest second = endpoint.request("two", JsonObject.empty());

            assertAll(
                    () -> assertThat(peer.next()).isEqualTo(
                            "{\"jsonrpc\":\"2.0\",\"id\":1,\"method\":\"one\"}"),
                    () -> assertThat(peer.next()).isEqualTo(
                            "{\"jsonrpc\":\"2.0\",\"id\":2,\"method\":\"two\",\"params\":{}}"),
                    () -> assertThat(first.id().toString()).isEqualTo("1"),
                    () -> assertThat(second.id().toString()).isEqualTo("2"),
                    () -> assertThat(first.method()).isEqualTo("one"),
                    () -> assertThat(first.result()).isSameAs(first.result()),
                    () -> assertThat(first.finalResponse()).isSameAs(first.finalResponse()));

            peer.send("{\"jsonrpc\":\"2.0\",\"id\":1,\"result\":\"a\"}");
            peer.send("{\"jsonrpc\":\"2.0\",\"id\":2,\"result\":\"b\"}");
            assertAll(
                    () -> assertThat(first.result().get(60, TimeUnit.SECONDS)).isEqualTo(new JsonString("a")),
                    () -> assertThat(second.result().get(60, TimeUnit.SECONDS)).isEqualTo(new JsonString("b")));
        }
    }

    @Test
    @DisplayName("local cancellation sends once, cancels immediately, and retains the final peer response")
    void cancelsLocallyAndKeepsFinalResponse() throws Exception {
        final RecordingTrace trace = new RecordingTrace();
        final InMemoryTransport.Pair pair = InMemoryTransport.pair();
        try (RawPeer peer = new RawPeer(pair.right());
             JsonRpcEndpoint endpoint = JsonRpcEndpoint.builder(pair.left()).trace(trace).build()) {
            endpoint.start();
            final OutgoingRequest call = endpoint.request("slow", null);
            assertThat(peer.next()).contains("\"id\":1");

            call.cancel();
            call.cancel();

            assertAll(
                    () -> assertThat(call.result().isCancelled()).isTrue(),
                    () -> assertThat(peer.next()).isEqualTo(
                            "{\"jsonrpc\":\"2.0\",\"method\":\"$/cancelRequest\","
                                    + "\"params\":{\"id\":1}}"));
            peer.assertSilentFor(Duration.ofMillis(100));
            peer.send("{\"jsonrpc\":\"2.0\",\"id\":1,"
                    + "\"error\":{\"code\":-32800,\"message\":\"request cancelled\"}}");
            final RpcResponse finalResponse = call.finalResponse().get(60, TimeUnit.SECONDS);
            assertAll(
                    () -> assertThat(finalResponse.error().code()).isEqualTo(-32800),
                    () -> assertThat(trace.problems()).extracting(RpcTraceEvent::problem)
                            .doesNotContain(RpcCodes.UNKNOWN_RESPONSE_ID));

            peer.send("{\"jsonrpc\":\"2.0\",\"id\":1,\"result\":null}");
            awaitProblem(trace, RpcCodes.UNKNOWN_RESPONSE_ID);
        }
    }

    @Test
    @DisplayName("disabling the cancel method suppresses local cancellation notifications")
    void disablesCancelNotification() throws Exception {
        final InMemoryTransport.Pair pair = InMemoryTransport.pair();
        try (RawPeer peer = new RawPeer(pair.right());
             JsonRpcEndpoint endpoint = JsonRpcEndpoint.builder(pair.left()).cancelMethod(null).build()) {
            endpoint.start();
            final OutgoingRequest call = endpoint.request("slow", null);
            peer.next();

            assertThat(call.result().cancel(true)).isTrue();

            assertThat(call.result().isCancelled()).isTrue();
            peer.assertSilentFor(Duration.ofMillis(100));
        }
    }

    @Test
    @DisplayName("timeout sends cancellation, fails the local result, and accepts a late final response")
    void timesOutAndKeepsFinalResponse() throws Exception {
        final InMemoryTransport.Pair pair = InMemoryTransport.pair();
        try (RawPeer peer = new RawPeer(pair.right());
             JsonRpcEndpoint endpoint = JsonRpcEndpoint.builder(pair.left()).build()) {
            endpoint.start();
            final OutgoingRequest call = endpoint.request("slow", null, Duration.ofMillis(50));
            peer.next();

            assertThat(peer.next()).isEqualTo(
                    "{\"jsonrpc\":\"2.0\",\"method\":\"$/cancelRequest\",\"params\":{\"id\":1}}");
            assertThatThrownBy(() -> call.result().get(60, TimeUnit.SECONDS))
                    .isInstanceOf(ExecutionException.class)
                    .hasCauseInstanceOf(TimeoutException.class)
                    .hasRootCauseMessage("request \"slow\" timed out after 50 ms");
            peer.send("{\"jsonrpc\":\"2.0\",\"id\":1,\"result\":{}}");
            assertThat(call.finalResponse().get(60, TimeUnit.SECONDS).result()).isEqualTo(JsonObject.empty());
        }
    }

    @Test
    @DisplayName("a sub-millisecond timeout reports the rounded-up millisecond duration")
    void reportsRoundedUpSubMillisecondTimeout() throws Exception {
        final InMemoryTransport.Pair pair = InMemoryTransport.pair();
        try (RawPeer peer = new RawPeer(pair.right());
             JsonRpcEndpoint endpoint = JsonRpcEndpoint.builder(pair.left()).build()) {
            endpoint.start();
            final OutgoingRequest call = endpoint.request("slow", null, Duration.ofNanos(500_000));
            peer.next();

            assertThatThrownBy(() -> call.result().get(60, TimeUnit.SECONDS))
                    .isInstanceOf(ExecutionException.class)
                    .hasCauseInstanceOf(TimeoutException.class)
                    .hasRootCauseMessage("request \"slow\" timed out after 1 ms");
        }
    }

    @Test
    @DisplayName("a response before timeout cancels the timer without sending cancellation")
    void responseCancelsTimeout() throws Exception {
        final InMemoryTransport.Pair pair = InMemoryTransport.pair();
        try (RawPeer peer = new RawPeer(pair.right());
             JsonRpcEndpoint endpoint = JsonRpcEndpoint.builder(pair.left()).build()) {
            endpoint.start();
            final OutgoingRequest call = endpoint.request("fast", null, Duration.ofSeconds(1));
            peer.next();
            peer.send("{\"jsonrpc\":\"2.0\",\"id\":1,\"result\":{}}");

            assertThat(call.result().get(60, TimeUnit.SECONDS)).isEqualTo(JsonObject.empty());
            peer.assertSilentFor(Duration.ofMillis(100));
        }
    }

    @Test
    @DisplayName("termination fails result and final-response futures and traces one abandonment count")
    void failsPendingCallsOnTermination() throws Exception {
        final RecordingTrace trace = new RecordingTrace();
        final InMemoryTransport.Pair pair = InMemoryTransport.pair();
        final JsonRpcEndpoint endpoint = JsonRpcEndpoint.builder(pair.left()).trace(trace).build();
        try (RawPeer peer = new RawPeer(pair.right())) {
            endpoint.start();
            final OutgoingRequest first = endpoint.request("one", null);
            final OutgoingRequest second = endpoint.request("two", null);
            peer.next();
            peer.next();

            endpoint.close();

            assertAll(
                    () -> assertClosed(first.result(), TerminationReason.CLOSED_LOCALLY),
                    () -> assertClosed(first.finalResponse(), TerminationReason.CLOSED_LOCALLY),
                    () -> assertClosed(second.result(), TerminationReason.CLOSED_LOCALLY),
                    () -> assertClosed(second.finalResponse(), TerminationReason.CLOSED_LOCALLY),
                    () -> assertThat(trace.problems()).filteredOn(
                                    event -> event.problem() == RpcCodes.PENDING_REQUESTS_ABANDONED)
                            .extracting(RpcTraceEvent::detail)
                            .containsExactly("connection closed with 2 pending requests"));
        } finally {
            endpoint.close();
        }
    }

    @Test
    @DisplayName("abandonment tracing uses the singular count and omits an empty pending table")
    void tracesOnlyNonEmptyPendingTables() throws Exception {
        final RecordingTrace singularTrace = new RecordingTrace();
        final InMemoryTransport.Pair firstPair = InMemoryTransport.pair();
        try (RawPeer peer = new RawPeer(firstPair.right());
             JsonRpcEndpoint endpoint = JsonRpcEndpoint.builder(firstPair.left()).trace(singularTrace).build()) {
            endpoint.start();
            endpoint.request("one", null);
            peer.next();

            endpoint.close();

            assertThat(singularTrace.problems()).filteredOn(
                            event -> event.problem() == RpcCodes.PENDING_REQUESTS_ABANDONED)
                    .extracting(RpcTraceEvent::detail)
                    .containsExactly("connection closed with 1 pending request");
        }

        final RecordingTrace emptyTrace = new RecordingTrace();
        final InMemoryTransport.Pair secondPair = InMemoryTransport.pair();
        try (RawPeer peer = new RawPeer(secondPair.right());
             JsonRpcEndpoint endpoint = JsonRpcEndpoint.builder(secondPair.left()).trace(emptyTrace).build()) {
            endpoint.start();

            endpoint.close();

            assertThat(emptyTrace.problems()).extracting(RpcTraceEvent::problem)
                    .doesNotContain(RpcCodes.PENDING_REQUESTS_ABANDONED);
        }
    }

    @Test
    @DisplayName("typed requests decode results, preserve decode and protocol failures, and propagate cancellation")
    void handlesTypedRequests() throws Exception {
        final InMemoryTransport.Pair pair = InMemoryTransport.pair();
        try (RawPeer peer = new RawPeer(pair.right());
             JsonRpcEndpoint endpoint = JsonRpcEndpoint.builder(pair.left()).build()) {
            endpoint.start();
            final CompletableFuture<String> success = endpoint.request(
                    "typed", List.of("x"), JsonCodecs.listOf(JsonCodecs.STRING), JsonCodecs.STRING);
            assertThat(peer.next()).contains("\"params\":[\"x\"]");
            peer.send("{\"jsonrpc\":\"2.0\",\"id\":1,\"result\":\"yes\"}");
            assertThat(success.get(60, TimeUnit.SECONDS)).isEqualTo("yes");

            final CompletableFuture<String> badDecode = endpoint.request(
                    "typed", List.of(), JsonCodecs.listOf(JsonCodecs.STRING), JsonCodecs.STRING);
            peer.next();
            peer.send("{\"jsonrpc\":\"2.0\",\"id\":2,\"result\":1}");
            assertThatThrownBy(() -> badDecode.get(60, TimeUnit.SECONDS))
                    .isInstanceOf(ExecutionException.class)
                    .hasCauseInstanceOf(JsonDecodeException.class);

            final CompletableFuture<String> protocolError = endpoint.request(
                    "typed", List.of(), JsonCodecs.listOf(JsonCodecs.STRING), JsonCodecs.STRING);
            peer.next();
            peer.send("{\"jsonrpc\":\"2.0\",\"id\":3,"
                    + "\"error\":{\"code\":-32000,\"message\":\"bad\"}}");
            assertThatThrownBy(() -> protocolError.get(60, TimeUnit.SECONDS))
                    .isInstanceOf(ExecutionException.class)
                    .hasCauseInstanceOf(RpcException.class);

            final CompletableFuture<String> cancelled = endpoint.request(
                    "typed", List.of(), JsonCodecs.listOf(JsonCodecs.STRING), JsonCodecs.STRING);
            peer.next();
            assertThat(cancelled.cancel(true)).isTrue();
            assertAll(
                    () -> assertThat(cancelled.isCancelled()).isTrue(),
                    () -> assertThat(peer.next()).contains("\"params\":{\"id\":4}"));
        }
    }

    @Test
    @DisplayName("a null typed result codec value completes the future exceptionally")
    void failsTypedNullResultCodecValueAsynchronously() throws Exception {
        final JsonCodec<String> nullResultCodec = new JsonCodec<>() {
            /**
             * Encodes the unused test value.
             *
             * @param value the non-null Java value
             * @return the corresponding JSON string
             */
            @NotNull
            @Override
            public JsonValue encode(@NotNull final String value) {
                return new JsonString(value);
            }

            /**
             * Deliberately violates the codec contract to exercise the endpoint boundary.
             *
             * @param json the incoming JSON value
             * @return never returns a non-null result
             */
            @NotNull
            @Override
            @SuppressWarnings("DataFlowIssue")
            public String decode(@NotNull final JsonValue json) {
                return null;
            }
        };
        final InMemoryTransport.Pair pair = InMemoryTransport.pair();
        try (RawPeer peer = new RawPeer(pair.right());
             JsonRpcEndpoint endpoint = JsonRpcEndpoint.builder(pair.left()).build()) {
            endpoint.start();
            final CompletableFuture<String> result = endpoint.request(
                    "typed", List.of(), JsonCodecs.listOf(JsonCodecs.STRING), nullResultCodec);
            peer.next();
            peer.send("{\"jsonrpc\":\"2.0\",\"id\":1,\"result\":\"value\"}");

            assertThatThrownBy(() -> result.get(60, TimeUnit.SECONDS))
                    .isInstanceOf(ExecutionException.class)
                    .hasCauseInstanceOf(NullPointerException.class)
                    .hasRootCauseMessage("result codec returned null");
        }
    }

    @Test
    @DisplayName("response dependents run on completion threads and one blocked dependent cannot stop another response")
    void completesAwayFromReader() throws Exception {
        final CountDownLatch dependentStarted = new CountDownLatch(1);
        final CountDownLatch release = new CountDownLatch(1);
        final AtomicReference<String> threadName = new AtomicReference<>();
        final InMemoryTransport.Pair pair = InMemoryTransport.pair();
        try (RawPeer peer = new RawPeer(pair.right());
             JsonRpcEndpoint endpoint = JsonRpcEndpoint.builder(pair.left()).name("threads").build()) {
            endpoint.start();
            final OutgoingRequest first = endpoint.request("one", null);
            final OutgoingRequest second = endpoint.request("two", null);
            peer.next();
            peer.next();
            final CompletableFuture<Void> dependent = first.result().thenAccept(value -> {
                threadName.set(Thread.currentThread().getName());
                dependentStarted.countDown();
                try {
                    release.await(60, TimeUnit.SECONDS);
                } catch (final InterruptedException exception) {
                    Thread.currentThread().interrupt();
                }
            });
            peer.send("{\"jsonrpc\":\"2.0\",\"id\":1,\"result\":{}}");
            assertThat(dependentStarted.await(60, TimeUnit.SECONDS)).isTrue();

            peer.send("{\"jsonrpc\":\"2.0\",\"id\":2,\"result\":{}}");
            assertThat(second.result().get(60, TimeUnit.SECONDS)).isEqualTo(JsonObject.empty());
            assertThat(threadName.get()).startsWith("aether-rpc-threads-complete-");
            release.countDown();
            dependent.get(60, TimeUnit.SECONDS);
        } finally {
            release.countDown();
        }
    }

    @Test
    @DisplayName("timeout dependents run on completion threads rather than the timer thread")
    void completesTimeoutAwayFromTimer() throws Exception {
        final CountDownLatch completed = new CountDownLatch(1);
        final AtomicReference<String> threadName = new AtomicReference<>();
        final InMemoryTransport.Pair pair = InMemoryTransport.pair();
        try (RawPeer peer = new RawPeer(pair.right());
             JsonRpcEndpoint endpoint = JsonRpcEndpoint.builder(pair.left()).name("timeout-thread").build()) {
            endpoint.start();
            final OutgoingRequest call = endpoint.request("slow", null, Duration.ofMillis(100));
            peer.next();
            call.result().whenComplete((value, failure) -> {
                threadName.set(Thread.currentThread().getName());
                completed.countDown();
            });

            assertThat(completed.await(60, TimeUnit.SECONDS)).isTrue();
            assertThat(threadName.get()).startsWith("aether-rpc-timeout-thread-complete-");
        }
    }

    /**
     * Asserts that a future fails with a closure exception carrying one reason.
     *
     * @param future the failed request future
     * @param reason the expected reason
     */
    private static void assertClosed(@NotNull final CompletableFuture<?> future,
            @NotNull final TerminationReason reason) {
        assertThatThrownBy(() -> future.get(60, TimeUnit.SECONDS))
                .isInstanceOf(ExecutionException.class)
                .satisfies(thrown -> assertThat(((EndpointClosedException) thrown.getCause()).reason())
                        .isSameAs(reason));
    }

    /**
     * Spins for at most two seconds until one problem code appears in the recording.
     *
     * @param trace the concurrent trace recording
     * @param code the expected code
     */
    private static void awaitProblem(@NotNull final RecordingTrace trace,
            @NotNull final RpcCodes code) {
        final long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(60);
        while (trace.problems().stream().noneMatch(event -> event.problem() == code)
                && System.nanoTime() - deadline < 0) {
            Thread.onSpinWait();
        }
        assertThat(trace.problems()).extracting(RpcTraceEvent::problem).contains(code);
    }
}
