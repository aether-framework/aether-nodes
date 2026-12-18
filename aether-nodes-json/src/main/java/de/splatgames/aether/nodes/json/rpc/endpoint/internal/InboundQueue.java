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

import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Range;

import java.util.Objects;
import java.util.concurrent.LinkedBlockingQueue;

/**
 * Preserves inbound dispatch order while bounding payload bytes from admission through handling.
 *
 * <p>Taking an item transfers its retained bytes to the dispatcher. The dispatcher releases immediate and notification
 * items when their handling ends, and asynchronous work releases its item after its response path ends. Stopping closes
 * the budget, wakes blocked producers,
 * and appends exactly one identity stop marker after all items already admitted. A small monitor closes the race
 * between
 * byte acquisition and marker insertion; no monitor is held while a producer waits. Operations are thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@ApiStatus.Internal
public final class InboundQueue {

    /**
     * Unbounded-count FIFO whose admitted payload bytes are bounded separately.
     */
    @NotNull
    private final LinkedBlockingQueue<Inbound> queue = new LinkedBlockingQueue<>();

    /**
     * Byte admission budget for ordinary queue items.
     */
    @NotNull
    private final QueueBudget budget;

    /**
     * Guards stopped state and ordering against the stop marker.
     */
    @NotNull
    private final Object lock = new Object();

    /**
     * Whether the stop marker has been appended, guarded by {@link #lock}.
     */
    private boolean stopped;

    /**
     * Creates an open inbound queue with the given byte capacity.
     *
     * @param capacity the positive aggregate payload-byte capacity
     * @throws IllegalArgumentException if {@code capacity} is less than one
     */
    public InboundQueue(@Range(from = 1, to = Long.MAX_VALUE) final long capacity) {
        this.budget = new QueueBudget(capacity);
    }

    /**
     * Adds one item after acquiring its byte cost.
     *
     * @param item the request or notification item
     * @return {@code true} when admitted, or {@code false} when stopping has begun
     * @throws NullPointerException if {@code item} is {@code null}
     * @throws InterruptedException if interrupted while waiting for byte capacity
     */
    public boolean offer(@NotNull final Inbound item) throws InterruptedException {
        Objects.requireNonNull(item, "item");
        if (!this.budget.acquire(item.bytes())) {
            return false;
        }
        synchronized (this.lock) {
            if (this.stopped) {
                this.budget.release(item.bytes());
                return false;
            }
            this.queue.add(item);
            return true;
        }
    }

    /**
     * Removes the next item in arrival order and transfers its byte cost to the caller.
     *
     * @return the next ordinary item or the unique stop marker
     * @throws InterruptedException if interrupted while the queue is empty
     */
    @NotNull
    public Inbound take() throws InterruptedException {
        return this.queue.take();
    }

    /**
     * Releases the byte cost transferred by {@link #take()} after its handling has finished.
     *
     * @param item the item whose retained bytes are no longer needed
     * @throws NullPointerException if {@code item} is {@code null}
     */
    public void release(@NotNull final Inbound item) {
        this.budget.release(Objects.requireNonNull(item, "item").bytes());
    }

    /**
     * Rejects later offers, wakes budget waiters, and appends the unique stop marker.
     *
     * <p>The operation is idempotent. Items admitted before it remain ahead of the marker and can be drained.
     */
    public void stop() {
        synchronized (this.lock) {
            if (this.stopped) {
                return;
            }
            this.stopped = true;
            this.budget.close();
            this.queue.add(Inbound.STOP);
        }
    }

    /**
     * Returns the current number of queued ordinary items and a possible stop marker.
     *
     * @return the queue's instantaneous size
     */
    public int size() {
        return this.queue.size();
    }
}
