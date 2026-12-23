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
import de.splatgames.aether.nodes.control.CancelledException;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.locks.LockSupport;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Tests the number of permits and the order in which waiting places take them.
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
     * Names of the places in the order in which they got a permit.
     */
    @NotNull
    private final List<String> order = new CopyOnWriteArrayList<>();

    @Test
    @DisplayName("a place holds one permit and gives it back once")
    void countsThePermits() throws Exception {
        final WorkPermits permits = new WorkPermits(2);
        final WorkPermits.Place place = permits.arrive();

        place.take(false, Cancellation.none());
        assertThat(permits.free()).isEqualTo(1);
        place.giveBack();
        place.giveBack();
        assertThat(permits.free()).isEqualTo(2);
        place.take(true, Cancellation.none());
        assertThat(permits.free()).isEqualTo(1);
        place.giveBack();
        assertThat(permits.free()).isEqualTo(2);
    }

    @Test
    @DisplayName("waiting places take the permit in the order of their arrival, not of their wait")
    void followsTheOrderOfArrival() throws Exception {
        final WorkPermits permits = new WorkPermits(1);
        final WorkPermits.Place holder = held(permits);
        final WorkPermits.Place first = permits.arrive();
        final WorkPermits.Place second = permits.arrive();
        final WorkPermits.Place third = permits.arrive();
        final List<FutureTask<Boolean>> tasks = new ArrayList<>();
        tasks.add(this.passing(permits, third, false, "third"));
        tasks.add(this.passing(permits, first, false, "first"));
        tasks.add(this.passing(permits, second, false, "second"));

        holder.giveBack();

        awaitAll(tasks);
        assertThat(this.order).containsExactly("first", "second", "third");
        assertThat(permits.free()).isEqualTo(1);
    }

    @Test
    @DisplayName("a place that gave its permit back comes before places that arrived later")
    void keepsTheNumberOfAPlaceThatStepsAside() throws Exception {
        final WorkPermits permits = new WorkPermits(1);
        final WorkPermits.Place aside = held(permits);
        final WorkPermits.Place later = permits.arrive();
        aside.giveBack();
        final WorkPermits.Place holder = permits.arrive();
        holder.take(false, Cancellation.none());
        final List<FutureTask<Boolean>> tasks = new ArrayList<>();
        tasks.add(this.passing(permits, later, false, "later"));
        tasks.add(this.passing(permits, aside, false, "aside"));

        holder.giveBack();

        awaitAll(tasks);
        assertThat(this.order).containsExactly("aside", "later");
    }

    @Test
    @DisplayName("a request that waits for its first run comes before one that starts again")
    void queuesRepeatedWorkBehindWaitingRequests() throws Exception {
        final WorkPermits permits = new WorkPermits(1);
        final WorkPermits.Place repeated = held(permits);
        repeated.giveBack();
        final WorkPermits.Place holder = held(permits);
        final WorkPermits.Place waiting = permits.arrive();
        final List<FutureTask<Boolean>> tasks = new ArrayList<>();
        tasks.add(this.passing(permits, waiting, false, "first run"));
        tasks.add(this.passing(permits, repeated, true, "repetition"));

        holder.giveBack();

        awaitAll(tasks);
        assertThat(this.order).containsExactly("first run", "repetition");
    }

    @Test
    @DisplayName("repeated work leaves the last of several permits to a new request")
    void keepsOnePermitFreeOfRepeatedWork() throws Exception {
        final WorkPermits permits = new WorkPermits(2);
        final WorkPermits.Place working = permits.arrive();
        working.take(true, Cancellation.none());
        final FutureTask<Boolean> repeated = this.passing(permits, permits.arrive(), true, "repeated");
        final WorkPermits.Place fresh = permits.arrive();

        fresh.take(false, Cancellation.none());

        assertThat(permits.free()).isZero();
        fresh.giveBack();
        assertThat(permits.free()).isEqualTo(1);
        assertThat(repeated.isDone()).isFalse();
        working.giveBack();
        awaitAll(List.of(repeated));
        assertThat(permits.free()).isEqualTo(2);
    }

    @Test
    @DisplayName("a cancellation wakes a waiting place, which takes no permit and blocks nobody")
    void cancelsTheWait() throws Exception {
        final WorkPermits permits = new WorkPermits(1);
        final WorkPermits.Place holder = held(permits);
        try (CancellationSource request = CancellationSource.create()) {
            final WorkPermits.Place cancelled = permits.arrive();
            final FutureTask<Boolean> waiting = new FutureTask<>(() -> {
                cancelled.take(false, request.token());
                return true;
            });
            Thread.ofVirtual().start(waiting);
            awaitWaiting(permits, 1);
            final FutureTask<Boolean> next = this.passing(permits, permits.arrive(), false, "next");

            request.cancel();

            assertThatThrownBy(() -> waiting.get(BOUND, TimeUnit.SECONDS))
                    .isInstanceOf(ExecutionException.class)
                    .hasCauseInstanceOf(CancelledException.class);
            assertThat(permits.free()).isZero();
            assertThat(permits.waiting()).isEqualTo(1);
            holder.giveBack();
            awaitAll(List.of(next));
            assertThat(permits.free()).isEqualTo(1);
            assertThatThrownBy(() -> cancelled.take(false, request.token())).isInstanceOf(CancelledException.class);
            assertThat(permits.free()).isEqualTo(1);
        }
    }

    @Test
    @DisplayName("an interrupted thread takes no permit")
    void stopsWhenInterrupted() {
        final WorkPermits permits = new WorkPermits(1);

        Thread.currentThread().interrupt();

        assertThatThrownBy(() -> permits.arrive().take(false, Cancellation.none()))
                .isInstanceOf(InterruptedException.class);
        assertThat(permits.free()).isEqualTo(1);
        assertThat(permits.waiting()).isZero();
    }

    /**
     * Creates a place that holds a permit.
     *
     * @param permits permits with a free one
     * @return place with a permit
     * @throws InterruptedException if the test is interrupted
     */
    @NotNull
    private static WorkPermits.Place held(@NotNull final WorkPermits permits) throws InterruptedException {
        final WorkPermits.Place place = permits.arrive();
        place.take(false, Cancellation.none());
        return place;
    }

    /**
     * Lets a place wait for a permit, note its name and give the permit back.
     *
     * @param permits permits without a free one for the place
     * @param place place that waits
     * @param again whether the place starts its work again
     * @param name name for the order
     * @return task that waits already
     */
    @NotNull
    private FutureTask<Boolean> passing(@NotNull final WorkPermits permits, @NotNull final WorkPermits.Place place,
            final boolean again, @NotNull final String name) {
        final int before = permits.waiting();
        final FutureTask<Boolean> task = new FutureTask<>(() -> {
            place.take(again, Cancellation.none());
            this.order.add(name);
            place.giveBack();
            return true;
        });
        Thread.ofVirtual().start(task);
        awaitWaiting(permits, before + 1);
        return task;
    }

    /**
     * Waits until a number of places wait for a permit.
     *
     * @param permits permits under test
     * @param count expected number
     */
    private static void awaitWaiting(@NotNull final WorkPermits permits, final int count) {
        final long limit = System.nanoTime() + TimeUnit.SECONDS.toNanos(BOUND);
        while (permits.waiting() != count) {
            assertThat(System.nanoTime() - limit).as("time past the limit for the place to wait").isNegative();
            LockSupport.parkNanos(100_000);
        }
    }

    /**
     * Waits for the end of tasks and passes a failure on.
     *
     * @param tasks started tasks
     * @throws Exception if a task fails or does not end in time
     */
    private static void awaitAll(@NotNull final List<FutureTask<Boolean>> tasks) throws Exception {
        for (final FutureTask<Boolean> task : tasks) {
            assertThat(task.get(BOUND, TimeUnit.SECONDS)).isTrue();
        }
    }
}
