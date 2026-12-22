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
import de.splatgames.aether.nodes.json.rpc.RpcRequest;
import de.splatgames.aether.nodes.json.rpc.RpcResponse;
import de.splatgames.aether.nodes.json.rpc.transport.InMemoryTransport;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

import java.time.Duration;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.SplittableRandom;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Exercises seeded request, duplicate, notification, and cancellation interleavings against exactly-once oracles.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class JsonRpcEndpointScenarioTest {

    @Test
    @Timeout(value = 60, unit = TimeUnit.SECONDS)
    @DisplayName("twenty seeded interleavings answer each request occurrence exactly once")
    void answersSeededInterleavingsExactlyOnce() throws Exception {
        for (long seed = 1; seed <= 20; seed++) {
            runSeed(seed);
        }
    }

    /**
     * Runs one deterministic operation schedule while keeping originals in flight until all duplicates arrive.
     *
     * @param seed the deterministic operation seed
     * @throws Exception if the in-memory peer fails
     */
    private static void runSeed(final long seed) throws Exception {
        final SplittableRandom random = new SplittableRandom(seed);
        int requestCount = 0;
        for (int operation = 0; operation < 200; operation++) {
            if ((operation + seed) % 5 != 0) {
                requestCount++;
                if ((operation + seed) % 17 == 0 && scenarioMethod(operation, seed).equals("work")) {
                    requestCount++;
                }
            }
        }
        final CountDownLatch requestsRead = new CountDownLatch(requestCount);
        final CountDownLatch release = new CountDownLatch(1);
        final CountDownLatch lateCancelRead = new CountDownLatch(1);
        final AtomicBoolean awaitLateCancel = new AtomicBoolean();
        final List<String> ordered = Collections.synchronizedList(new ArrayList<>());
        final List<String> expectedOrdered = new ArrayList<>();
        final Map<Integer, Integer> expected = new HashMap<>();
        final Map<Integer, Integer> expectedDuplicateErrors = new HashMap<>();
        final InMemoryTransport.Pair pair = InMemoryTransport.pair(4_096);
        try (RawPeer peer = new RawPeer(pair.right());
             JsonRpcEndpoint endpoint = JsonRpcEndpoint.builder(pair.left())
                     .maxConcurrentWork(8)
                     .trace(event -> {
                         if (event.direction() == RpcTraceEvent.Direction.IN
                                 && event.message() instanceof RpcRequest) {
                             requestsRead.countDown();
                         }
                         if (awaitLateCancel.get()
                                 && event.direction() == RpcTraceEvent.Direction.IN
                                 && event.message() instanceof RpcNotification notification
                                 && notification.method().equals(JsonRpcEndpoint.DEFAULT_CANCEL_METHOD)) {
                             lateCancelRead.countDown();
                         }
                     })
                     .onRequest("work", request -> RpcWork.async(cancellation -> {
                         if (!release.await(60, TimeUnit.SECONDS)) {
                             throw new AssertionError("test did not release asynchronous work");
                         }
                         cancellation.checkCancelled();
                         return JsonObject.empty();
                     }))
                     .onRequest("ordered", request -> {
                         ordered.add(request.id().toString());
                         return RpcWork.result(JsonObject.empty());
                     })
                     .onRequest("error", request -> RpcWork.error(RpcError.of(-32051, "expected error")))
                     .onRequest("throw", request -> {
                         throw new IllegalStateException("expected failure");
                     })
                     .build()) {
            endpoint.start();
            int nextId = 1;
            int responseCount = 0;
            for (int operation = 0; operation < 200; operation++) {
                if ((operation + seed) % 5 == 0) {
                    peer.send("{\"jsonrpc\":\"2.0\",\"method\":\"note\",\"params\":{}}");
                    continue;
                }
                final int id = nextId++;
                final String method = scenarioMethod(operation, seed);
                peer.send("{\"jsonrpc\":\"2.0\",\"id\":" + id + ",\"method\":\"" + method + "\"}");
                expected.put(id, 1);
                responseCount++;
                if (method.equals("ordered")) {
                    expectedOrdered.add(Integer.toString(id));
                }
                if ((operation + seed) % 17 == 0 && method.equals("work")) {
                    peer.send("{\"jsonrpc\":\"2.0\",\"id\":" + id + ",\"method\":\"" + method + "\"}");
                    expected.put(id, 2);
                    expectedDuplicateErrors.put(id, 1);
                    responseCount++;
                }
                if (id > 1 && random.nextInt(3) == 0) {
                    final int earlierId = 1 + random.nextInt(id - 1);
                    peer.send("{\"jsonrpc\":\"2.0\",\"method\":\"$/cancelRequest\",\"params\":{\"id\":"
                            + earlierId + "}}");
                }
            }
            assertThat(requestsRead.await(60, TimeUnit.SECONDS))
                    .as("request classification for seed %s", seed)
                    .isTrue();
            release.countDown();

            final Map<Integer, Integer> actual = new HashMap<>();
            final Map<Integer, Integer> duplicateErrors = new HashMap<>();
            for (int index = 0; index < responseCount; index++) {
                final RpcResponse response = response(peer.next());
                final int id = Math.toIntExact(((de.splatgames.aether.nodes.json.rpc.RequestId.Numeric) response.id())
                        .value());
                actual.merge(id, 1, Integer::sum);
                if (response.error() != null && response.error().code() == -32600) {
                    duplicateErrors.merge(id, 1, Integer::sum);
                }
            }
            awaitLateCancel.set(true);
            peer.send("{\"jsonrpc\":\"2.0\",\"method\":\"$/cancelRequest\",\"params\":{\"id\":1}}");
            assertThat(lateCancelRead.await(60, TimeUnit.SECONDS))
                    .as("late cancellation classification for seed %s", seed)
                    .isTrue();
            peer.assertSilentFor(Duration.ofMillis(100));

            assertAll(
                    () -> assertThat(actual).as("response multiplicity for seed %s", seed).isEqualTo(expected),
                    () -> assertThat(duplicateErrors).as("duplicate errors for seed %s", seed)
                            .isEqualTo(expectedDuplicateErrors),
                    () -> assertThat(isOrderedSubsequence(ordered, expectedOrdered))
                            .as("ordered handler sequence for seed %s", seed)
                            .isTrue(),
                    () -> assertThat(endpoint.state()).isSameAs(EndpointState.RUNNING),
                    () -> assertThat(endpoint.inflightCount()).isZero());
        } finally {
            release.countDown();
        }
    }

    /**
     * Chooses one request method for a seed-dependent deterministic operation.
     *
     * @param operation the zero-based scenario operation
     * @param seed the deterministic scenario seed
     * @return one registered method or the heartbeat method
     */
    @NotNull
    private static String scenarioMethod(final int operation, final long seed) {
        if ((operation + seed) % 11 == 0) {
            return HeartbeatPolicy.METHOD;
        }
        return switch ((int) ((operation + seed) % 4)) {
            case 0 -> "work";
            case 1 -> "ordered";
            case 2 -> "error";
            default -> "throw";
        };
    }

    /**
     * Reports whether accepted ordered-handler ids retain their input order despite cancelled requests being skipped.
     *
     * @param actual ids observed by ordered handlers
     * @param expected all ordered-request ids in input order
     * @return {@code true} when every observed id occurs after the preceding observed id
     */
    private static boolean isOrderedSubsequence(@NotNull final List<String> actual,
            @NotNull final List<String> expected) {
        int expectedIndex = 0;
        for (final String actualId : actual) {
            while (expectedIndex < expected.size() && !expected.get(expectedIndex).equals(actualId)) {
                expectedIndex++;
            }
            if (expectedIndex == expected.size()) {
                return false;
            }
            expectedIndex++;
        }
        return true;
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
