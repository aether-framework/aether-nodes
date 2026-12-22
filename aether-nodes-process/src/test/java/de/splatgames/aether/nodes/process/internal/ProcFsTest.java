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

package de.splatgames.aether.nodes.process.internal;

import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.List;
import java.util.Set;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.locks.LockSupport;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

/**
 * Verifies bounded Linux procfs pipe-holder and zombie metadata.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@Timeout(value = 60, unit = TimeUnit.SECONDS)
class ProcFsTest {

    @Test
    @Tag("linux")
    @DisplayName("Linux pipe identity scanning finds a child and excludes the current JVM")
    void findsPipeHolder() throws IOException, InterruptedException {
        assumeLinux();
        final Process process = new ProcessBuilder("/bin/sh", "-c", "sleep 5").start();
        try {
            final String pipe = awaitPipe(process.pid(), Duration.ofSeconds(60));
            final List<ProcessHandle> holders = ProcFs.pipeHolders(
                    Set.of(pipe), ProcessHandle.current().pid());
            assertAll(
                    () -> assertThat(pipe).matches("pipe:\\[\\d+]"),
                    () -> assertThat(holders).extracting(ProcessHandle::pid).contains(process.pid()),
                    () -> assertThat(holders).extracting(ProcessHandle::pid)
                            .doesNotContain(ProcessHandle.current().pid()));
        } finally {
            ProcessTree.terminate(process.toHandle(), Duration.ofMillis(50), Duration.ofMillis(200));
            process.waitFor(Duration.ofSeconds(60));
        }
    }

    @Test
    @Tag("linux")
    @DisplayName("Linux zombie state is recognized while live and missing pids remain false")
    void detectsZombie(@TempDir @NotNull final Path temporary) throws IOException, InterruptedException {
        assumeLinux();
        final Path pidFile = temporary.resolve("child.pid");
        final Path pidTemporary = temporary.resolve("child.tmp");
        final String script = "sleep 0.1 & pid=$!; printf '%s\n' \"$pid\" > '" + pidTemporary
                + "'; mv '" + pidTemporary + "' '" + pidFile + "'; exec sleep 30";
        final Process process = new ProcessBuilder("/bin/sh", "-c", script).start();
        try {
            final long zombiePid = awaitPidFile(pidFile, Duration.ofSeconds(60));
            awaitZombie(zombiePid, Duration.ofSeconds(60));
            assertAll(
                    () -> assertThat(ProcFs.isZombie(zombiePid)).isTrue(),
                    () -> assertThat(ProcFs.isZombie(process.pid())).isFalse(),
                    () -> assertThat(ProcFs.isZombie(Long.MAX_VALUE)).isFalse(),
                    () -> assertThat(ProcFs.pipeId(Long.MAX_VALUE, 1)).isNull(),
                    () -> assertThat(ProcFs.pipeHolders(Set.of("pipe:[missing]"), -1)).isEmpty());
        } finally {
            ProcessTree.terminate(process.toHandle(), Duration.ofMillis(50), Duration.ofMillis(200));
            process.waitFor(Duration.ofSeconds(60));
        }
    }

    /**
     * Ensures the host offers Linux procfs semantics.
     */
    private static void assumeLinux() {
        assumeTrue(OsFamily.current() == OsFamily.LINUX && Files.isDirectory(Path.of("/proc")),
                "Linux procfs is required");
    }

    /**
     * Polls for a pipe identity with a bounded monotonic deadline.
     *
     * @param pid child pid
     * @param bound maximum wait
     * @return pipe identity
     */
    @NotNull
    private static String awaitPipe(final long pid, @NotNull final Duration bound) {
        final long deadline = System.nanoTime() + bound.toNanos();
        String pipe = ProcFs.pipeId(pid, 1);
        while (pipe == null && System.nanoTime() - deadline < 0L) {
            LockSupport.parkNanos(Duration.ofMillis(5).toNanos());
            pipe = ProcFs.pipeId(pid, 1);
        }
        assertThat(pipe).as("pipe identity appeared within %s", bound).isNotNull();
        return pipe;
    }

    /**
     * Polls and parses an atomically small pid file.
     *
     * @param file pid file
     * @param bound maximum wait
     * @return parsed pid
     * @throws IOException if the final read fails
     */
    private static long awaitPidFile(@NotNull final Path file, @NotNull final Duration bound) throws IOException {
        final long deadline = System.nanoTime() + bound.toNanos();
        while (!Files.isRegularFile(file) && System.nanoTime() - deadline < 0L) {
            LockSupport.parkNanos(Duration.ofMillis(5).toNanos());
        }
        assertThat(file).as("pid file appeared within %s", bound).isRegularFile();
        return Long.parseLong(Files.readString(file).trim());
    }

    /**
     * Polls for the deterministic child zombie state.
     *
     * @param pid background child pid
     * @param bound maximum wait
     */
    private static void awaitZombie(final long pid, @NotNull final Duration bound) {
        final long deadline = System.nanoTime() + bound.toNanos();
        while (!ProcFs.isZombie(pid) && System.nanoTime() - deadline < 0L) {
            LockSupport.parkNanos(Duration.ofMillis(5).toNanos());
        }
        assertThat(ProcFs.isZombie(pid)).as("pid %s became a zombie within %s", pid, bound).isTrue();
    }
}
