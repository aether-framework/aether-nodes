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

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

import java.time.Duration;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;

/**
 * Tests bounded scheduling, task isolation and timer closure.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@Timeout(value = 60, unit = TimeUnit.SECONDS)
class ServerTimerTest {

    @Test
    @DisplayName("one-shot task runs on the named daemon timer thread")
    void runsOneShotTask() throws InterruptedException {
        final CountDownLatch ran = new CountDownLatch(1);
        final AtomicInteger observations = new AtomicInteger();
        try (ServerTimer timer = new ServerTimer()) {
            assertNotNull(timer.schedule(() -> {
                if (Thread.currentThread().isDaemon()
                        && Thread.currentThread().getName().equals("language-server-timer")) {
                    observations.incrementAndGet();
                }
                ran.countDown();
            }, Duration.ofMillis(1)));

            assertThat(ran.await(60, TimeUnit.SECONDS)).isTrue();
            assertThat(observations).hasValue(1);
        }
    }

    @Test
    @DisplayName("periodic task continues after an ordinary throwable")
    void isolatesPeriodicFailure() throws InterruptedException {
        final CountDownLatch secondRun = new CountDownLatch(1);
        final AtomicInteger runs = new AtomicInteger();
        try (ServerTimer timer = new ServerTimer()) {
            timer.scheduleWithFixedDelay(() -> {
                if (runs.incrementAndGet() == 1) {
                    throw new IllegalStateException("first");
                }
                secondRun.countDown();
            }, Duration.ofMillis(1));

            assertThat(secondRun.await(60, TimeUnit.SECONDS)).isTrue();
            assertThat(runs.get()).isGreaterThanOrEqualTo(2);
        }
    }

    @Test
    @DisplayName("close cancels delayed work, rejects later schedules and is idempotent")
    void closesIdempotently() throws InterruptedException {
        final CountDownLatch ran = new CountDownLatch(1);
        final ServerTimer timer = new ServerTimer();
        timer.schedule(ran::countDown, Duration.ofSeconds(1));

        timer.close();
        timer.close();

        assertThat(ran.await(100, TimeUnit.MILLISECONDS)).isFalse();
        assertNull(timer.schedule(() -> {
        }, Duration.ofMillis(1)));
        assertNull(timer.scheduleWithFixedDelay(() -> {
        }, Duration.ofMillis(1)));
    }

    @Test
    @DisplayName("scheduling rejects null tasks and non-positive delays")
    void rejectsInvalidSchedules() {
        try (ServerTimer timer = new ServerTimer()) {
            assertAll(
                    () -> assertThatNullPointerException()
                            .isThrownBy(() -> timer.schedule(null, Duration.ofMillis(1)))
                            .withMessage("task"),
                    () -> assertThatNullPointerException()
                            .isThrownBy(() -> timer.schedule(() -> {
                            }, null)).withMessage("duration"),
                    () -> assertThatIllegalArgumentException()
                            .isThrownBy(() -> timer.schedule(() -> {
                            }, Duration.ZERO)).withMessage("delay must be positive: PT0S"),
                    () -> assertThatIllegalArgumentException()
                            .isThrownBy(() -> timer.scheduleWithFixedDelay(() -> {
                            }, Duration.ofMillis(-1)))
                            .withMessage("delay must be positive: PT-0.001S"));
        }
    }
}
