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

import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies byte-budget admission, wake-up, closure, and overflow-safe arithmetic.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class QueueBudgetTest {

    @Test
    @DisplayName("one item larger than capacity is admitted while the budget is empty")
    void admitsOversizedItemWhenEmpty() throws InterruptedException {
        final QueueBudget budget = new QueueBudget(1);

        final boolean acquired = budget.acquire(100);

        assertAll(
                () -> assertThat(acquired).isTrue(),
                () -> assertThat(budget.used()).isEqualTo(100));
        budget.release(100);
        assertThat(budget.used()).isZero();
    }

    @Test
    @DisplayName("a second item waits until retained bytes are released")
    void blocksAtCapacity() throws InterruptedException {
        final QueueBudget budget = new QueueBudget(1);
        assertThat(budget.acquire(1)).isTrue();
        final CountDownLatch started = new CountDownLatch(1);
        final AtomicBoolean acquired = new AtomicBoolean();
        final Thread waiter = Thread.ofVirtual().unstarted(() -> {
            started.countDown();
            try {
                acquired.set(budget.acquire(1));
            } catch (final InterruptedException exception) {
                Thread.currentThread().interrupt();
            }
        });
        waiter.start();
        assertThat(started.await(60, TimeUnit.SECONDS)).isTrue();
        awaitWaiting(waiter);

        budget.release(1);
        waiter.join(Duration.ofSeconds(60));

        assertAll(
                () -> assertThat(waiter.isAlive()).isFalse(),
                () -> assertThat(acquired).isTrue(),
                () -> assertThat(budget.used()).isEqualTo(1));
        budget.release(1);
    }

    @Test
    @DisplayName("close wakes a blocked acquirer with false and rejects later acquisition")
    void closeWakesWaiter() throws InterruptedException {
        final QueueBudget budget = new QueueBudget(1);
        assertThat(budget.acquire(1)).isTrue();
        final CountDownLatch started = new CountDownLatch(1);
        final AtomicBoolean result = new AtomicBoolean(true);
        final Thread waiter = Thread.ofVirtual().unstarted(() -> {
            started.countDown();
            try {
                result.set(budget.acquire(1));
            } catch (final InterruptedException exception) {
                Thread.currentThread().interrupt();
            }
        });
        waiter.start();
        assertThat(started.await(60, TimeUnit.SECONDS)).isTrue();
        awaitWaiting(waiter);

        budget.close();
        waiter.join(Duration.ofSeconds(60));

        assertAll(
                () -> assertThat(waiter.isAlive()).isFalse(),
                () -> assertThat(result).isFalse(),
                () -> assertThat(budget.acquire(0)).isFalse());
    }

    @Test
    @DisplayName("capacity arithmetic near Long.MAX_VALUE does not overflow")
    void handlesLongCapacity() throws InterruptedException {
        final QueueBudget budget = new QueueBudget(Long.MAX_VALUE);
        assertThat(budget.acquire(Long.MAX_VALUE - 1)).isTrue();
        final AtomicBoolean result = new AtomicBoolean();
        final CountDownLatch started = new CountDownLatch(1);
        final Thread waiter = Thread.ofVirtual().unstarted(() -> {
            started.countDown();
            try {
                result.set(budget.acquire(2));
            } catch (final InterruptedException exception) {
                Thread.currentThread().interrupt();
            }
        });
        waiter.start();
        assertThat(started.await(60, TimeUnit.SECONDS)).isTrue();
        awaitWaiting(waiter);

        budget.release(Long.MAX_VALUE - 1);
        waiter.join(Duration.ofSeconds(60));

        assertAll(
                () -> assertThat(waiter.isAlive()).isFalse(),
                () -> assertThat(result).isTrue(),
                () -> assertThat(budget.used()).isEqualTo(2));
    }

    @Test
    @DisplayName("invalid capacities and byte counts are rejected")
    void rejectsInvalidValues() throws InterruptedException {
        final QueueBudget budget = new QueueBudget(2);
        assertThat(budget.acquire(1)).isTrue();
        assertAll(
                () -> assertThatIllegalArgumentException().isThrownBy(() -> new QueueBudget(0)),
                () -> assertThatIllegalArgumentException().isThrownBy(() -> budget.acquire(-1)),
                () -> assertThatIllegalArgumentException().isThrownBy(() -> budget.release(-1)),
                () -> assertThatIllegalArgumentException().isThrownBy(() -> budget.release(2)));
    }

    /**
     * Spins for at most one second until the virtual thread is parked in its condition wait.
     *
     * @param thread the bounded test waiter
     */
    private static void awaitWaiting(@NotNull final Thread thread) {
        final long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(60);
        while (thread.getState() != Thread.State.WAITING && System.nanoTime() - deadline < 0) {
            Thread.onSpinWait();
        }
        assertThat(thread.getState()).isEqualTo(Thread.State.WAITING);
    }
}
