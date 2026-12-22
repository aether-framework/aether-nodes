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

import de.splatgames.aether.nodes.control.CancellationSource;
import de.splatgames.aether.nodes.control.CancelledException;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.locks.LockSupport;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Tests how a repeated request gives its place away and gets a new one.
 *
 * @author Erik Pförtner
 * @since 0.2.0
 */
@Timeout(value = 60, unit = TimeUnit.SECONDS)
class WorkPermitsTest {

    /**
     * Longest wait for one coordination step in seconds.
     */
    private static final long BOUND = 20;

    /**
     * Cancellation of the repeated request.
     */
    @NotNull
    private final CancellationSource request = CancellationSource.create();

    @Test
    @DisplayName("the permit is free during the wait and taken for the repetition")
    void givesThePermitBackDuringTheWait() {
        final WorkPermits permits = held(1);

        final Integer free = permits.repeatAfter(permits::availablePermits, this.request.token());

        assertThat(free).isEqualTo(1);
        assertThat(permits.availablePermits()).isZero();
        permits.endRepetition();
        permits.release();
        assertThat(permits.availablePermits()).isEqualTo(1);
    }

    @Test
    @DisplayName("a request that gives up or fails during the wait leaves the number of permits unchanged")
    void keepsTheNumberOfPermitsWithoutARepetition() {
        final WorkPermits permits = held(2);

        assertThat(permits.<String>repeatAfter(() -> null, this.request.token())).isNull();
        permits.release();
        assertThat(permits.availablePermits()).isEqualTo(2);

        assertThat(permits.tryAcquire()).isTrue();
        assertThatThrownBy(() -> permits.repeatAfter(() -> {
            throw new IllegalStateException("failed");
        }, this.request.token())).isInstanceOf(IllegalStateException.class).hasMessage("failed");
        permits.release();
        assertThat(permits.availablePermits()).isEqualTo(2);
    }

    @Test
    @DisplayName("a cancelled request stops waiting for a permit and leaves the place of the repetition")
    void cancelsTheWaitForAPermit() throws Exception {
        final WorkPermits permits = held(1);
        final FutureTask<String> repetition = new FutureTask<>(() -> permits.repeatAfter(() -> {
            assertThat(permits.tryAcquire()).isTrue();
            return "next";
        }, this.request.token()));
        Thread.ofVirtual().start(repetition);
        awaitQueued(permits);

        this.request.cancel();

        assertThatThrownBy(() -> repetition.get(BOUND, TimeUnit.SECONDS))
                .isInstanceOf(ExecutionException.class)
                .hasCauseInstanceOf(CancelledException.class);
        permits.release();
        assertThat(permits.availablePermits()).isZero();
        try (CancellationSource next = CancellationSource.create()) {
            assertThat(permits.repeatAfter(() -> "next", next.token())).isEqualTo("next");
        }
        permits.endRepetition();
        permits.release();
        assertThat(permits.availablePermits()).isEqualTo(1);
    }

    @Test
    @DisplayName("an interrupted thread takes no permit and stays interrupted")
    void stopsWhenInterrupted() {
        final WorkPermits permits = held(1);

        final String result = permits.repeatAfter(() -> {
            Thread.currentThread().interrupt();
            return "next";
        }, this.request.token());

        assertThat(Thread.interrupted()).isTrue();
        assertThat(result).isNull();
        permits.release();
        assertThat(permits.availablePermits()).isEqualTo(1);
    }

    @Test
    @DisplayName("a request that waits for its first run comes before a repetition")
    void queuesBehindWaitingRequests() throws Exception {
        final WorkPermits permits = held(1);
        final List<String> order = new CopyOnWriteArrayList<>();
        final FutureTask<Boolean> first = new FutureTask<>(() -> {
            final boolean taken = permits.tryAcquire(BOUND, TimeUnit.SECONDS);
            order.add("first run");
            permits.release();
            return taken;
        });
        Thread.ofVirtual().start(first);
        awaitQueued(permits);

        permits.repeatAfter(() -> "next", this.request.token());
        order.add("repetition");

        assertThat(first.get(BOUND, TimeUnit.SECONDS)).isTrue();
        assertThat(order).containsExactly("first run", "repetition");
    }

    /**
     * Waits until one thread waits for a permit.
     *
     * @param permits permits under test
     */
    private static void awaitQueued(@NotNull final WorkPermits permits) {
        final long limit = System.nanoTime() + TimeUnit.SECONDS.toNanos(BOUND);
        while (permits.getQueueLength() == 0) {
            assertThat(System.nanoTime() - limit).as("time past the limit for the request to wait").isNegative();
            LockSupport.parkNanos(100_000);
        }
    }

    /**
     * Creates permits of which the calling request holds one.
     *
     * @param permits number of permits
     * @return permits with one taken
     */
    @NotNull
    private static WorkPermits held(final int permits) {
        final WorkPermits result = new WorkPermits(permits);
        assertThat(result.tryAcquire()).isTrue();
        return result;
    }
}
