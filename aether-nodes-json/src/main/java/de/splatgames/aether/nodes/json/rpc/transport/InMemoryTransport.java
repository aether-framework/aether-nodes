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

package de.splatgames.aether.nodes.json.rpc.transport;

import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Range;

import java.util.Objects;

/**
 * Creates a connected pair of bounded in-memory message transports.
 *
 * <h2>Usage</h2>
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
 * <p>Each direction owns an independent FIFO of the requested capacity. Sends copy their payload and block
 * interruptibly while the corresponding FIFO is full. Receives block interruptibly while empty, drain payloads sent
 * before peer closure, and then return {@code null}. Closing an endpoint wakes all waiters; an interrupted waiter
 * throws {@link java.io.InterruptedIOException} after restoring the interrupt status. No byte framing or size limit is
 * applied.
 * Endpoints are thread-safe under the serialization guarantees of {@link MessageTransport}.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see MessageTransport
 */
public final class InMemoryTransport {

    /**
     * Default maximum queued payloads in each direction.
     */
    public static final int DEFAULT_CAPACITY = 1_024;

    /**
     * Largest accepted per-direction queue capacity.
     */
    private static final int MAX_CAPACITY = 1_048_576;

    /**
     * Prevents construction of the factory container.
     */
    private InMemoryTransport() {
    }

    /**
     * Creates a connected pair with {@link #DEFAULT_CAPACITY} queued payloads per direction.
     *
     * @return a new pair of connected endpoints
     */
    @NotNull
    public static Pair pair() {
        return pair(DEFAULT_CAPACITY);
    }

    /**
     * Creates a connected pair with the given capacity in each direction.
     *
     * @param capacity the maximum queued payloads per direction, from 1 through 1,048,576
     * @return a new pair of connected endpoints
     * @throws IllegalArgumentException if {@code capacity} is outside the documented range
     */
    @NotNull
    public static Pair pair(@Range(from = 1, to = MAX_CAPACITY) final int capacity) {
        if (capacity < 1 || capacity > MAX_CAPACITY) {
            throw new IllegalArgumentException(
                    "capacity must be in [1, " + MAX_CAPACITY + "], but was " + capacity);
        }
        final InMemoryChannel leftToRight = new InMemoryChannel(capacity);
        final InMemoryChannel rightToLeft = new InMemoryChannel(capacity);
        return new Pair(
                new InMemoryEndpoint(leftToRight, rightToLeft),
                new InMemoryEndpoint(rightToLeft, leftToRight));
    }

    /**
     * Holds the two endpoints of one connected in-memory transport.
     *
     * @param left the first endpoint
     * @param right the peer endpoint
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public record Pair(@NotNull MessageTransport left, @NotNull MessageTransport right) {

        /**
         * Rejects a missing endpoint.
         *
         * @throws NullPointerException if {@code left} or {@code right} is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        public Pair {
            Objects.requireNonNull(left, "left");
            Objects.requireNonNull(right, "right");
        }
    }
}
