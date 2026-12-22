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
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Tests client-process polling, visibility and closure behavior.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@Timeout(value = 60, unit = TimeUnit.SECONDS)
class ClientProcessWatcherTest {

    @Test
    @DisplayName("first observed process death cancels every poll and reports once")
    void reportsFirstDeathOnce() throws InterruptedException {
        final AtomicBoolean alive = new AtomicBoolean(true);
        final AtomicInteger callbacks = new AtomicInteger();
        final AtomicLong exitedPid = new AtomicLong();
        final CountDownLatch exited = new CountDownLatch(1);
        try (ServerTimer timer = new ServerTimer();
             ClientProcessWatcher watcher = new ClientProcessWatcher(
                     timer, Duration.ofMillis(10), ignored -> alive::get, pid -> {
                         exitedPid.set(pid);
                         callbacks.incrementAndGet();
                         exited.countDown();
                     })) {
            assertThat(watcher.watch(42)).isTrue();
            alive.set(false);

            assertThat(exited.await(60, TimeUnit.SECONDS)).isTrue();
            final CountDownLatch observationWindow = new CountDownLatch(1);
            timer.schedule(observationWindow::countDown, Duration.ofMillis(50));
            assertThat(observationWindow.await(60, TimeUnit.SECONDS)).isTrue();
            assertThat(exitedPid).hasValue(42);
            assertThat(callbacks).hasValue(1);
        }
    }

    @Test
    @DisplayName("non-positive, invisible and duplicate process identifiers are not watched")
    void rejectsUnwatchableProcesses() {
        try (ServerTimer timer = new ServerTimer();
             ClientProcessWatcher watcher = new ClientProcessWatcher(
                     timer, Duration.ofMillis(10), pid -> pid == 7 ? () -> true : null, ignored -> {
                     })) {
            assertAll(
                    () -> assertThat(watcher.watch(0)).isFalse(),
                    () -> assertThat(watcher.watch(-1)).isFalse(),
                    () -> assertThat(watcher.watch(Long.MAX_VALUE)).isFalse(),
                    () -> assertThat(watcher.watch(7)).isTrue(),
                    () -> assertThat(watcher.watch(7)).isFalse());
        }
    }

    @Test
    @DisplayName("close suppresses a death callback racing an active probe")
    void closeSuppressesRacingCallback() throws InterruptedException {
        final CountDownLatch probing = new CountDownLatch(1);
        final CountDownLatch release = new CountDownLatch(1);
        final CountDownLatch callback = new CountDownLatch(1);
        try (ServerTimer timer = new ServerTimer()) {
            final ClientProcessWatcher watcher = new ClientProcessWatcher(
                    timer, Duration.ofMillis(1), ignored -> () -> {
                        probing.countDown();
                        try {
                            if (!release.await(60, TimeUnit.SECONDS)) {
                                throw new AssertionError("process probe was not released");
                            }
                        } catch (final InterruptedException interrupted) {
                            Thread.currentThread().interrupt();
                            throw new AssertionError("process probe was interrupted", interrupted);
                        }
                        return false;
                    }, ignored -> callback.countDown());
            assertThat(watcher.watch(8)).isTrue();
            assertThat(probing.await(60, TimeUnit.SECONDS)).isTrue();

            watcher.close();
            watcher.close();
            release.countDown();

            assertThat(callback.await(100, TimeUnit.MILLISECONDS)).isFalse();
            assertThat(watcher.watch(9)).isFalse();
        }
    }

    @Test
    @DisplayName("system watcher accepts the current process and ignores an invisible identifier")
    void probesSystemProcesses() {
        try (ServerTimer timer = new ServerTimer();
             ClientProcessWatcher watcher = ClientProcessWatcher.system(timer, ignored -> {
             })) {
            assertThat(watcher.watch(ProcessHandle.current().pid())).isTrue();
            assertThat(watcher.watch(Long.MAX_VALUE)).isFalse();
        }
    }

    @Test
    @DisplayName("constructor rejects null collaborators and non-positive intervals")
    void rejectsInvalidConfiguration() {
        try (ServerTimer timer = new ServerTimer()) {
            assertAll(
                    () -> assertThatNullPointerException().isThrownBy(() -> new ClientProcessWatcher(
                            null, Duration.ofMillis(1), ignored -> () -> true, ignored -> {
                            })).withMessage("timer"),
                    () -> assertThatNullPointerException().isThrownBy(() -> new ClientProcessWatcher(
                            timer, null, ignored -> () -> true, ignored -> {
                            })).withMessage("interval"),
                    () -> assertThatNullPointerException().isThrownBy(() -> new ClientProcessWatcher(
                            timer, Duration.ofMillis(1), null, ignored -> {
                            })).withMessage("probe"),
                    () -> assertThatNullPointerException().isThrownBy(() -> new ClientProcessWatcher(
                            timer, Duration.ofMillis(1), ignored -> () -> true, null)).withMessage("onExit"),
                    () -> assertThatIllegalArgumentException().isThrownBy(() -> new ClientProcessWatcher(
                            timer, Duration.ZERO, ignored -> () -> true, ignored -> {
                            })).withMessage("interval must be positive: PT0S"));
        }
    }
}
