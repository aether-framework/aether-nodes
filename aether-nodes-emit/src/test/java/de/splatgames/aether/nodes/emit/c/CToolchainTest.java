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

package de.splatgames.aether.nodes.emit.c;

import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;
import java.util.concurrent.locks.LockSupport;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Verifies interruption cleanup for process trees started by {@link CToolchain}.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@Tag("toolchain")
class CToolchainTest {

    /**
     * Maximum time for the interrupted worker to finish cleanup.
     */
    private static final long WORKER_JOIN_MILLIS = 60_000;

    /**
     * Maximum time to observe the shell's child-pid handoff.
     */
    private static final long FILE_WAIT_MILLIS = 60_000;

    /**
     * Poll interval while awaiting an owned child-process handoff.
     */
    private static final long FILE_POLL_NANOS = TimeUnit.MILLISECONDS.toNanos(10);

    /**
     * Maximum time to observe and reap each owned process after forced destruction.
     */
    private static final long CLEANUP_WAIT_SECONDS = 60;

    @Test
    @DisplayName("interrupting an owned child wait destroys its descendants when a POSIX shell is available")
    void destroysDescendantsOnInterruptedWait(@NotNull @TempDir final Path temporaryDirectory)
            throws IOException, InterruptedException {
        assumePosixShell();
        final AtomicReference<Throwable> failure = new AtomicReference<>();
        final Thread worker = Thread.ofPlatform().start(() -> runInterruptedChild(temporaryDirectory, failure));
        final Path childPidFile = temporaryDirectory.resolve("child-pid");
        awaitFile(childPidFile);
        final long childPid = Long.parseLong(Files.readString(childPidFile, StandardCharsets.US_ASCII).strip());
        final ProcessHandle child = ProcessHandle.of(childPid)
                .orElseThrow(() -> new AssertionError("owned shell descendant disappeared before interruption"));

        worker.interrupt();
        worker.join(WORKER_JOIN_MILLIS);
        try {
            assertThat(worker.isAlive()).as("interrupted child runner").isFalse();
            assertThat(failure.get()).isInstanceOf(AssertionError.class);
            awaitExit(child);
            assertThat(child.isAlive()).as("owned shell descendant after parent cleanup").isFalse();
        } finally {
            destroyOwnedProcessTree(child);
        }
    }

    /**
     * Skips the shell-specific process-tree assertion without an executable POSIX shell.
     */
    private static void assumePosixShell() {
        final String operatingSystem = System.getProperty("os.name", "").toLowerCase(Locale.ROOT);
        Assumptions.assumeFalse(operatingSystem.contains("win"), "POSIX shell required for child cleanup probe");
        Assumptions.assumeTrue(Files.isExecutable(Path.of("/bin/sh")),
                "executable /bin/sh required for child cleanup probe");
    }

    /**
     * Waits for one child-created file without an unbounded test poll.
     *
     * @param file the expected handoff file
     * @throws AssertionError if the child does not create the file within the bound
     */
    private static void awaitFile(@NotNull final Path file) {
        final long deadline = System.nanoTime() + TimeUnit.MILLISECONDS.toNanos(FILE_WAIT_MILLIS);
        while (!Files.exists(file) && System.nanoTime() < deadline) {
            LockSupport.parkNanos(FILE_POLL_NANOS);
        }
        assertThat(Files.exists(file)).as("child process handoff file").isTrue();
    }

    /**
     * Starts a shell that creates a background descendant which can survive parent-only termination.
     *
     * @param temporaryDirectory the common child working directory
     * @param failure the worker failure destination
     */
    private static void runInterruptedChild(@NotNull final Path temporaryDirectory,
                                            @NotNull final AtomicReference<Throwable> failure) {
        try {
            CToolchain.run(List.of("/bin/sh", "-c", "(while :; do sleep 1; done) & child=$!; "
                    + "printf '%s\\n' \"$child\" > child-pid; while :; do sleep 1; done"),
                    temporaryDirectory,
                    "interrupted-child");
        } catch (final IOException | AssertionError expected) {
            failure.set(expected);
        }
    }

    /**
     * Waits for asynchronous forced destruction of one owned descendant.
     *
     * @param process the process expected to exit
     * @throws InterruptedException if the test thread is interrupted while waiting
     * @throws AssertionError if the process does not exit within the cleanup bound
     */
    private static void awaitExit(@NotNull final ProcessHandle process) throws InterruptedException {
        try {
            process.onExit().get(CLEANUP_WAIT_SECONDS, TimeUnit.SECONDS);
        } catch (final java.util.concurrent.ExecutionException | java.util.concurrent.TimeoutException failure) {
            throw new AssertionError("owned shell descendant survived parent cleanup", failure);
        }
    }

    /**
     * Removes the exact owned descendant process if the assertion intentionally exposes a cleanup failure.
     *
     * @param root the recorded owned child process
     */
    private static void destroyOwnedProcessTree(@NotNull final ProcessHandle root) {
        final List<ProcessHandle> processes = new ArrayList<>(root.descendants().toList());
        processes.add(root);
        for (final ProcessHandle process : processes) {
            process.destroyForcibly();
        }
        for (final ProcessHandle process : processes) {
            try {
                process.onExit().get(CLEANUP_WAIT_SECONDS, TimeUnit.SECONDS);
            } catch (final InterruptedException interrupted) {
                Thread.currentThread().interrupt();
                throw new AssertionError("interrupted while reaping owned test process", interrupted);
            } catch (final java.util.concurrent.ExecutionException | java.util.concurrent.TimeoutException failure) {
                throw new AssertionError("owned test process survived forced cleanup", failure);
            }
        }
    }
}
