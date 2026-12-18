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

import de.splatgames.aether.nodes.diagnostic.message.Arg;
import de.splatgames.aether.nodes.json.rpc.RpcCodes;
import de.splatgames.aether.nodes.json.rpc.endpoint.HeartbeatPolicy;
import de.splatgames.aether.nodes.json.rpc.endpoint.RpcTraceEvent;
import de.splatgames.aether.nodes.json.rpc.endpoint.TerminationReason;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.NotNull;

import java.time.Duration;
import java.util.Objects;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.function.BooleanSupplier;

/**
 * Initiates one heartbeat at a time and terminates the endpoint when the peer does not answer.
 *
 * <p>Any result or error response proves liveness. The next interval starts after that response rather than at a fixed
 * rate, so a slow but responsive peer never accumulates heartbeat calls. A latch interrupts both interval waits when
 * endpoint termination starts. The runnable is confined to one daemon thread; {@link #stop()} is thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@ApiStatus.Internal
public final class HeartbeatLoop implements Runnable {

    /**
     * Positive heartbeat timing policy.
     */
    @NotNull
    private final HeartbeatPolicy policy;

    /**
     * Sending side that allocates ids shared with user requests.
     */
    @NotNull
    private final Outbox outbox;

    /**
     * Endpoint termination callback.
     */
    @NotNull
    private final Terminator terminator;

    /**
     * Trace sink for heartbeat timeout diagnostics.
     */
    @NotNull
    private final EndpointTrace trace;

    /**
     * Whether the endpoint remains in its running state.
     */
    @NotNull
    private final BooleanSupplier running;

    /**
     * Wakes interval waits when termination starts.
     */
    @NotNull
    private final CountDownLatch stop = new CountDownLatch(1);

    /**
     * Creates a heartbeat loop.
     *
     * @param policy the positive interval and timeout
     * @param outbox the endpoint sending side
     * @param terminator the termination callback
     * @param trace the trace sink
     * @param running whether the endpoint is running
     * @throws NullPointerException if any argument is {@code null}
     */
    public HeartbeatLoop(@NotNull final HeartbeatPolicy policy,
            @NotNull final Outbox outbox,
            @NotNull final Terminator terminator,
            @NotNull final EndpointTrace trace,
            @NotNull final BooleanSupplier running) {
        this.policy = Objects.requireNonNull(policy, "policy");
        this.outbox = Objects.requireNonNull(outbox, "outbox");
        this.terminator = Objects.requireNonNull(terminator, "terminator");
        this.trace = Objects.requireNonNull(trace, "trace");
        this.running = Objects.requireNonNull(running, "running");
    }

    /**
     * Wakes the heartbeat loop so endpoint termination does not wait for an interval.
     */
    public void stop() {
        this.stop.countDown();
    }

    /**
     * Sends sequential heartbeat calls until stopped, closed, interrupted, or timed out.
     */
    @Override
    public void run() {
        final long intervalNanos = saturatedNanos(this.policy.interval());
        final long timeoutNanos = saturatedNanos(this.policy.timeout());
        try {
            if (this.stop.await(intervalNanos, TimeUnit.NANOSECONDS)) {
                return;
            }
            while (this.running.getAsBoolean()) {
                final PendingCall call = this.outbox.call(HeartbeatPolicy.METHOD, null, 0);
                try {
                    call.finalResponse().get(timeoutNanos, TimeUnit.NANOSECONDS);
                } catch (final TimeoutException exception) {
                    // The reader removes a call before its final-response completion is offloaded. Losing removal while
                    // still running therefore means that a peer response arrived within the wait.
                    if (this.outbox.abandon(call.id()) == null) {
                        if (!this.running.getAsBoolean()) {
                            return;
                        }
                    } else {
                        final long millis = saturatedMillis(this.policy.timeout());
                        final String detail = RpcCodes.HEARTBEAT_TIMEOUT.template()
                                .bind(Arg.text("timeout", millis + " ms"))
                                .toPlainString();
                        this.trace.problem(
                                RpcTraceEvent.Direction.IN,
                                null,
                                0,
                                RpcCodes.HEARTBEAT_TIMEOUT,
                                detail);
                        this.terminator.terminate(TerminationReason.HEARTBEAT_TIMEOUT, null);
                        return;
                    }
                } catch (final ExecutionException exception) {
                    return;
                }
                if (this.stop.await(intervalNanos, TimeUnit.NANOSECONDS)) {
                    return;
                }
            }
        } catch (final InterruptedException exception) {
            Thread.currentThread().interrupt();
            this.terminator.terminate(TerminationReason.FATAL_ERROR, exception);
        }
    }

    /**
     * Converts a positive duration to nanoseconds while saturating arithmetic overflow.
     *
     * @param duration the positive duration
     * @return its nanoseconds or {@link Long#MAX_VALUE}
     */
    private static long saturatedNanos(@NotNull final Duration duration) {
        try {
            return duration.toNanos();
        } catch (final ArithmeticException ignored) {
            return Long.MAX_VALUE;
        }
    }

    /**
     * Converts a positive duration to milliseconds while saturating arithmetic overflow.
     *
     * @param duration the positive duration
     * @return its milliseconds or {@link Long#MAX_VALUE}
     */
    private static long saturatedMillis(@NotNull final Duration duration) {
        return Math.ceilDiv(saturatedNanos(duration), TimeUnit.MILLISECONDS.toNanos(1));
    }
}
