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
import org.jetbrains.annotations.Nullable;

import java.io.IOException;
import java.io.InterruptedIOException;
import java.util.ArrayDeque;
import java.util.Objects;
import java.util.concurrent.locks.Condition;
import java.util.concurrent.locks.ReentrantLock;

/**
 * Implements one bounded FIFO direction shared by two in-memory endpoints.
 *
 * <p>Sender and receiver closure are separate so each endpoint can close its own half while the peer drains queued
 * payloads. Every state transition occurs under one lock and wakes all affected waiters.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class InMemoryChannel {

    /**
     * Maximum queued payload count.
     */
    private final int capacity;

    /**
     * Guards queue and closure flags.
     */
    @NotNull
    private final ReentrantLock lock = new ReentrantLock();

    /**
     * Wakes receivers when data or sender closure arrives.
     */
    @NotNull
    private final Condition notEmpty = this.lock.newCondition();

    /**
     * Wakes senders when space or either closure arrives.
     */
    @NotNull
    private final Condition notFull = this.lock.newCondition();

    /**
     * Owned payload copies in FIFO order.
     */
    @NotNull
    private final ArrayDeque<byte[]> queue = new ArrayDeque<>();

    /**
     * Records closure by the endpoint that sends into the channel.
     */
    private boolean senderClosed;

    /**
     * Records closure by the endpoint that receives from the channel.
     */
    private boolean receiverClosed;

    /**
     * Creates an empty bounded direction.
     *
     * @param capacity the positive queue capacity
     */
    InMemoryChannel(final int capacity) {
        this.capacity = capacity;
    }

    /**
     * Copies and enqueues one payload, waiting interruptibly for capacity.
     *
     * @param payload the caller-owned payload
     * @throws NullPointerException if {@code payload} is {@code null}
     * @throws IOException if either endpoint has closed its relevant channel half
     * @throws InterruptedIOException if interrupted while waiting, with interrupt status restored
     */
    void send(@NotNull final byte @NotNull [] payload) throws IOException {
        final byte[] copy = Objects.requireNonNull(payload, "payload").clone();
        this.lock.lock();
        try {
            this.checkSendOpen();
            while (this.queue.size() == this.capacity) {
                try {
                    this.notFull.await();
                } catch (final InterruptedException exception) {
                    Thread.currentThread().interrupt();
                    final InterruptedIOException interrupted = new InterruptedIOException("interrupted while sending");
                    interrupted.initCause(exception);
                    throw interrupted;
                }
                this.checkSendOpen();
            }
            this.queue.addLast(copy);
            this.notEmpty.signal();
        } finally {
            this.lock.unlock();
        }
    }

    /**
     * Removes one queued payload, waiting interruptibly until data or end of stream.
     *
     * @return the next owned payload, or {@code null} after receiver closure or a drained sender closure
     * @throws InterruptedIOException if interrupted while waiting, with interrupt status restored
     */
    byte @Nullable [] receive() throws InterruptedIOException {
        this.lock.lock();
        try {
            while (this.queue.isEmpty()) {
                if (this.receiverClosed || this.senderClosed) {
                    return null;
                }
                try {
                    this.notEmpty.await();
                } catch (final InterruptedException exception) {
                    Thread.currentThread().interrupt();
                    final InterruptedIOException interrupted =
                            new InterruptedIOException("interrupted while receiving");
                    interrupted.initCause(exception);
                    throw interrupted;
                }
            }
            if (this.receiverClosed) {
                return null;
            }
            final byte[] payload = this.queue.removeFirst();
            this.notFull.signal();
            return payload;
        } finally {
            this.lock.unlock();
        }
    }

    /**
     * Closes the sending endpoint and wakes blocked senders and receivers.
     */
    void closeSender() {
        this.lock.lock();
        try {
            this.senderClosed = true;
            this.notEmpty.signalAll();
            this.notFull.signalAll();
        } finally {
            this.lock.unlock();
        }
    }

    /**
     * Closes the receiving endpoint, discards queued data, and wakes all waiters.
     */
    void closeReceiver() {
        this.lock.lock();
        try {
            this.receiverClosed = true;
            this.queue.clear();
            this.notEmpty.signalAll();
            this.notFull.signalAll();
        } finally {
            this.lock.unlock();
        }
    }

    /**
     * Rejects a send after local or peer closure, giving local closure precedence.
     *
     * @throws IOException if sending can no longer complete
     */
    private void checkSendOpen() throws IOException {
        if (this.senderClosed) {
            throw new IOException("transport is closed");
        }
        if (this.receiverClosed) {
            throw new IOException("peer transport is closed");
        }
    }
}
