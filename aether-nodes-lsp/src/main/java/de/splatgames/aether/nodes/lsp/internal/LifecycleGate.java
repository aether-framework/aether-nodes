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
package de.splatgames.aether.nodes.lsp.internal;

import de.splatgames.aether.nodes.json.rpc.RpcError;
import de.splatgames.aether.nodes.json.rpc.RpcErrorCodes;
import de.splatgames.aether.nodes.json.rpc.endpoint.DispatchFilter;
import de.splatgames.aether.nodes.json.rpc.endpoint.IncomingNotification;
import de.splatgames.aether.nodes.json.rpc.endpoint.IncomingRequest;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.Objects;

/**
 * Enforces the LSP initialize, shutdown and exit state machine before handler lookup.
 *
 * <p>State-changing methods run on the endpoint dispatcher. Volatile publication permits client-channel and run-thread
 * observations without weakening dispatcher ordering. The gate's monitor guards the end of the session, so the client
 * channel sends nothing after it.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@ApiStatus.Internal
public final class LifecycleGate implements DispatchFilter {

    /**
     * Enumerates the server lifecycle states observed by the dispatch filter.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    enum State {
        /**
         * No successful initialize response has been prepared.
         */
        UNINITIALIZED,
        /**
         * Initialization succeeded and ordinary traffic is accepted.
         */
        INITIALIZED,
        /**
         * Shutdown was requested and only exit is accepted.
         */
        SHUTDOWN,
        /**
         * Exit was received.
         */
        EXITED
    }

    /**
     * Current state, written by the dispatcher.
     */
    @NotNull
    private volatile State state = State.UNINITIALIZED;

    /**
     * Whether the post-initialize notification was handled.
     */
    private boolean initializedNotified;

    /**
     * Process exit status, non-zero until a valid shutdown/exit sequence.
     */
    private volatile int exitCode = 1;

    /**
     * Creates an uninitialized lifecycle gate.
     */
    public LifecycleGate() {
    }

    /**
     * Rejects requests that are not valid in the current lifecycle state.
     *
     * @param request incoming request
     * @return protocol error, or {@code null} to dispatch the request
     * @throws NullPointerException if {@code request} is {@code null}
     */
    @Nullable
    @Override
    public RpcError beforeRequest(@NotNull final IncomingRequest request) {
        return this.beforeRequest(Objects.requireNonNull(request, "request").method());
    }

    /**
     * Applies request gating to a method name for direct state-machine tests.
     *
     * @param method exact request method
     * @return protocol error, or {@code null} to continue
     * @throws NullPointerException if {@code method} is {@code null}
     */
    @Nullable
    public RpcError beforeRequest(@NotNull final String method) {
        Objects.requireNonNull(method, "method");
        return switch (this.state) {
            case UNINITIALIZED -> "initialize".equals(method)
                    ? null : RpcError.of(RpcErrorCodes.SERVER_NOT_INITIALIZED, "server not initialized");
            case INITIALIZED -> "initialize".equals(method)
                    ? RpcError.of(RpcErrorCodes.INVALID_REQUEST, "initialize may only be sent once") : null;
            case SHUTDOWN, EXITED -> RpcError.of(RpcErrorCodes.INVALID_REQUEST, "server is shutting down");
        };
    }

    /**
     * Drops notifications that are not valid in the current lifecycle state.
     *
     * @param notification incoming notification
     * @return whether the notification may dispatch
     * @throws NullPointerException if {@code notification} is {@code null}
     */
    @Override
    public boolean beforeNotification(@NotNull final IncomingNotification notification) {
        return this.beforeNotification(Objects.requireNonNull(notification, "notification").method());
    }

    /**
     * Applies notification gating to a method name for direct state-machine tests.
     *
     * @param method exact notification method
     * @return whether the notification may dispatch
     * @throws NullPointerException if {@code method} is {@code null}
     */
    public boolean beforeNotification(@NotNull final String method) {
        Objects.requireNonNull(method, "method");
        if ("exit".equals(method)) {
            return true;
        }
        return this.state == State.INITIALIZED;
    }

    /**
     * Marks a successful initialize operation.
     */
    public void markInitialized() {
        if (this.state == State.UNINITIALIZED) {
            this.state = State.INITIALIZED;
        }
    }

    /**
     * Marks the first initialized notification.
     *
     * @return {@code true} exactly once while initialized
     */
    public boolean markInitializedNotified() {
        if (this.state != State.INITIALIZED || this.initializedNotified) {
            return false;
        }
        this.initializedNotified = true;
        return true;
    }

    /**
     * Marks shutdown while preserving an earlier terminal state.
     */
    public synchronized void markShutdown() {
        if (this.state == State.INITIALIZED) {
            this.state = State.SHUTDOWN;
        }
    }

    /**
     * Records the first exit intent and its status from the immediately preceding state.
     *
     * <p>Reader-side observation can precede dispatch so that peer closure cannot discard the exit notification. Later
     * dispatcher handling of that same notification and duplicate notifications preserve the first recorded status.
     */
    public synchronized void markExited() {
        if (this.state != State.EXITED) {
            this.exitCode = this.state == State.SHUTDOWN ? 0 : 1;
            this.state = State.EXITED;
        }
    }

    /**
     * Tells whether shutdown or exit was received.
     *
     * <p>A caller that holds the monitor of this gate can act on {@code false} before either is recorded.
     *
     * @return whether the server only finishes its answers
     * @since 0.2.0
     */
    boolean isEnding() {
        final State current = this.state;
        return current == State.SHUTDOWN || current == State.EXITED;
    }

    /**
     * Returns the current lifecycle state.
     *
     * @return published state
     */
    @NotNull
    State state() {
        return this.state;
    }

    /**
     * Returns the process status selected by the exit sequence.
     *
     * @return zero only after exit following shutdown; otherwise one
     */
    public int exitCode() {
        return this.exitCode;
    }
}
