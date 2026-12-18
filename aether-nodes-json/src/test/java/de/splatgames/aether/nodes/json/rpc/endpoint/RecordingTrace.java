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

import org.jetbrains.annotations.NotNull;

import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.TimeUnit;

/**
 * Records trace callbacks into insertion order for concurrent endpoint assertions.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class RecordingTrace implements RpcTraceListener {

    /**
     * Thread-safe callback-order event storage.
     */
    @NotNull
    private final CopyOnWriteArrayList<RpcTraceEvent> events = new CopyOnWriteArrayList<>();

    /**
     * Records one immutable event.
     *
     * @param event the endpoint event
     */
    @Override
    public void event(@NotNull final RpcTraceEvent event) {
        this.events.add(event);
    }

    /**
     * Returns a stable snapshot of all recorded events.
     *
     * @return an unmodifiable insertion-order snapshot
     */
    @NotNull
    List<RpcTraceEvent> events() {
        return List.copyOf(this.events);
    }

    /**
     * Waits at most two seconds for the recording to reach a minimum size.
     *
     * @param size the non-negative minimum event count
     * @throws IllegalArgumentException if {@code size} is negative
     * @throws AssertionError if the count does not arrive within the bound
     */
    void awaitSize(final int size) {
        if (size < 0) {
            throw new IllegalArgumentException("size must not be negative");
        }
        final long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(2);
        while (this.events.size() < size && System.nanoTime() - deadline < 0) {
            Thread.onSpinWait();
        }
        if (this.events.size() < size) {
            throw new AssertionError("trace did not reach " + size + " events within 2 s");
        }
    }

    /**
     * Returns events carrying a diagnostic problem.
     *
     * @return an unmodifiable insertion-order problem snapshot
     */
    @NotNull
    List<RpcTraceEvent> problems() {
        return this.events.stream().filter(event -> event.problem() != null).toList();
    }
}
