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
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies that transferred inbound byte costs remain retained until dispatch releases them.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class InboundQueueTest {

    @Test
    @DisplayName("taking an item retains its bytes until the dispatcher releases it")
    void retainsTakenItemBytesUntilRelease() throws InterruptedException {
        final InboundQueue queue = new InboundQueue(1);
        final Inbound first = new Inbound(null, null, 1);
        final Inbound second = new Inbound(null, null, 1);
        assertThat(queue.offer(first)).isTrue();
        final Inbound taken = queue.take();
        final CountDownLatch started = new CountDownLatch(1);
        final AtomicBoolean admitted = new AtomicBoolean();
        final Thread waiter = Thread.ofVirtual().unstarted(() -> {
            started.countDown();
            try {
                admitted.set(queue.offer(second));
            } catch (final InterruptedException exception) {
                Thread.currentThread().interrupt();
                throw new AssertionError("waiting offer was interrupted", exception);
            }
        });
        waiter.start();
        try {
            assertThat(started.await(60, TimeUnit.SECONDS)).isTrue();
            awaitWaiting(waiter);

            assertThat(admitted).isFalse();
        } finally {
            queue.release(taken);
            waiter.join(Duration.ofSeconds(60));
        }
        assertAll(
                () -> assertThat(waiter.isAlive()).isFalse(),
                () -> assertThat(admitted).isTrue());
        queue.release(second);
    }

    /**
     * Waits for a queue offer to park on its byte budget.
     *
     * @param thread the bounded virtual offer thread
     */
    private static void awaitWaiting(@NotNull final Thread thread) {
        final long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(60);
        while (thread.getState() != Thread.State.WAITING && System.nanoTime() - deadline < 0) {
            Thread.onSpinWait();
        }
        assertThat(thread.getState()).isEqualTo(Thread.State.WAITING);
    }
}
