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
import org.jetbrains.annotations.Range;

import java.util.concurrent.locks.Condition;
import java.util.concurrent.locks.ReentrantLock;

/**
 * Bounds admitted inbound payload bytes while admitting one oversized message when no bytes are retained.
 *
 * <p>The oversized-item rule prevents a configured budget smaller than one valid frame from deadlocking the reader. A
 * closed budget wakes every waiter and rejects all later acquisitions. Arithmetic uses subtraction before addition so a
 * near-{@link Long#MAX_VALUE} capacity cannot overflow. Operations are thread-safe under one lock.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@ApiStatus.Internal
public final class QueueBudget {

    /**
     * Configured positive byte capacity.
     */
    private final long capacity;

    /**
     * Guards used bytes and close state.
     */
    private final ReentrantLock lock = new ReentrantLock();

    /**
     * Waiters blocked until bytes are released or the budget closes.
     */
    private final Condition changed = this.lock.newCondition();

    /**
     * Bytes retained by admitted items until dispatch releases them, guarded by {@link #lock}.
     */
    private long used;

    /**
     * Whether new acquisitions are rejected, guarded by {@link #lock}.
     */
    private boolean closed;

    /**
     * Creates an open byte budget.
     *
     * @param capacity the positive maximum queued bytes except for a lone oversized item
     * @throws IllegalArgumentException if {@code capacity} is less than one
     */
    public QueueBudget(@Range(from = 1, to = Long.MAX_VALUE) final long capacity) {
        if (capacity < 1) {
            throw new IllegalArgumentException("capacity must be positive");
        }
        this.capacity = capacity;
    }

    /**
     * Acquires capacity for one queued item, blocking interruptibly while another item prevents admission.
     *
     * @param bytes the non-negative item size
     * @return {@code true} when capacity was acquired, or {@code false} when the budget is closed
     * @throws IllegalArgumentException if {@code bytes} is negative
     * @throws InterruptedException if the waiting thread is interrupted
     */
    public boolean acquire(@Range(from = 0, to = Long.MAX_VALUE) final long bytes) throws InterruptedException {
        if (bytes < 0) {
            throw new IllegalArgumentException("bytes must not be negative");
        }
        this.lock.lockInterruptibly();
        try {
            while (!this.closed && this.used > 0 && bytes > this.capacity - this.used) {
                this.changed.await();
            }
            if (this.closed) {
                return false;
            }
            this.used += bytes;
            return true;
        } finally {
            this.lock.unlock();
        }
    }

    /**
     * Releases capacity retained by one item whose dispatch handling has finished.
     *
     * @param bytes the non-negative size retained by the completed item
     * @throws IllegalArgumentException if {@code bytes} is negative or exceeds current usage
     */
    public void release(@Range(from = 0, to = Long.MAX_VALUE) final long bytes) {
        if (bytes < 0) {
            throw new IllegalArgumentException("bytes must not be negative");
        }
        this.lock.lock();
        try {
            if (bytes > this.used) {
                throw new IllegalArgumentException("released bytes exceed current usage");
            }
            this.used -= bytes;
            this.changed.signalAll();
        } finally {
            this.lock.unlock();
        }
    }

    /**
     * Closes the budget and wakes every blocked acquirer.
     *
     * <p>Closing is idempotent. Already acquired bytes remain visible until dispatch releases their items.
     */
    public void close() {
        this.lock.lock();
        try {
            if (!this.closed) {
                this.closed = true;
                this.changed.signalAll();
            }
        } finally {
            this.lock.unlock();
        }
    }

    /**
     * Returns the bytes currently retained by queued items.
     *
     * @return the non-negative bytes retained by admitted items
     */
    public long used() {
        this.lock.lock();
        try {
            return this.used;
        } finally {
            this.lock.unlock();
        }
    }
}
