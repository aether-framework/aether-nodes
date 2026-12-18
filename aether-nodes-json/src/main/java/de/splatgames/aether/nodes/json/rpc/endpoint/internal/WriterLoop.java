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

package de.splatgames.aether.nodes.json.rpc.endpoint.internal;

import de.splatgames.aether.nodes.json.rpc.JsonRpcMessage;
import de.splatgames.aether.nodes.json.rpc.endpoint.RpcTraceEvent;
import de.splatgames.aether.nodes.json.rpc.endpoint.TerminationReason;
import de.splatgames.aether.nodes.json.rpc.transport.MessageTransport;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.NotNull;

import java.io.IOException;
import java.util.Objects;
import java.util.concurrent.LinkedBlockingQueue;

/**
 * Serializes all transport sends through one FIFO writer thread.
 *
 * <p>Producers serialize before enqueueing and never block on the unbounded queue. A monitor orders the unique stop
 * marker after every item accepted before shutdown and rejects later items. Transport failures terminate the endpoint;
 * items behind the marker are never written. Operations are thread-safe, while {@link #run()} belongs to one thread.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@ApiStatus.Internal
public final class WriterLoop implements Runnable {

    /**
     * Owned transport whose send side is used only by this loop.
     */
    @NotNull
    private final MessageTransport transport;

    /**
     * Trace sink invoked after a successful send.
     */
    @NotNull
    private final EndpointTrace trace;

    /**
     * Endpoint termination callback.
     */
    @NotNull
    private final Terminator terminator;

    /**
     * Unbounded outbound FIFO.
     */
    @NotNull
    private final LinkedBlockingQueue<Outbound> queue = new LinkedBlockingQueue<>();

    /**
     * Guards stopped state and stop-marker ordering.
     */
    @NotNull
    private final Object lock = new Object();

    /**
     * Whether the stop marker has been appended, guarded by {@link #lock}.
     */
    private boolean stopped;

    /**
     * Creates a writer over the owned transport.
     *
     * @param transport the endpoint-owned transport
     * @param trace the endpoint trace sink
     * @param terminator the endpoint termination callback
     * @throws NullPointerException if any argument is {@code null}
     */
    public WriterLoop(@NotNull final MessageTransport transport,
            @NotNull final EndpointTrace trace,
            @NotNull final Terminator terminator) {
        this.transport = Objects.requireNonNull(transport, "transport");
        this.trace = Objects.requireNonNull(trace, "trace");
        this.terminator = Objects.requireNonNull(terminator, "terminator");
    }

    /**
     * Appends one serialized message unless shutdown already appended its marker.
     *
     * @param outbound the writer-owned message item
     * @return {@code true} when accepted, or {@code false} after stop
     * @throws NullPointerException if {@code outbound} is {@code null}
     */
    public boolean enqueue(@NotNull final Outbound outbound) {
        Objects.requireNonNull(outbound, "outbound");
        synchronized (this.lock) {
            if (this.stopped) {
                return false;
            }
            this.queue.add(outbound);
            return true;
        }
    }

    /**
     * Appends the unique stop marker after every already accepted item.
     *
     * <p>The operation is idempotent and never waits for the transport.
     */
    public void stop() {
        synchronized (this.lock) {
            if (this.stopped) {
                return;
            }
            this.stopped = true;
            this.queue.add(Outbound.STOP);
        }
    }

    /**
     * Drains messages in FIFO order until stop or the first transport failure.
     */
    @Override
    public void run() {
        while (true) {
            final Outbound outbound;
            try {
                outbound = this.queue.take();
            } catch (final InterruptedException exception) {
                Thread.currentThread().interrupt();
                this.terminator.terminate(TerminationReason.FATAL_ERROR, exception);
                return;
            }
            if (outbound == Outbound.STOP) {
                return;
            }
            try {
                this.transport.send(outbound.payload());
                final JsonRpcMessage message = Objects.requireNonNull(outbound.message(), "message");
                if (outbound.problem() == null) {
                    this.trace.message(RpcTraceEvent.Direction.OUT, message, outbound.payload().length);
                } else {
                    this.trace.problem(
                            RpcTraceEvent.Direction.OUT,
                            message,
                            outbound.payload().length,
                            outbound.problem(),
                            Objects.requireNonNull(outbound.detail(), "detail"));
                }
            } catch (final IOException | RuntimeException exception) {
                this.terminator.terminate(TerminationReason.TRANSPORT_FAILED, exception);
                return;
            }
        }
    }
}
