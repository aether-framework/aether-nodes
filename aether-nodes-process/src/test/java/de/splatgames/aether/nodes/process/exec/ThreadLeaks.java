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

package de.splatgames.aether.nodes.process.exec;

import org.jetbrains.annotations.NotNull;

import java.time.Duration;
import java.util.List;
import java.util.concurrent.locks.LockSupport;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Records a process-test baseline and checks that process workers and descendants settle.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class ThreadLeaks {

    /**
     * Poll interval while asynchronous workers finish.
     */
    private static final long POLL_NANOS = 5_000_000L;

    /**
     * Process worker thread prefixes that must not survive a test class.
     */
    private static final List<String> WORKER_PREFIXES = List.of(
            "aether-exec-pump-",
            "aether-exec-stdin-",
            "aether-exec-exit-",
            "aether-exec-terminate-",
            "aether-exec-linger-");

    /**
     * Number of live descendants before the process tests start.
     */
    private final long descendantBaseline;

    /**
     * Creates a baseline for the current JVM.
     *
     * @param descendantBaseline live descendant count
     */
    private ThreadLeaks(final long descendantBaseline) {
        this.descendantBaseline = descendantBaseline;
    }

    /**
     * Captures the current descendant count.
     *
     * @return baseline helper
     */
    @NotNull
    static ThreadLeaks capture() {
        return new ThreadLeaks(ProcessHandle.current().descendants().filter(ProcessHandle::isAlive).count());
    }

    /**
     * Polls until no execution worker remains and the descendant count returns to the baseline.
     *
     * @param bound maximum settlement wait
     */
    void assertRestored(@NotNull final Duration bound) {
        final long deadline = System.nanoTime() + bound.toNanos();
        List<String> workers = liveWorkers();
        long descendants = liveDescendants();
        while ((!workers.isEmpty() || descendants != this.descendantBaseline)
                && System.nanoTime() - deadline < 0L) {
            LockSupport.parkNanos(POLL_NANOS);
            workers = liveWorkers();
            descendants = liveDescendants();
        }
        assertThat(workers).as("execution worker threads after %s", bound).isEmpty();
        assertThat(descendants).as("live descendants after %s", bound).isEqualTo(this.descendantBaseline);
    }

    /**
     * Lists live process worker names in deterministic order.
     *
     * @return immutable sorted names
     */
    @NotNull
    private static List<String> liveWorkers() {
        return Thread.getAllStackTraces().keySet().stream()
                .filter(Thread::isAlive)
                .map(Thread::getName)
                .filter(ThreadLeaks::isWorker)
                .sorted()
                .toList();
    }

    /**
     * Tests whether a thread name belongs to one execution worker family.
     *
     * @param name thread name
     * @return {@code true} for a tracked execution worker
     */
    private static boolean isWorker(@NotNull final String name) {
        return WORKER_PREFIXES.stream().anyMatch(name::startsWith);
    }

    /**
     * Counts live descendants of the current test JVM.
     *
     * @return live descendant count
     */
    private static long liveDescendants() {
        return ProcessHandle.current().descendants().filter(ProcessHandle::isAlive).count();
    }
}
