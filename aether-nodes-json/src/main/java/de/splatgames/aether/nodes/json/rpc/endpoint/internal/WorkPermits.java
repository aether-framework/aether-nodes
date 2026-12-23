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
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.VisibleForTesting;

import java.util.Comparator;
import java.util.Objects;
import java.util.TreeSet;
import java.util.concurrent.locks.Condition;
import java.util.concurrent.locks.ReentrantLock;

/**
 * Bounds how many asynchronous tasks work at once and decides which one is next.
 *
 * <p>Every request gets a {@link Place} when it arrives. Of the places that wait, the one with the lowest number takes
 * the next free permit. A task that gives its permit back for a while keeps its number, so it loses nothing to requests
 * that arrived later.
 *
 * <p>A task that starts its work again gets a new number behind everything that waits. Fewer such tasks than permits
 * work at once, so with two permits or more at least one stays free for a request that has not run yet.
 *
 * <p>All methods are thread-safe. A waiting place sleeps until it is its turn or its cancellation wakes it.
 *
 * @author Erik Pförtner
 * @since 0.2.0
 */
@ApiStatus.Internal
public final class WorkPermits {

    /**
     * Guards every mutable field of the permits and of their places.
     */
    @NotNull
    private final ReentrantLock lock = new ReentrantLock();

    /**
     * Places that wait for a permit, lowest number first.
     */
    @NotNull
    private final TreeSet<Place> waiting = new TreeSet<>(Comparator.comparingLong((final Place place) -> place.number));

    /**
     * Number of the last place.
     */
    private long lastNumber;

    /**
     * Permits that nobody holds.
     */
    private int free;

    /**
     * Number of further permits that repeated work may take.
     */
    private int freeForRepeated;

    /**
     * Creates permits that nobody holds.
     *
     * @param count positive number of tasks that work at once
     */
    public WorkPermits(final int count) {
        this.free = count;
        this.freeForRepeated = Math.max(1, count - 1);
    }

    /**
     * Creates the place of a request that has just arrived.
     *
     * @return place without a permit, behind every earlier one
     */
    @NotNull
    public Place arrive() {
        this.lock.lock();
        try {
            return new Place(++this.lastNumber);
        } finally {
            this.lock.unlock();
        }
    }

    /**
     * Returns the number of free permits.
     *
     * @return permits that nobody holds at this moment
     */
    @VisibleForTesting
    int free() {
        this.lock.lock();
        try {
            return this.free;
        } finally {
            this.lock.unlock();
        }
    }

    /**
     * Returns the number of waiting places.
     *
     * <p>A test that ends such a wait has to know that it has begun.
     *
     * @return places that wait for a permit at this moment
     */
    @VisibleForTesting
    int waiting() {
        this.lock.lock();
        try {
            return this.waiting.size();
        } finally {
            this.lock.unlock();
        }
    }

    /**
     * Finds the place that takes the next permit. The caller holds the lock.
     *
     * @return first waiting place that a free permit fits, or {@code null} for none
     */
    @Nullable
    private Place next() {
        if (this.free > 0) {
            for (final Place place : this.waiting) {
                if (!place.repeated || this.freeForRepeated > 0) {
                    return place;
                }
            }
        }
        return null;
    }

    /**
     * Wakes the place that takes the next permit. The caller holds the lock.
     */
    private void wakeNext() {
        final Place next = this.next();
        if (next != null) {
            next.turn.signal();
        }
    }

    /**
     * Stands for one request in the order of the waiting ones and holds at most one permit.
     *
     * @author Erik Pförtner
     * @since 0.2.0
     */
    public final class Place {

        /**
         * Signalled when this place may be next and when its cancellation was requested.
         */
        @NotNull
        private final Condition turn = WorkPermits.this.lock.newCondition();

        /**
         * Position in the order; it changes only while the place does not wait.
         */
        private long number;

        /**
         * Whether the task has started its work again.
         */
        private boolean repeated;

        /**
         * Whether the place holds a permit.
         */
        private boolean held;

        /**
         * Creates a place without a permit.
         *
         * @param number position in the order
         */
        private Place(final long number) {
            this.number = number;
        }

        /**
         * Waits for a permit. The place must not hold one.
         *
         * @param again whether the task starts its work again and therefore moves behind every waiting place
         * @param cancellation cancellation that ends the wait; only the token of a {@link CancellationSource} wakes a
         *                     waiting place
         * @throws InterruptedException if the thread is interrupted; the place then holds no permit
         * @throws de.splatgames.aether.nodes.control.CancelledException if cancellation is requested; the place then
         *                                                               holds no permit
         * @throws NullPointerException if {@code cancellation} is {@code null}
         */
        public void take(final boolean again, @NotNull final Cancellation cancellation) throws InterruptedException {
            Objects.requireNonNull(cancellation, "cancellation");
            final WorkPermits permits = WorkPermits.this;
            try (CancellationSource watched = CancellationSource.linkedTo(cancellation)) {
                watched.onCancel(this::wake);
                permits.lock.lockInterruptibly();
                try {
                    if (again) {
                        this.number = ++permits.lastNumber;
                        this.repeated = true;
                    }
                    permits.waiting.add(this);
                    try {
                        cancellation.checkCancelled();
                        while (!this.equals(permits.next())) {
                            this.turn.await();
                            cancellation.checkCancelled();
                        }
                        this.count(-1);
                        this.held = true;
                    } finally {
                        permits.waiting.remove(this);
                        permits.wakeNext();
                    }
                } finally {
                    permits.lock.unlock();
                }
            }
        }

        /**
         * Gives the permit back if the place holds one.
         */
        public void giveBack() {
            final WorkPermits permits = WorkPermits.this;
            permits.lock.lock();
            try {
                if (this.held) {
                    this.held = false;
                    this.count(1);
                    permits.wakeNext();
                }
            } finally {
                permits.lock.unlock();
            }
        }

        /**
         * Counts a permit that this place takes or gives back. The caller holds the lock.
         *
         * @param change {@code -1} for a taken permit, {@code 1} for a returned one
         */
        private void count(final int change) {
            WorkPermits.this.free += change;
            if (this.repeated) {
                WorkPermits.this.freeForRepeated += change;
            }
        }

        /**
         * Lets the place look at its cancellation.
         */
        private void wake() {
            WorkPermits.this.lock.lock();
            try {
                this.turn.signal();
            } finally {
                WorkPermits.this.lock.unlock();
            }
        }
    }
}
