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

import de.splatgames.aether.nodes.control.Cancellation;
import de.splatgames.aether.nodes.control.CancellationSource;
import de.splatgames.aether.nodes.process.internal.OsFamily;
import de.splatgames.aether.nodes.process.internal.ProcFs;
import de.splatgames.aether.nodes.process.internal.ProcessTree;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;
import java.util.concurrent.atomic.AtomicReferenceArray;
import java.util.concurrent.locks.LockSupport;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalStateException;
import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertTimeoutPreemptively;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

/**
 * Verifies asynchronous process ownership, waiting, process-tree cleanup, and lingering stream handling.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@Timeout(value = 60, unit = TimeUnit.SECONDS)
class RunningProcessTest {

    /**
     * Seconds a child process gets for startup, work and ordinary exit before being treated as hung.
     */
    private static final long CHILD_PROCESS_SECONDS = 20L;

    /**
     * Wait for the result of a child that never ends completely.
     */
    @NotNull
    private static final Duration NEVER_ENDING_BOUND = Duration.ofSeconds(20);

    /**
     * Poll interval for procfs state checks.
     */
    private static final long POLL_NANOS = 5_000_000L;

    /**
     * Per-class process and worker baseline.
     */
    @NotNull
    private static ThreadLeaks leaks = ThreadLeaks.capture();

    /**
     * Records the baseline after test discovery has initialized the class.
     */
    @BeforeAll
    static void captureLeakBaseline() {
        leaks = ThreadLeaks.capture();
    }

    /**
     * Checks bounded asynchronous cleanup after the final process scenario.
     */
    @AfterAll
    static void assertNoLeaks() {
        leaks.assertRestored(Duration.ofSeconds(60));
    }

    @Test
    @DisplayName("capture pumps start before start returns and let a mebibyte-writing child exit")
    void startsPumpsBeforeReturning(@TempDir @NotNull final Path temporary) {
        final Path pidFile = temporary.resolve("child.pid");
        try (RunningProcess process = Exec.start(
                FakeTools.command("pid-file:" + pidFile, "out:1048576"),
                FakeTools.fastLimits(),
                Streams.capture())) {
            final long pid = FakeTools.awaitPidFile(pidFile, Duration.ofSeconds(60));
            assertThat(process.pid()).isEqualTo(pid);
            FakeTools.awaitDead(pid, Duration.ofSeconds(60));
            final ExecResult result = process.await(Cancellation.NONE);
            assertAll(
                    () -> assertThat(result.outcome()).isEqualTo(new ExecOutcome.Exited(0)),
                    () -> assertThat(result.stdout().totalBytes()).isEqualTo(1_048_576L),
                    () -> assertThat(process.isAlive()).isFalse());
        }
    }

    @Test
    @Tag("linux")
    @DisplayName("Linux pipe discovery kills a lingering inherited writer before returning capture")
    void killsLingeringLinuxWriter(@TempDir @NotNull final Path temporary) {
        assumeTrue(OsFamily.current() == OsFamily.LINUX, "Linux procfs pipe discovery is required");
        final Path grandchildFile = temporary.resolve("grandchild.pid");
        final Command command = FakeTools.command(
                "spawn:2", "pid-file:" + grandchildFile, "sleep:60000",
                "await-file:" + grandchildFile);
        final ExecResult result = Exec.run(command, FakeTools.fastLimits(), Cancellation.NONE);
        final long grandchild = FakeTools.awaitPidFile(grandchildFile, Duration.ofSeconds(60));
        FakeTools.awaitDead(grandchild, Duration.ofSeconds(60));
        assertAll(
                () -> assertThat(result.outcome()).isEqualTo(new ExecOutcome.Exited(0)),
                () -> assertThat(result.killedLingeringDescendants()).isTrue(),
                () -> assertThat(result.streamsDetached()).isFalse());
    }

    @Test
    @Tag("linux")
    @DisplayName("Linux settles clean capture without waiting for the lingering-writer grace")
    void settlesCleanCaptureWithoutDrainGrace() {
        assumeTrue(OsFamily.current() == OsFamily.LINUX, "Linux procfs pipe discovery is required");
        final ExecLimits limits = FakeTools.fastLimits().withDrainGrace(Duration.ofMinutes(1));
        final ExecResult result = Exec.run(
                Command.of("/bin/sh", "-c", "sleep 0.1"), limits, Cancellation.NONE);
        assertAll(
                () -> assertThat(result.outcome()).isEqualTo(new ExecOutcome.Exited(0)),
                () -> assertThat(result.killedLingeringDescendants()).isFalse(),
                () -> assertThat(result.streamsDetached()).isFalse());
    }

    @Test
    @DisplayName("portable lingering handling detaches capture without claiming a kill")
    void detachesUnknownLingeringWriter(@TempDir @NotNull final Path temporary) {
        final Path grandchildFile = temporary.resolve("grandchild.pid");
        final Command command = FakeTools.command(
                "spawn:2", "pid-file:" + grandchildFile, "sleep:60000",
                "await-file:" + grandchildFile);
        long grandchild = -1L;
        try {
            try (RunningProcess process = Exec.start(
                    command, FakeTools.fastLimits(), Streams.capture(), false,
                    RunningProcess.FILE_POLL_INTERVAL)) {
                grandchild = FakeTools.awaitPidFile(grandchildFile, Duration.ofSeconds(60));
                final ExecResult result = process.await(Cancellation.NONE);
                assertAll(
                        () -> assertThat(result.outcome()).isEqualTo(new ExecOutcome.Exited(0)),
                        () -> assertThat(result.streamsDetached()).isTrue(),
                        () -> assertThat(result.killedLingeringDescendants()).isFalse());
            }
        } finally {
            killPid(grandchild);
        }
    }

    @Test
    @DisplayName("close terminates a ready three-level tree and remains idempotent")
    void closesThreeLevelTree(@TempDir @NotNull final Path temporary) {
        final Path rootFile = temporary.resolve("root.pid");
        final Path grandchildFile = temporary.resolve("grandchild.pid");
        final Path greatGrandchildFile = temporary.resolve("great-grandchild.pid");
        final Command command = FakeTools.command(
                "pid-file:" + rootFile,
                "spawn:5",
                "pid-file:" + grandchildFile,
                "spawn:2", "pid-file:" + greatGrandchildFile, "sleep:60000",
                "sleep:60000",
                "await-file:" + greatGrandchildFile,
                "sleep:60000");
        final RunningProcess process = Exec.start(command, FakeTools.fastLimits(), Streams.capture());
        final long root = FakeTools.awaitPidFile(rootFile, Duration.ofSeconds(60));
        final long grandchild = FakeTools.awaitPidFile(grandchildFile, Duration.ofSeconds(60));
        final long greatGrandchild = FakeTools.awaitPidFile(greatGrandchildFile, Duration.ofSeconds(60));
        assertAll(
                () -> assertThat(process.pid()).isEqualTo(root),
                () -> assertThat(process.isAlive()).isTrue());
        process.close();
        process.close();
        FakeTools.awaitDead(root, Duration.ofSeconds(60));
        FakeTools.awaitDead(grandchild, Duration.ofSeconds(60));
        FakeTools.awaitDead(greatGrandchild, Duration.ofSeconds(60));
        assertAll(
                () -> assertThat(process.isAlive()).isFalse(),
                () -> assertThatIllegalStateException().isThrownBy(() -> process.await(Duration.ZERO)));
    }

    @Test
    @Tag("linux")
    @DisplayName("Linux zombie descendants count as dead during bounded cancellation")
    void treatsZombieAsDead(@TempDir @NotNull final Path temporary) {
        assumeTrue(OsFamily.current() == OsFamily.LINUX, "Linux procfs zombie state is required");
        final Path zombieFile = temporary.resolve("zombie.pid");
        final Path zombieTemporary = temporary.resolve("zombie.tmp");
        final String script = "sleep 0.1 & pid=$!; printf '%s\n' \"$pid\" > '" + zombieTemporary
                + "'; mv '" + zombieTemporary + "' '" + zombieFile + "'; exec sleep 30";
        try (RunningProcess process = Exec.start(
                Command.of("/bin/sh", "-c", script),
                FakeTools.fastLimits(),
                Streams.capture())) {
            final long zombie = FakeTools.awaitPidFile(zombieFile, Duration.ofSeconds(60));
            awaitZombie(zombie, Duration.ofSeconds(60));
            process.requestKill(KillReason.CANCELLED, 0L);
            final ExecResult result = process.await(Cancellation.NONE);
            assertThat(result.outcome()).isEqualTo(new ExecOutcome.Cancelled(0));
        }
    }

    @Test
    @Tag("linux")
    @Tag("toolchain")
    @DisplayName("Linux cancellation terminates a process whose leader exited while a worker remains live")
    void terminatesLeaderExitedProcess(@TempDir @NotNull final Path temporary)
            throws IOException, InterruptedException {
        assumeTrue(OsFamily.current() == OsFamily.LINUX && Files.isExecutable(Path.of("/usr/bin/cc")),
                "Linux with /usr/bin/cc is required");
        final Path program = compileLeaderExitedProgram(temporary);
        final RunningProcess process = Exec.start(
                Command.of(program.toString()),
                FakeTools.fastLimits().withTimeout(Duration.ofSeconds(30)),
                Streams.capture());
        try {
            awaitLeaderExitedWithWorker(process.pid(), Duration.ofSeconds(60));
            assertThat(process.isAlive()).isTrue();
            process.requestKill(KillReason.CANCELLED, 0L);
            final ExecResult result = process.await(Duration.ofSeconds(60));
            assertAll(
                    () -> assertThat(result).isNotNull(),
                    () -> assertThat(result.outcome()).isEqualTo(new ExecOutcome.Cancelled(0)),
                    () -> assertThat(process.isAlive()).isFalse());
        } finally {
            killPid(process.pid());
            process.close();
        }
    }

    @Test
    @DisplayName("observation waits preserve interruption while cancellation waits terminate")
    void handlesInterruptedWaits(@TempDir @NotNull final Path temporary) throws InterruptedException {
        final Path pidFile = temporary.resolve("child.pid");
        try (RunningProcess process = Exec.start(
                FakeTools.command("pid-file:" + pidFile, "sleep:60000"),
                FakeTools.fastLimits(),
                Streams.capture())) {
            FakeTools.awaitPidFile(pidFile, Duration.ofSeconds(60));
            assertAll(
                    () -> assertThat(process.await(Duration.ZERO)).isNull(),
                    () -> assertThat(process.await(Duration.ofMillis(-5))).isNull());

            final AtomicReference<ExecResult> observed = new AtomicReference<>();
            final AtomicBoolean observationInterrupted = new AtomicBoolean();
            final CountDownLatch observing = new CountDownLatch(1);
            final Thread observer = Thread.ofPlatform().unstarted(() -> {
                observing.countDown();
                observed.set(process.await(Duration.ofSeconds(60)));
                observationInterrupted.set(Thread.currentThread().isInterrupted());
            });
            observer.start();
            assertThat(observing.await(60, TimeUnit.SECONDS)).isTrue();
            observer.interrupt();
            join(observer, Duration.ofSeconds(60));

            final AtomicReference<ExecResult> cancelled = new AtomicReference<>();
            final AtomicBoolean cancellationInterrupted = new AtomicBoolean();
            final CountDownLatch awaiting = new CountDownLatch(1);
            final Thread waiter = Thread.ofPlatform().unstarted(() -> {
                awaiting.countDown();
                cancelled.set(process.await(Cancellation.NONE));
                cancellationInterrupted.set(Thread.currentThread().isInterrupted());
            });
            waiter.start();
            assertThat(awaiting.await(60, TimeUnit.SECONDS)).isTrue();
            waiter.interrupt();
            join(waiter, Duration.ofSeconds(60));
            assertAll(
                    () -> assertThat(observed.get()).isNull(),
                    () -> assertThat(observationInterrupted).isTrue(),
                    () -> assertThat(cancelled.get()).isNotNull(),
                    () -> assertThat(cancelled.get().outcome()).isEqualTo(new ExecOutcome.Cancelled(0)),
                    () -> assertThat(cancellationInterrupted).isTrue());
        }
    }

    @Test
    @DisplayName("repeated and concurrent waits return one result instance")
    void sharesStableResultAcrossWaiters(@TempDir @NotNull final Path temporary)
            throws IOException, InterruptedException {
        final Path pidFile = temporary.resolve("child.pid");
        final Path release = temporary.resolve("release");
        try (RunningProcess process = Exec.start(
                FakeTools.command("pid-file:" + pidFile, "await-file:" + release),
                FakeTools.fastLimits(),
                Streams.capture())) {
            final long pid = FakeTools.awaitPidFile(pidFile, Duration.ofSeconds(60));
            final int count = 4;
            final CountDownLatch entered = new CountDownLatch(count);
            final AtomicReferenceArray<ExecResult> results = new AtomicReferenceArray<>(count);
            final List<Thread> waiters = new ArrayList<>();
            for (int index = 0; index < count; index++) {
                final int slot = index;
                final Thread waiter = Thread.ofPlatform().unstarted(() -> {
                    entered.countDown();
                    results.set(slot, process.await(Cancellation.NONE));
                });
                waiters.add(waiter);
                waiter.start();
            }
            assertThat(entered.await(60, TimeUnit.SECONDS)).isTrue();
            Files.writeString(release, "go");
            for (final Thread waiter : waiters) {
                join(waiter, Duration.ofSeconds(60));
            }
            final ExecResult first = results.get(0);
            assertAll(
                    () -> assertThat(process.pid()).isEqualTo(pid),
                    () -> assertThat(first.outcome()).isEqualTo(new ExecOutcome.Exited(0)),
                    () -> assertThat(process.await(Duration.ZERO)).isSameAs(first),
                    () -> assertThat(process.await(Cancellation.NONE)).isSameAs(first));
            for (int index = 1; index < count; index++) {
                assertThat(results.get(index)).isSameAs(first);
            }
            process.requestKill(KillReason.TIMEOUT, 0L);
            assertThat(process.await(Duration.ZERO)).isSameAs(first);
        }
    }

    @Test
    @DisplayName("kill requests after direct exit during drain retain the child exit outcome")
    void ignoresKillRequestedAfterExitDuringDrain(@TempDir @NotNull final Path temporary) {
        final Path grandchildFile = temporary.resolve("grandchild.pid");
        final Command command = FakeTools.command(
                "spawn:2", "pid-file:" + grandchildFile, "sleep:60000",
                "await-file:" + grandchildFile);
        long grandchild = -1L;
        try {
            try (RunningProcess process = Exec.start(
                    command, FakeTools.fastLimits(), Streams.capture(), false,
                    RunningProcess.FILE_POLL_INTERVAL)) {
                grandchild = FakeTools.awaitPidFile(grandchildFile, Duration.ofSeconds(60));
                FakeTools.awaitDead(process.pid(), Duration.ofSeconds(60));
                assertThat(process.await(Duration.ZERO)).isNull();
                process.requestKill(KillReason.TIMEOUT, 0L);
                assertThat(process.await(Cancellation.NONE).outcome()).isEqualTo(new ExecOutcome.Exited(0));
            }
        } finally {
            killPid(grandchild);
        }
    }

    @Test
    @DisplayName("kill requests after the OS reaped the child retain its exit before the JDK records it")
    void ignoresKillRequestedBeforeJdkRecordsExit() throws IOException, InterruptedException {
        assumeTrue(!OsFamily.current().isWindows(), "a POSIX shell is required");
        final Process real = new ProcessBuilder("/bin/sh", "-c", "exit 3").start();
        assertThat(real.waitFor(CHILD_PROCESS_SECONDS, TimeUnit.SECONDS))
                .as("shell exited within %s seconds", CHILD_PROCESS_SECONDS)
                .isTrue();
        final LaggingProcess lagging = new LaggingProcess(real);
        try (RunningProcess process = RunningProcess.started(
                Command.of("/bin/sh", "-c", "exit 3"),
                Path.of("/bin/sh"),
                FakeTools.fastLimits(),
                Streams.capture(),
                lagging,
                null,
                System.nanoTime(),
                false,
                RunningProcess.FILE_POLL_INTERVAL)) {
            try {
                final boolean alive = process.isAlive();
                process.requestKill(KillReason.TIMEOUT, 0L);
                lagging.release();
                final ExecResult result = process.await(Duration.ofSeconds(60));
                assertAll(
                        () -> assertThat(alive).isFalse(),
                        () -> assertThat(result).isNotNull(),
                        () -> assertThat(result.outcome()).isEqualTo(new ExecOutcome.Exited(3)));
            } finally {
                lagging.release();
            }
        }
    }

    @Test
    @DisplayName("a killed child whose exit code is known settles only after it has ended completely")
    void settlesKilledChildOnlyAfterItsEnd() throws IOException {
        final Command command = FakeTools.command("sleep:60000");
        final List<String> launch = new ArrayList<>(List.of(command.program()));
        launch.addAll(command.arguments());
        final Process real = new ProcessBuilder(launch).start();
        final LaggingProcess lagging = LaggingProcess.withEarlyExitCode(real);
        final Duration bound = Duration.ofSeconds(60);
        try (RunningProcess process = RunningProcess.started(
                command,
                FakeTools.javaExecutable(),
                FakeTools.fastLimits().withTimeout(null).withKillWait(bound),
                Streams.capture(),
                lagging,
                null,
                System.nanoTime(),
                false,
                RunningProcess.FILE_POLL_INTERVAL)) {
            try {
                process.requestKill(KillReason.CANCELLED, 0L);
                final long deadline = System.nanoTime() + bound.toNanos();
                while (!lagging.endAwaited() && process.await(Duration.ZERO) == null
                        && System.nanoTime() - deadline < 0L) {
                    LockSupport.parkNanos(POLL_NANOS);
                }
                final ExecResult early = process.await(Duration.ZERO);
                lagging.release();
                final ExecResult result = process.await(bound);
                assertAll(
                        () -> assertThat(early).as("result before the child had ended").isNull(),
                        () -> assertThat(result).isNotNull(),
                        () -> assertThat(result.outcome()).isEqualTo(new ExecOutcome.Cancelled(0)));
            } finally {
                lagging.release();
            }
        } finally {
            real.destroyForcibly();
        }
    }

    @Test
    @DisplayName("a child that exits but never ends completely settles with its exit code after one kill wait")
    void settlesExitedChildThatNeverEnds() throws IOException, InterruptedException {
        final Duration killWait = Duration.ofMillis(400);
        final long started = System.nanoTime();
        try (RunningProcess process = startNeverEnding(
                "exit:3", FakeTools.fastLimits().withTimeout(null).withKillWait(killWait))) {
            final ExecResult result = process.await(NEVER_ENDING_BOUND);
            final long waited = System.nanoTime() - started;
            assertAll(
                    () -> assertThat(result).isNotNull(),
                    () -> assertThat(result.outcome()).isEqualTo(new ExecOutcome.Exited(3)),
                    () -> assertThat(waited).isGreaterThanOrEqualTo(killWait.toNanos()));
        }
    }

    @Test
    @DisplayName("a timeout after the exit of a child that never ends completely retains the exit code")
    void settlesNeverEndingChildWhenTimeoutFollowsExit() throws IOException, InterruptedException {
        try (RunningProcess process = startNeverEnding("exit:3", FakeTools.fastLimits()
                .withTimeout(Duration.ofMillis(50)))) {
            final ExecResult result = process.await(NEVER_ENDING_BOUND);
            assertThat(result).isNotNull();
            assertThat(result.outcome()).isEqualTo(new ExecOutcome.Exited(3));
        }
    }

    @Test
    @DisplayName("a cancellation after the exit of a child that never ends completely returns with the exit code")
    void settlesNeverEndingChildWhenCancellationFollowsExit() throws IOException, InterruptedException {
        try (RunningProcess process = startNeverEnding("exit:3", FakeTools.fastLimits().withTimeout(null))) {
            final ExecResult result = assertTimeoutPreemptively(
                    NEVER_ENDING_BOUND, () -> process.await(cancelled()));
            assertThat(result.outcome()).isEqualTo(new ExecOutcome.Exited(3));
        }
    }

    @Test
    @DisplayName("a child that times out and then never ends completely settles as timed out")
    void settlesNeverEndingChildAfterTimeout() throws IOException, InterruptedException {
        final Duration timeout = Duration.ofMillis(200);
        try (RunningProcess process = startNeverEnding(
                "sleep:60000", FakeTools.fastLimits().withTimeout(timeout))) {
            final ExecResult result = process.await(NEVER_ENDING_BOUND);
            assertThat(result).isNotNull();
            assertThat(result.outcome()).isEqualTo(new ExecOutcome.TimedOut(timeout, 0));
        }
    }

    @Test
    @DisplayName("a child that is cancelled and then never ends completely settles as cancelled")
    void settlesNeverEndingChildAfterCancellation() throws IOException, InterruptedException {
        try (RunningProcess process = startNeverEnding(
                "sleep:60000", FakeTools.fastLimits().withTimeout(null))) {
            final ExecResult result = assertTimeoutPreemptively(
                    NEVER_ENDING_BOUND, () -> process.await(cancelled()));
            assertThat(result.outcome()).isEqualTo(new ExecOutcome.Cancelled(0));
        }
    }

    @Test
    @Tag("linux")
    @Tag("toolchain")
    @DisplayName("a leader-exited process with churning workers is never classified as a zombie")
    void doesNotClassifyLeaderExitedThreadChurnAsZombie(@TempDir @NotNull final Path temporary)
            throws IOException, InterruptedException {
        assumeTrue(OsFamily.current() == OsFamily.LINUX && Files.isExecutable(Path.of("/usr/bin/cc")),
                "Linux with /usr/bin/cc is required");
        final Path fixture = compileLeaderExitedProgram(temporary);
        final Process process = new ProcessBuilder(fixture.toString(), "thread-churn").start();
        try {
            awaitLeaderExitedWithWorker(process.pid(), Duration.ofSeconds(60));
            for (int attempt = 0; attempt < 20_000; attempt++) {
                assertThat(ProcFs.isZombie(process.pid()))
                        .as("thread-churn process stayed live on scan %s", attempt)
                        .isFalse();
            }
        } finally {
            ProcessTree.terminate(process.toHandle(), Duration.ofMillis(50), Duration.ofMillis(200));
            assertThat(process.waitFor(60, TimeUnit.SECONDS)).as("thread-churn process exited within two seconds")
                    .isTrue();
        }
    }

    @Test
    @Tag("linux")
    @Tag("toolchain")
    @DisplayName("a fully zombie direct child retains its exit outcome before the JDK records it")
    void ignoresKillRequestedForZombieBeforeJdkRecordsExit(@TempDir @NotNull final Path temporary)
            throws IOException, InterruptedException {
        assumeTrue(OsFamily.current() == OsFamily.LINUX && Files.isExecutable(Path.of("/usr/bin/cc")),
                "Linux with /usr/bin/cc is required");
        final Path fixture = compileLeaderExitedProgram(temporary);
        final Path zombieFile = temporary.resolve("zombie.pid");
        final Process holder = new ProcessBuilder(
                fixture.toString(), "zombie-holder", zombieFile.toString()).start();
        try {
            final long zombiePid = FakeTools.awaitPidFile(zombieFile, Duration.ofSeconds(60));
            awaitZombie(zombiePid, Duration.ofSeconds(60));
            final Process exited = new ProcessBuilder("/bin/sh", "-c", "exit 3").start();
            assertThat(exited.waitFor(CHILD_PROCESS_SECONDS, TimeUnit.SECONDS))
                    .as("shell exited within %s seconds", CHILD_PROCESS_SECONDS)
                    .isTrue();
            final ProcessHandle zombie = ProcessHandle.of(zombiePid)
                    .orElseThrow(() -> new AssertionError("zombie pid disappeared before wrapping"));
            final LaggingProcess lagging = new LaggingProcess(exited, zombiePid, zombie);
            try (RunningProcess process = RunningProcess.started(
                    Command.of("/bin/sh", "-c", "exit 3"),
                    Path.of("/bin/sh"),
                    FakeTools.fastLimits(),
                    Streams.capture(),
                    lagging,
                    null,
                    System.nanoTime(),
                    false,
                    RunningProcess.FILE_POLL_INTERVAL)) {
                try {
                    final boolean alive = process.isAlive();
                    process.requestKill(KillReason.TIMEOUT, 0L);
                    lagging.release();
                    final ExecResult result = process.await(Duration.ofSeconds(60));
                    assertAll(
                            () -> assertThat(alive).isFalse(),
                            () -> assertThat(result).isNotNull(),
                            () -> assertThat(result.outcome()).isEqualTo(new ExecOutcome.Exited(3)));
                } finally {
                    lagging.release();
                }
            }
        } finally {
            ProcessTree.terminate(holder.toHandle(), Duration.ofMillis(50), Duration.ofMillis(200));
            assertThat(holder.waitFor(60, TimeUnit.SECONDS)).as("zombie holder exited within two seconds").isTrue();
        }
    }

    @Test
    @DisplayName("close on a TERM-ignoring child is bounded and permanently closes waits")
    void closesTermIgnoringChild(@TempDir @NotNull final Path temporary) {
        final Path pidFile = temporary.resolve("child.pid");
        final ExecLimits limits = FakeTools.fastLimits()
                .withKillGrace(Duration.ofMillis(200))
                .withKillWait(Duration.ofMillis(500));
        final RunningProcess process = Exec.start(
                FakeTools.command("ignore-term", "pid-file:" + pidFile, "sleep:60000"),
                limits,
                Streams.capture());
        final long pid = FakeTools.awaitPidFile(pidFile, Duration.ofSeconds(60));
        process.close();
        process.close();
        FakeTools.awaitDead(pid, Duration.ofSeconds(60));
        assertAll(
                () -> assertThat(process.pid()).isEqualTo(pid),
                () -> assertThat(process.isAlive()).isFalse(),
                () -> assertThatIllegalStateException().isThrownBy(() -> process.await(Cancellation.NONE)));
    }

    /**
     * Compiles Linux fixtures for a leader-exited process and a parent retaining a zombie child.
     *
     * @param temporary directory for the source and executable
     * @return absolute executable path
     * @throws IOException if the source or compiler process cannot be created
     * @throws InterruptedException if the compiler wait is interrupted
     */
    @NotNull
    private static Path compileLeaderExitedProgram(@NotNull final Path temporary)
            throws IOException, InterruptedException {
        final Path source = temporary.resolve("leader-exits.c");
        final Path program = temporary.resolve("leader-exits");
        Files.writeString(source, """
                #include <pthread.h>
                #include <stdio.h>
                #include <string.h>
                #include <unistd.h>

                static void *wait_for_signal(void *ignored) {
                    (void) ignored;
                    for (;;) {
                        pause();
                    }
                }

                static void *churn_threads(void *ignored) {
                    (void) ignored;
                    pthread_t successor;
                    if (pthread_create(&successor, NULL, churn_threads, NULL) != 0) {
                        _exit(1);
                    }
                    pthread_detach(successor);
                    return NULL;
                }

                static int hold_zombie(char *pid_file) {
                    pid_t child = fork();
                    if (child < 0) {
                        return 1;
                    }
                    if (child == 0) {
                        _exit(0);
                    }
                    FILE *file = fopen(pid_file, "w");
                    if (file == NULL) {
                        return 2;
                    }
                    fprintf(file, "%ld\\n", (long) child);
                    fclose(file);
                    for (;;) {
                        pause();
                    }
                }

                int main(int argc, char **argv) {
                    if (argc == 3 && strcmp(argv[1], "zombie-holder") == 0) {
                        return hold_zombie(argv[2]);
                    }
                    pthread_t worker;
                    if (argc == 2 && strcmp(argv[1], "thread-churn") == 0) {
                        if (pthread_create(&worker, NULL, churn_threads, NULL) != 0) {
                            return 1;
                        }
                        pthread_detach(worker);
                    } else if (pthread_create(&worker, NULL, wait_for_signal, NULL) != 0) {
                        return 1;
                    }
                    pthread_exit(NULL);
                }
                """, StandardCharsets.US_ASCII);
        final Process compiler = new ProcessBuilder(
                "/usr/bin/cc", "-pthread", "-o", program.toString(), source.toString()).start();
        assertThat(compiler.waitFor(CHILD_PROCESS_SECONDS, TimeUnit.SECONDS))
                .as("C compiler exited within %s seconds", CHILD_PROCESS_SECONDS)
                .isTrue();
        assertThat(compiler.exitValue()).as("C compiler succeeded").isZero();
        return program;
    }

    /**
     * Waits until procfs identifies a zombie group leader that still owns a second task.
     *
     * @param pid direct-child process id
     * @param bound maximum observation time
     */
    private static void awaitLeaderExitedWithWorker(final long pid, @NotNull final Duration bound) {
        final long deadline = System.nanoTime() + bound.toNanos();
        while ((leaderState(pid) != 'Z' || taskCount(pid) < 2L) && System.nanoTime() - deadline < 0L) {
            LockSupport.parkNanos(POLL_NANOS);
        }
        assertAll(
                () -> assertThat(leaderState(pid)).as("leader state within %s", bound).isEqualTo('Z'),
                () -> assertThat(taskCount(pid)).as("live task count within %s", bound).isGreaterThanOrEqualTo(2L));
    }

    /**
     * Reads the Linux state character of one process-group leader.
     *
     * @param pid process id
     * @return state character, or {@code '\\0'} when procfs metadata is unavailable
     */
    private static char leaderState(final long pid) {
        try {
            final String stat = Files.readString(
                    Path.of("/proc", Long.toString(pid), "stat"), StandardCharsets.US_ASCII);
            final int close = stat.lastIndexOf(')');
            return close >= 0 && close + 2 < stat.length() && stat.charAt(close + 1) == ' '
                    ? stat.charAt(close + 2)
                    : '\0';
        } catch (final IOException exception) {
            return '\0';
        }
    }

    /**
     * Counts tasks presently visible for one Linux process group.
     *
     * @param pid process id
     * @return visible task count, or zero when procfs metadata is unavailable
     */
    private static long taskCount(final long pid) {
        try (final var tasks = Files.list(Path.of("/proc", Long.toString(pid), "task"))) {
            return tasks.count();
        } catch (final IOException exception) {
            return 0L;
        }
    }

    /**
     * Waits for a thread with a hard bound and asserts that it ended.
     *
     * @param thread test thread
     * @param bound maximum join duration
     * @throws InterruptedException if the test thread is interrupted
     */
    private static void join(@NotNull final Thread thread, @NotNull final Duration bound) throws InterruptedException {
        thread.join(bound.toMillis());
        assertThat(thread.isAlive()).as("thread ended within %s", bound).isFalse();
    }

    /**
     * Polls until procfs reports a zombie state.
     *
     * @param pid candidate zombie pid
     * @param bound maximum wait
     */
    private static void awaitZombie(final long pid, @NotNull final Duration bound) {
        final long deadline = System.nanoTime() + bound.toNanos();
        while (!ProcFs.isZombie(pid) && System.nanoTime() - deadline < 0L) {
            LockSupport.parkNanos(POLL_NANOS);
        }
        assertThat(ProcFs.isZombie(pid)).as("pid %s became zombie within %s", pid, bound).isTrue();
    }

    /**
     * Forcibly kills a known test pid and waits for it to disappear.
     *
     * @param pid pid, or negative when startup failed before publication
     */
    private static void killPid(final long pid) {
        if (pid < 0L) {
            return;
        }
        final @Nullable ProcessHandle handle = ProcessHandle.of(pid).orElse(null);
        if (handle != null && handle.isAlive()) {
            final boolean signalled = handle.destroyForcibly();
            assertThat(signalled).isTrue();
            FakeTools.awaitDead(pid, Duration.ofSeconds(60));
        }
    }

    /**
     * Starts a fake tool whose exit code becomes known but which never ends completely.
     *
     * <p>A tool that exits by itself has done so before the handle is created.
     *
     * @param token the only fake-tool action, {@code exit:} or {@code sleep:}
     * @param limits process limits
     * @return the live handle
     * @throws IOException if the tool cannot be started
     * @throws InterruptedException if the wait for the exit is interrupted
     */
    @NotNull
    private static RunningProcess startNeverEnding(@NotNull final String token, @NotNull final ExecLimits limits)
            throws IOException, InterruptedException {
        final Command command = FakeTools.command(token);
        final List<String> launch = new ArrayList<>(List.of(command.program()));
        launch.addAll(command.arguments());
        final Process real = new ProcessBuilder(launch).start();
        if (token.startsWith("exit:")) {
            assertThat(real.waitFor(CHILD_PROCESS_SECONDS, TimeUnit.SECONDS))
                    .as("tool exited within %s seconds", CHILD_PROCESS_SECONDS)
                    .isTrue();
        }
        return RunningProcess.started(
                command,
                FakeTools.javaExecutable(),
                limits,
                Streams.capture(),
                LaggingProcess.withEarlyExitCode(real),
                null,
                System.nanoTime(),
                false,
                RunningProcess.FILE_POLL_INTERVAL);
    }

    /**
     * Creates a token that is already cancelled.
     *
     * @return the cancelled token
     */
    @NotNull
    private static Cancellation cancelled() {
        try (CancellationSource source = CancellationSource.create()) {
            source.cancel();
            return source.token();
        }
    }

    /**
     * Delegates to an exited child while withholding its exit status, as the JDK does until its reaper thread has run.
     *
     * <p>{@link #toHandle()} can report a separately observed reaped or fully zombie process while
     * {@link #exitValue()}, {@link #isAlive()} and {@link #waitFor()} behave as for a running process until
     * {@link #release()} is called. With an early exit code, {@link #exitValue()} answers as soon as the delegate has
     * exited, as on Windows, where the exit code is known before the process has released its files.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class LaggingProcess extends Process {

        /**
         * The exited child supplying streams and an eventual exit status.
         */
        @NotNull
        private final Process delegate;

        /**
         * Process id reported before the JDK exit status is released.
         */
        private final long pid;

        /**
         * Operating-system handle reported before the JDK exit status is released.
         */
        @NotNull
        private final ProcessHandle handle;

        /**
         * Opens once the exit status may be reported.
         */
        @NotNull
        private final CountDownLatch released = new CountDownLatch(1);

        /**
         * Opens once the exit observer and the terminator both wait for the end of the process.
         */
        @NotNull
        private final CountDownLatch endAwaited = new CountDownLatch(2);

        /**
         * Whether the exit status is reported before the release.
         */
        private final boolean earlyExitCode;

        /**
         * Wraps one exited child using its own process identity.
         *
         * @param delegate the exited child
         */
        private LaggingProcess(@NotNull final Process delegate) {
            this(delegate, delegate.pid(), delegate.toHandle());
        }

        /**
         * Wraps one child that reports its exit status before it has ended completely.
         *
         * @param delegate the child, running or exited
         * @return the wrapping process
         */
        @NotNull
        private static LaggingProcess withEarlyExitCode(@NotNull final Process delegate) {
            return new LaggingProcess(delegate, delegate.pid(), delegate.toHandle(), true);
        }

        /**
         * Wraps one exited child while reporting an independently observed process identity.
         *
         * @param delegate the exited child supplying streams and exit status
         * @param pid operating-system process id to report
         * @param handle operating-system process handle to report
         */
        private LaggingProcess(@NotNull final Process delegate,
                final long pid,
                @NotNull final ProcessHandle handle) {
            this(delegate, pid, handle, false);
        }

        /**
         * Wraps one child with every observable property chosen by the caller.
         *
         * @param delegate the child supplying streams and exit status
         * @param pid operating-system process id to report
         * @param handle operating-system process handle to report
         * @param earlyExitCode whether the exit status is reported before the release
         */
        private LaggingProcess(@NotNull final Process delegate,
                final long pid,
                @NotNull final ProcessHandle handle,
                final boolean earlyExitCode) {
            this.delegate = delegate;
            this.pid = pid;
            this.handle = handle;
            this.earlyExitCode = earlyExitCode;
        }

        /**
         * Reports whether the exit observer and the terminator both wait for the end of the process.
         *
         * @return {@code true} after the second long wait
         */
        private boolean endAwaited() {
            return this.endAwaited.getCount() == 0L;
        }

        /**
         * Lets the exit status through.
         */
        private void release() {
            this.released.countDown();
        }

        /**
         * Returns the delegate's standard input.
         *
         * @return the child's input stream
         */
        @NotNull
        @Override
        public OutputStream getOutputStream() {
            return this.delegate.getOutputStream();
        }

        /**
         * Returns the delegate's standard output.
         *
         * @return the child's output stream
         */
        @NotNull
        @Override
        public InputStream getInputStream() {
            return this.delegate.getInputStream();
        }

        /**
         * Returns the delegate's standard error.
         *
         * @return the child's error stream
         */
        @NotNull
        @Override
        public InputStream getErrorStream() {
            return this.delegate.getErrorStream();
        }

        /**
         * Waits at most five seconds for the release, then for the already exited delegate.
         *
         * @return the delegate's exit status
         * @throws InterruptedException if the waiting thread is interrupted
         */
        @Override
        public int waitFor() throws InterruptedException {
            final boolean ignored = this.released.await(60, TimeUnit.SECONDS);
            return this.delegate.waitFor();
        }

        /**
         * Waits a bounded time for the release, then for the delegate.
         *
         * <p>Only a wait of more than ten seconds counts for {@link #endAwaited()}; a shorter one is a poll for the
         * exit code.
         *
         * @param timeout maximum wait for each of the two
         * @param unit unit of the timeout
         * @return {@code true} once the released delegate has exited
         * @throws InterruptedException if the waiting thread is interrupted
         */
        @Override
        public boolean waitFor(final long timeout, @NotNull final TimeUnit unit) throws InterruptedException {
            if (unit.toSeconds(timeout) > 10L) {
                this.endAwaited.countDown();
            }
            return this.released.await(timeout, unit) && this.delegate.waitFor(timeout, unit);
        }

        /**
         * Reports the exit status once released, or as soon as the delegate has exited with an early exit code.
         *
         * @return the delegate's exit status
         * @throws IllegalThreadStateException while the exit status is not reported yet
         */
        @Override
        public int exitValue() {
            if (this.released.getCount() != 0L && !this.earlyExitCode) {
                throw new IllegalThreadStateException("exit status not recorded yet");
            }
            return this.delegate.exitValue();
        }

        /**
         * Reports the child as alive until the release.
         *
         * @return {@code true} before the release, otherwise the delegate's liveness
         */
        @Override
        public boolean isAlive() {
            return this.released.getCount() != 0L || this.delegate.isAlive();
        }

        /**
         * Returns the observed process id.
         *
         * @return the child pid
         */
        @Override
        public long pid() {
            return this.pid;
        }

        /**
         * Returns the observed operating-system handle, which already reports the exit.
         *
         * @return the child handle
         */
        @NotNull
        @Override
        public ProcessHandle toHandle() {
            return this.handle;
        }

        /**
         * Forwards termination to the delegate.
         */
        @Override
        public void destroy() {
            this.delegate.destroy();
        }
    }
}
