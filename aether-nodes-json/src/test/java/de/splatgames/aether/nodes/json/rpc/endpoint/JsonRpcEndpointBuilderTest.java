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

import de.splatgames.aether.nodes.json.JsonLimits;
import de.splatgames.aether.nodes.json.rpc.transport.InMemoryTransport;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.util.concurrent.Semaphore;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies builder defaults, validation, duplicate registration, and single-use ownership transfer.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class JsonRpcEndpointBuilderTest {

    @Test
    @DisplayName("public constants and a default build expose the documented values")
    void exposesDefaults() {
        final InMemoryTransport.Pair pair = InMemoryTransport.pair();
        try (JsonRpcEndpoint endpoint = JsonRpcEndpoint.builder(pair.left()).build()) {
            assertAll(
                    () -> assertThat(JsonRpcEndpoint.DEFAULT_CANCEL_METHOD).isEqualTo("$/cancelRequest"),
                    () -> assertThat(JsonRpcEndpoint.DEFAULT_INBOUND_QUEUE_BYTES).isEqualTo(268_435_456L),
                    () -> assertThat(JsonRpcEndpoint.MAX_CONCURRENT_WORK).isEqualTo(4_096),
                    () -> assertThat(JsonRpcEndpoint.DEFAULT_CLOSE_TIMEOUT).isEqualTo(Duration.ofSeconds(5)),
                    () -> assertThat(JsonRpcEndpoint.DEFAULT_NAME).isEqualTo("endpoint"),
                    () -> assertThat(endpoint.name()).isEqualTo("endpoint"),
                    () -> assertThat(endpoint.state()).isSameAs(EndpointState.NEW));
        } finally {
            try {
                pair.right().close();
            } catch (final Exception exception) {
                throw new AssertionError(exception);
            }
        }
    }

    @Test
    @DisplayName("numeric, name, and duration setters reject values outside their contracts")
    void validatesScalarSettings() {
        final InMemoryTransport.Pair pair = InMemoryTransport.pair();
        final JsonRpcEndpoint.Builder builder = JsonRpcEndpoint.builder(pair.left());
        assertAll(
                () -> assertThatIllegalArgumentException().isThrownBy(() -> builder.maxConcurrentWork(0)),
                () -> assertThatIllegalArgumentException().isThrownBy(() -> builder.maxConcurrentWork(4_097)),
                () -> assertThatIllegalArgumentException().isThrownBy(() -> builder.inboundQueueBytes(0)),
                () -> assertThatIllegalArgumentException().isThrownBy(() -> builder.name("")),
                () -> assertThatIllegalArgumentException().isThrownBy(
                        () -> builder.closeTimeout(Duration.ZERO)),
                () -> assertThatIllegalArgumentException().isThrownBy(
                        () -> builder.closeTimeout(Duration.ofNanos(-1))));
        try {
            pair.left().close();
            pair.right().close();
        } catch (final Exception exception) {
            throw new AssertionError(exception);
        }
    }

    @Test
    @DisplayName("duplicate exact handler registrations are rejected with quoted method names")
    void rejectsDuplicateHandlers() {
        final InMemoryTransport.Pair pair = InMemoryTransport.pair();
        final JsonRpcEndpoint.Builder builder = JsonRpcEndpoint.builder(pair.left())
                .onRequest("m", request -> RpcWork.result(null))
                .onNotification("n", notification -> { });

        assertAll(
                () -> assertThatThrownBy(() -> builder.onRequest("m", request -> RpcWork.result(null)))
                        .isInstanceOf(IllegalArgumentException.class)
                        .hasMessage("request handler already registered for \"m\""),
                () -> assertThatThrownBy(() -> builder.onNotification("n", notification -> { }))
                        .isInstanceOf(IllegalArgumentException.class)
                        .hasMessage("notification handler already registered for \"n\""));
        try {
            pair.left().close();
            pair.right().close();
        } catch (final Exception exception) {
            throw new AssertionError(exception);
        }
    }

    @Test
    @DisplayName("reference-valued builder methods reject null where null is not a sentinel")
    void rejectsNulls() {
        final InMemoryTransport.Pair pair = InMemoryTransport.pair();
        final JsonRpcEndpoint.Builder builder = JsonRpcEndpoint.builder(pair.left());
        assertAll(
                () -> assertThatNullPointerException().isThrownBy(() -> JsonRpcEndpoint.builder(null))
                        .withMessage("transport"),
                () -> assertThatNullPointerException().isThrownBy(() -> builder.onRequest(null, request -> null))
                        .withMessage("method"),
                () -> assertThatNullPointerException().isThrownBy(() -> builder.onRequest("m", null))
                        .withMessage("handler"),
                () -> assertThatNullPointerException().isThrownBy(
                        () -> builder.onNotification(null, notification -> { })).withMessage("method"),
                () -> assertThatNullPointerException().isThrownBy(() -> builder.onNotification("n", null))
                        .withMessage("handler"),
                () -> assertThatNullPointerException().isThrownBy(() -> builder.fallbackRequest(null))
                        .withMessage("handler"),
                () -> assertThatNullPointerException().isThrownBy(() -> builder.fallbackNotification(null))
                        .withMessage("handler"),
                () -> assertThatNullPointerException().isThrownBy(() -> builder.dispatchFilter(null))
                        .withMessage("filter"),
                () -> assertThatNullPointerException().isThrownBy(() -> builder.workPermits(null))
                        .withMessage("permits"),
                () -> assertThatNullPointerException().isThrownBy(() -> builder.errorMapper(null))
                        .withMessage("mapper"),
                () -> assertThatNullPointerException().isThrownBy(() -> builder.jsonLimits(null))
                        .withMessage("limits"),
                () -> assertThatNullPointerException().isThrownBy(() -> builder.trace(null))
                        .withMessage("listener"),
                () -> assertThatNullPointerException().isThrownBy(() -> builder.name(null))
                        .withMessage("name"),
                () -> assertThatNullPointerException().isThrownBy(() -> builder.closeTimeout(null))
                        .withMessage("timeout"));
        try {
            pair.left().close();
            pair.right().close();
        } catch (final Exception exception) {
            throw new AssertionError(exception);
        }
    }

    @Test
    @DisplayName("every builder operation rejects reuse after ownership transfer")
    void rejectsReuseAfterBuild() {
        final InMemoryTransport.Pair pair = InMemoryTransport.pair();
        final JsonRpcEndpoint.Builder builder = JsonRpcEndpoint.builder(pair.left());
        try (JsonRpcEndpoint endpoint = builder.build()) {
            assertAll(
                    () -> assertThatThrownBy(() -> builder.onRequest("m", request -> RpcWork.result(null)))
                            .isInstanceOf(IllegalStateException.class).hasMessage("builder already built"),
                    () -> assertThatThrownBy(() -> builder.onNotification("n", notification -> { }))
                            .isInstanceOf(IllegalStateException.class).hasMessage("builder already built"),
                    () -> assertThatThrownBy(() -> builder.fallbackRequest(request -> RpcWork.result(null)))
                            .isInstanceOf(IllegalStateException.class),
                    () -> assertThatThrownBy(() -> builder.fallbackNotification(notification -> { }))
                            .isInstanceOf(IllegalStateException.class),
                    () -> assertThatThrownBy(() -> builder.dispatchFilter(request -> null))
                            .isInstanceOf(IllegalStateException.class),
                    () -> assertThatThrownBy(() -> builder.errorMapper((method, failure, cancelled) -> null))
                            .isInstanceOf(IllegalStateException.class),
                    () -> assertThatThrownBy(() -> builder.workPermits(new Semaphore(1)))
                            .isInstanceOf(IllegalStateException.class),
                    () -> assertThatThrownBy(() -> builder.maxConcurrentWork(1))
                            .isInstanceOf(IllegalStateException.class),
                    () -> assertThatThrownBy(() -> builder.inboundQueueBytes(1))
                            .isInstanceOf(IllegalStateException.class),
                    () -> assertThatThrownBy(() -> builder.cancelMethod(null))
                            .isInstanceOf(IllegalStateException.class),
                    () -> assertThatThrownBy(() -> builder.heartbeat(null))
                            .isInstanceOf(IllegalStateException.class),
                    () -> assertThatThrownBy(() -> builder.answerHeartbeats(false))
                            .isInstanceOf(IllegalStateException.class),
                    () -> assertThatThrownBy(() -> builder.jsonLimits(JsonLimits.defaults()))
                            .isInstanceOf(IllegalStateException.class),
                    () -> assertThatThrownBy(() -> builder.trace(event -> { }))
                            .isInstanceOf(IllegalStateException.class),
                    () -> assertThatThrownBy(() -> builder.name("other"))
                            .isInstanceOf(IllegalStateException.class),
                    () -> assertThatThrownBy(() -> builder.closeTimeout(Duration.ofSeconds(1)))
                            .isInstanceOf(IllegalStateException.class),
                    () -> assertThatThrownBy(builder::build)
                            .isInstanceOf(IllegalStateException.class).hasMessage("builder already built"));
        } finally {
            try {
                pair.right().close();
            } catch (final Exception exception) {
                throw new AssertionError(exception);
            }
        }
    }
}
