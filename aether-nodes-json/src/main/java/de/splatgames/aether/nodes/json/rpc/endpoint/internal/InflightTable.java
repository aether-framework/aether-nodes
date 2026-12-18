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
import de.splatgames.aether.nodes.json.rpc.RequestId;
import de.splatgames.aether.nodes.json.rpc.RpcRequest;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.Map;
import java.util.TreeMap;
import java.util.Objects;

/**
 * Tracks received requests by id and provides their single exactly-once response gate.
 *
 * <p>All map and source-count changes are serialized on the table monitor. Registration creates a source linked to the
 * endpoint close token while holding that monitor; endpoint cancellation never acquires the table monitor, so the lock
 * order has no cycle. Finishing first wins an atomic gate, conditionally removes only the same mapped entry,
 * detaches its
 * source, and decrements the leak counter. Operations are thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@ApiStatus.Internal
public final class InflightTable {

    /**
     * Endpoint-wide close token inherited by each registered request.
     */
    @NotNull
    private final Cancellation closeToken;

    /**
     * Entries keyed only for lookup; ordered ids avoid peer-selected hash-collision chains.
     *
     * <p>Map iteration never affects output order.
     */
    @NotNull
    private final Map<RequestId, InflightEntry> entries = new TreeMap<>(InflightTable::compareIds);

    /**
     * Whether registration has been closed.
     */
    private boolean closed;

    /**
     * Number of linked request sources not yet detached.
     */
    private int openSources;

    /**
     * Creates an open table linked to the endpoint close token.
     *
     * @param closeToken the token inherited by every request source
     * @throws NullPointerException if {@code closeToken} is {@code null}
     */
    public InflightTable(@NotNull final Cancellation closeToken) {
        this.closeToken = Objects.requireNonNull(closeToken, "closeToken");
    }

    /**
     * Reports whether an id currently identifies an in-flight request.
     *
     * @param id the request id
     * @return {@code true} when an entry is mapped
     * @throws NullPointerException if {@code id} is {@code null}
     */
    public synchronized boolean contains(@NotNull final RequestId id) {
        return this.entries.containsKey(Objects.requireNonNull(id, "id"));
    }

    /**
     * Registers one received request and creates its linked cancellation source.
     *
     * @param request the received request
     * @return the new entry, or {@code null} after the table has closed
     * @throws NullPointerException if {@code request} is {@code null}
     * @throws IllegalStateException if the request id is already mapped
     */
    @Nullable
    public synchronized InflightEntry register(@NotNull final RpcRequest request) {
        Objects.requireNonNull(request, "request");
        if (this.closed) {
            return null;
        }
        if (this.entries.containsKey(request.id())) {
            throw new IllegalStateException("request id is already in flight: " + request.id());
        }
        final CancellationSource source = CancellationSource.linkedTo(this.closeToken);
        final InflightEntry entry = new InflightEntry(request, source);
        this.entries.put(request.id(), entry);
        this.openSources++;
        return entry;
    }

    /**
     * Looks up an in-flight request by id.
     *
     * @param id the request id
     * @return the mapped entry, or {@code null}
     * @throws NullPointerException if {@code id} is {@code null}
     */
    @Nullable
    public synchronized InflightEntry get(@NotNull final RequestId id) {
        return this.entries.get(Objects.requireNonNull(id, "id"));
    }

    /**
     * Attempts to finish one entry exactly once, detach its source, and remove only that mapping.
     *
     * @param entry the entry attempting a response
     * @return {@code true} only for the first finishing path
     * @throws NullPointerException if {@code entry} is {@code null}
     */
    public synchronized boolean finish(@NotNull final InflightEntry entry) {
        Objects.requireNonNull(entry, "entry");
        if (!entry.markResponded()) {
            return false;
        }
        this.entries.remove(entry.id(), entry);
        entry.closeSource();
        this.openSources--;
        return true;
    }

    /**
     * Rejects all later registrations while retaining existing entries for bounded draining.
     */
    public synchronized void close() {
        this.closed = true;
    }

    /**
     * Returns the number of currently mapped requests.
     *
     * @return the instantaneous entry count
     */
    public synchronized int size() {
        return this.entries.size();
    }

    /**
     * Returns the number of linked request sources not yet detached.
     *
     * @return the instantaneous open-source count
     */
    public synchronized int openSources() {
        return this.openSources;
    }

    /**
     * Orders request identities by preserved JSON type and then their complete value.
     *
     * @param left the first request id
     * @param right the second request id
     * @return a negative number, zero, or a positive number according to the stable id order
     */
    private static int compareIds(@NotNull final RequestId left, @NotNull final RequestId right) {
        if (left instanceof RequestId.Numeric leftNumber) {
            if (right instanceof RequestId.Numeric rightNumber) {
                return Long.compare(leftNumber.value(), rightNumber.value());
            }
            return -1;
        }
        final RequestId.Text leftText = (RequestId.Text) left;
        if (right instanceof RequestId.Numeric) {
            return 1;
        }
        final RequestId.Text rightText = (RequestId.Text) right;
        return leftText.value().compareTo(rightText.value());
    }

    /**
     * Renders bounded table counts without exposing request data.
     *
     * @return the entry count, open source count, and registration state
     */
    @NotNull
    @Override
    public synchronized String toString() {
        return "InflightTable[size=" + this.entries.size() + ", openSources=" + this.openSources
                + ", closed=" + this.closed + "]";
    }
}
