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

import de.splatgames.aether.nodes.json.rpc.RequestId;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * Tracks outgoing calls by id and preserves registration order for deterministic termination failure.
 *
 * <p>Closing atomically rejects registration, copies pending entries in insertion order, and clears the table. A
 * cancelled or timed-out call remains mapped until its final peer response or table closure. All operations are
 * synchronized and thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@ApiStatus.Internal
public final class PendingTable {

    /**
     * Creates an open, empty pending-call table.
     */
    public PendingTable() {
    }

    /**
     * Pending calls in deterministic registration order.
     */
    @NotNull
    private final Map<RequestId, PendingCall> entries = new LinkedHashMap<>();

    /**
     * Whether registration has been closed.
     */
    private boolean closed;

    /**
     * Registers a call unless termination has closed the table.
     *
     * @param call the newly allocated call
     * @return {@code true} when registered, or {@code false} after closure
     * @throws NullPointerException if {@code call} is {@code null}
     * @throws IllegalStateException if its id is already pending
     */
    public synchronized boolean register(@NotNull final PendingCall call) {
        Objects.requireNonNull(call, "call");
        if (this.closed) {
            return false;
        }
        if (this.entries.putIfAbsent(call.id(), call) != null) {
            throw new IllegalStateException("request id is already pending: " + call.id());
        }
        return true;
    }

    /**
     * Removes and returns the call for one response id.
     *
     * @param id the response id
     * @return the pending call, or {@code null} when unknown
     * @throws NullPointerException if {@code id} is {@code null}
     */
    @Nullable
    public synchronized PendingCall remove(@NotNull final RequestId id) {
        return this.entries.remove(Objects.requireNonNull(id, "id"));
    }

    /**
     * Closes registration and drains every pending call in insertion order.
     *
     * @return an unmodifiable snapshot of calls that termination must fail
     */
    @NotNull
    public synchronized List<PendingCall> closeAll() {
        this.closed = true;
        final List<PendingCall> calls = List.copyOf(this.entries.values());
        this.entries.clear();
        return calls;
    }

    /**
     * Returns the number of pending calls.
     *
     * @return the instantaneous table size
     */
    public synchronized int size() {
        return this.entries.size();
    }
}
