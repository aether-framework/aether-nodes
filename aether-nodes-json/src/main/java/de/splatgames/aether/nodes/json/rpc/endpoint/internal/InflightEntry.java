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

import de.splatgames.aether.nodes.control.Cancellation;
import de.splatgames.aether.nodes.control.CancellationSource;
import de.splatgames.aether.nodes.json.JsonValue;
import de.splatgames.aether.nodes.json.rpc.RequestId;
import de.splatgames.aether.nodes.json.rpc.RpcRequest;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.Objects;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Holds one received request, its linked cancellation source, and its exactly-once response gate.
 *
 * <p>Peer cancellation records its origin before synchronously cancelling the source so a listener and the error mapper
 * observe a consistent flag. Listener runtime failures are ignored because cancellation still reached all listeners.
 * The table closes the linked source after the response gate is won. Operations are thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@ApiStatus.Internal
public final class InflightEntry {

    /**
     * Immutable received request.
     */
    @NotNull
    private final RpcRequest request;

    /**
     * Per-request source linked to endpoint termination.
     */
    @NotNull
    private final CancellationSource source;

    /**
     * Exactly-once response gate shared by every completion path.
     */
    @NotNull
    private final AtomicBoolean responded = new AtomicBoolean();

    /**
     * Whether peer cancellation has been observed before source cancellation.
     */
    private volatile boolean cancelledByPeer;

    /**
     * Creates an entry around a request and its linked source.
     *
     * @param request the received request
     * @param source the source linked to endpoint termination
     * @throws NullPointerException if {@code request} or {@code source} is {@code null}
     */
    public InflightEntry(@NotNull final RpcRequest request,
            @NotNull final CancellationSource source) {
        this.request = Objects.requireNonNull(request, "request");
        this.source = Objects.requireNonNull(source, "source");
    }

    /**
     * Returns the complete immutable request.
     *
     * @return the received request
     */
    @NotNull
    public RpcRequest request() {
        return this.request;
    }

    /**
     * Returns the peer-assigned request id.
     *
     * @return the request id
     */
    @NotNull
    public RequestId id() {
        return this.request.id();
    }

    /**
     * Returns the exact request method.
     *
     * @return the method name
     */
    @NotNull
    public String method() {
        return this.request.method();
    }

    /**
     * Returns the object or array parameters.
     *
     * @return the parameters, or {@code null} when absent
     */
    @Nullable
    public JsonValue params() {
        return this.request.params();
    }

    /**
     * Returns the stable request cancellation token.
     *
     * @return the token linked to endpoint termination
     */
    @NotNull
    public Cancellation cancellation() {
        return this.source.token();
    }

    /**
     * Reports whether peer cancellation or endpoint termination is visible.
     *
     * @return {@code true} when the request should stop work
     */
    public boolean isCancelled() {
        return this.source.isCancelled();
    }

    /**
     * Reports whether cancellation originated from a peer notification.
     *
     * @return {@code true} only after a matching peer cancel notification
     */
    public boolean cancelledByPeer() {
        return this.cancelledByPeer;
    }

    /**
     * Marks peer cancellation and synchronously cancels the request source.
     *
     * <p>The operation is idempotent. Runtime failures from cancellation listeners are swallowed after propagation.
     */
    public void cancelByPeer() {
        this.cancelledByPeer = true;
        try {
            this.source.cancel();
        } catch (final RuntimeException ignored) {
            // CancellationSource has already processed every listener before rethrowing.
        }
    }

    /**
     * Attempts to win the request's response gate.
     *
     * @return {@code true} only for the first response path
     */
    boolean markResponded() {
        return this.responded.compareAndSet(false, true);
    }

    /**
     * Detaches the linked cancellation source from the endpoint source.
     */
    void closeSource() {
        this.source.close();
    }
}
