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
import de.splatgames.aether.nodes.process.internal.ExecScheduler;
import de.splatgames.aether.nodes.process.internal.HeadTailBuffer;
import de.splatgames.aether.nodes.process.internal.ProcFs;
import de.splatgames.aether.nodes.process.internal.ProcessTree;
import de.splatgames.aether.nodes.process.internal.StreamPump;
import de.splatgames.aether.nodes.process.internal.TempDirectories;
import org.jetbrains.annotations.Blocking;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.io.IOException;
import java.io.OutputStream;
import java.nio.ByteBuffer;
import java.nio.channels.FileChannel;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.time.Duration;
import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicLong;

/**
 * Owns one external process from successful launch or settled launch failure through cleanup.
 *
 * <h2>Usage</h2>
 * <!-- @formatter:off -->
 * {@snippet lang=java id=startAndAwait :
 * try (RunningProcess process =
 *              Exec.start(Command.of(program, "-version"), ExecLimits.defaults(), Streams.capture())) {
 *     final ExecResult result = process.await(Duration.ofSeconds(10));
 *     if (result == null) {
 *         return "still running";
 *     }
 *     return "exit " + result.outcome();
 * }
 * }
 * <!-- @formatter:on -->
 *
 * <h2>Lifecycle</h2>
 * A handle settles after direct-child exit or bounded abandonment, completed or detached capture, and every termination
 * task. The exit code of a child can be known before the child has ended completely and released its working directory
 * and redirect files; on Windows that is common. The handle waits for that end so that the caller can delete the files,
 * but for one {@link ExecLimits#killWait()} at most. After that it settles with the known exit code.
 *
 * <p>Repeated waits return the same result instance. {@link #await(Duration)} only observes and never terminates;
 * {@link #await(Cancellation)} treats cancellation and waiting-thread interruption as cancellation and continues
 * through
 * bounded cleanup. Without a timeout or cancellation, the cancellation overload can wait indefinitely for the child.
 *
 * <p>{@link #close()} is idempotent and requests cancellation when needed. It performs only bounded waits and never
 * throws. After close, both await methods throw {@link IllegalStateException}; pid, liveness, and string inspection
 * remain
 * usable. A handle that used the default temporary directory deletes it when its result is first built or at close. A
 * caller that neither awaits nor closes can leak that directory and the child, so try-with-resources is required.
 *
 * <h2>Thread safety</h2>
 * All mutable lifecycle state uses one private lock. Capture buffers and the combined byte counter provide their own
 * thread-safe operations. A dedicated daemon waiter records direct-child exit without requiring a common-pool worker,
 * so concurrent calls from common-pool tasks still settle. Concurrent waiters observe one result instance. A child
 * ending within milliseconds of a deadline can be reported as either exited or timed out, whichever transition acquires
 * the lock first.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see Exec#start(Command, ExecLimits, Streams)
 */
public final class RunningProcess implements AutoCloseable {

    /**
     * Maximum bounded lifecycle description length.
     */
    private static final int MAX_TO_STRING = 1_024;

    /**
     * Interval at which the exit waiter looks for an exit code that is known before the child has ended completely.
     *
     * @since 0.2.0
     */
    private static final long EXIT_CODE_POLL_MILLIS = 100L;

    /**
     * Poll interval for cancellation-aware waits.
     */
    private static final long CANCELLATION_POLL_MILLIS = 50L;

    /**
     * Maximum wait for capture pumps during lingering-writer handling.
     */
    private static final long PUMP_JOIN_MILLIS = 1_000L;

    /**
     * File-output cap polling interval of every public launch.
     */
    static final Duration FILE_POLL_INTERVAL = Duration.ofMillis(50);

    /**
     * Native stack reservation for stdin, termination, and lingering workers.
     */
    private static final long WORKER_STACK_BYTES = 262_144L;

    /**
     * Maximum entries removed from an automatic working directory.
     */
    private static final int MAX_TEMP_ENTRIES = 100_000;

    /**
     * Lock guarding every lifecycle field below.
     */
    @NotNull
    private final Object lock = new Object();

    /**
     * Original immutable command.
     */
    @NotNull
    private final Command command;

    /**
     * Resolved program or unresolved fallback.
     */
    @NotNull
    private final Path resolvedProgram;

    /**
     * Limits governing waits, capture, and output.
     */
    @NotNull
    private final ExecLimits limits;

    /**
     * Selected stream routing.
     */
    @NotNull
    private final Streams streams;

    /**
     * Direct child, absent for a launch failure.
     */
    @Nullable
    private final Process process;

    /**
     * Automatic working directory to remove, absent for an explicit directory or failed pre-creation.
     */
    @Nullable
    private final Path tempDirectory;

    /**
     * Resolver candidates retained only for selected launch failures.
     */
    @NotNull
    private final List<Path> candidates;

    /**
     * Monotonic timestamp immediately before the launch attempt.
     */
    private final long startNanos;

    /**
     * Whether Linux pipe-holder discovery is enabled for this run.
     */
    private final boolean findLingeringWriters;

    /**
     * Interval between polls of the redirect-file sizes against the output cap.
     */
    @Nullable
    private final Duration filePollInterval;

    /**
     * Direct child pid or {@code -1}.
     */
    private final long pid;

    /**
     * Standard-output bounded buffer for pipe capture.
     */
    @NotNull
    private final HeadTailBuffer stdoutBuffer;

    /**
     * Standard-error bounded buffer for pipe capture.
     */
    @NotNull
    private final HeadTailBuffer stderrBuffer;

    /**
     * Combined bytes observed by pumps or file polling.
     */
    @NotNull
    private final AtomicLong outputBytes = new AtomicLong();

    /**
     * Pump completions used by bounded lingering handling.
     */
    @NotNull
    private final CountDownLatch pumpLatch;

    /**
     * Settlement notification shared by every waiter.
     */
    @NotNull
    private final CountDownLatch settledLatch = new CountDownLatch(1);

    /**
     * Linux stdout pipe identity captured immediately after start.
     */
    @Nullable
    private final String stdoutPipe;

    /**
     * Linux stderr pipe identity captured immediately after start.
     */
    @Nullable
    private final String stderrPipe;

    /**
     * First Nodes termination decision. Guarded by {@link #lock}.
     */
    @Nullable
    private KillReason killReason;

    /**
     * Combined count recorded by the first output-cap transition. Guarded by {@link #lock}.
     */
    private long outputAtKill;

    /**
     * Whether direct-child exit has been observed. Guarded by {@link #lock}.
     */
    private boolean exitObserved;

    /**
     * Direct-child exit code after observation. Guarded by {@link #lock}.
     */
    private int exitCode;

    /**
     * Monotonic exit or abandonment timestamp. Guarded by {@link #lock}.
     */
    private long exitNanos;

    /**
     * Capture pumps not yet completed. Guarded by {@link #lock}.
     */
    private int pumpsRunning;

    /**
     * Whether the primary tree-termination worker is active. Guarded by {@link #lock}.
     */
    private boolean terminating;

    /**
     * Whether lingering-writer handling is active. Guarded by {@link #lock}.
     */
    private boolean lingering;

    /**
     * Processes surviving primary bounded termination. Guarded by {@link #lock}.
     */
    private int leftAlive;

    /**
     * Whether the direct child survived bounded termination. Guarded by {@link #lock}.
     */
    private boolean rootAbandoned;

    /**
     * Whether at least one lingering pipe holder was sent to termination. Guarded by {@link #lock}.
     */
    private boolean lingerKilled;

    /**
     * Whether capture froze before both pumps reached EOF. Guarded by {@link #lock}.
     */
    private boolean detached;

    /**
     * Whether the lifecycle settlement predicate has become true. Guarded by {@link #lock}.
     */
    private boolean settled;

    /**
     * Single lazily built result. Guarded by {@link #lock}.
     */
    @Nullable
    private ExecResult result;

    /**
     * Whether public awaits are permanently rejected. Guarded by {@link #lock}.
     */
    private boolean closed;

    /**
     * Whether automatic-directory cleanup has been attempted. Guarded by {@link #lock}.
     */
    private boolean cleaned;

    /**
     * Timeout task cancelled on direct-child exit. Guarded by {@link #lock}.
     */
    @Nullable
    private ScheduledFuture<?> timeoutTask;

    /**
     * File-size polling task cancelled on direct-child exit. Guarded by {@link #lock}.
     */
    @Nullable
    private ScheduledFuture<?> sizePollTask;

    /**
     * Creates an already settled handle for a launch failure.
     *
     * @param command original command
     * @param resolvedProgram unresolved fallback
     * @param outcome launch failure
     * @param candidates failed resolver candidates
     * @param limits execution limits
     * @param tempDirectory automatic directory to clean, when one was created before failure
     * @return a settled handle with no process or worker threads
     */
    @NotNull
    static RunningProcess failed(@NotNull final Command command,
            @NotNull final Path resolvedProgram,
            @NotNull final ExecOutcome.FailedToStart outcome,
            @NotNull final List<Path> candidates,
            @NotNull final ExecLimits limits,
            @Nullable final Path tempDirectory) {
        return new RunningProcess(command, resolvedProgram, outcome, candidates, limits, tempDirectory);
    }

    /**
     * Creates a live handle and starts pumps, input, callbacks, and timers before returning.
     *
     * @param command original command
     * @param resolvedProgram absolute selected executable
     * @param limits execution limits
     * @param streams stream routing
     * @param process already started direct child
     * @param tempDirectory automatic working directory to clean, or {@code null}
     * @param startNanos monotonic timestamp taken immediately before launch
     * @param findLingeringWriters whether Linux pipe identities should be recorded and scanned
     * @param filePollInterval interval between polls of the redirect-file sizes against the output cap
     * @return the fully initialized live handle
     */
    @NotNull
    static RunningProcess started(@NotNull final Command command,
            @NotNull final Path resolvedProgram,
            @NotNull final ExecLimits limits,
            @NotNull final Streams streams,
            @NotNull final Process process,
            @Nullable final Path tempDirectory,
            final long startNanos,
            final boolean findLingeringWriters,
            @NotNull final Duration filePollInterval) {
        return new RunningProcess(
                command,
                resolvedProgram,
                limits,
                streams,
                process,
                tempDirectory,
                startNanos,
                findLingeringWriters,
                filePollInterval);
    }

    /**
     * Initializes a settled launch-failure state and eagerly creates its stable result.
     *
     * @param command original command
     * @param resolvedProgram unresolved fallback
     * @param outcome launch failure
     * @param candidates failed resolver candidates
     * @param limits execution limits
     * @param tempDirectory automatic directory to clean, when present
     * @throws NullPointerException if a required reference is {@code null}
     */
    private RunningProcess(@NotNull final Command command,
            @NotNull final Path resolvedProgram,
            @NotNull final ExecOutcome.FailedToStart outcome,
            @NotNull final List<Path> candidates,
            @NotNull final ExecLimits limits,
            @Nullable final Path tempDirectory) {
        this.command = Objects.requireNonNull(command, "command");
        this.resolvedProgram = Objects.requireNonNull(resolvedProgram, "resolvedProgram");
        this.limits = Objects.requireNonNull(limits, "limits");
        this.streams = Streams.capture();
        this.process = null;
        this.tempDirectory = tempDirectory;
        this.candidates = List.copyOf(candidates);
        this.startNanos = 0L;
        this.findLingeringWriters = false;
        this.filePollInterval = null;
        this.pid = -1L;
        this.stdoutBuffer = new HeadTailBuffer(0, 0);
        this.stderrBuffer = new HeadTailBuffer(0, 0);
        this.pumpLatch = new CountDownLatch(0);
        this.stdoutPipe = null;
        this.stderrPipe = null;
        this.exitObserved = false;
        this.exitNanos = 0L;
        this.pumpsRunning = 0;
        this.settled = true;
        this.result = new ExecResult(
                this.command,
                this.resolvedProgram,
                Objects.requireNonNull(outcome, "outcome"),
                Captured.EMPTY,
                Captured.EMPTY,
                Duration.ZERO,
                -1L,
                false,
                false,
                this.candidates,
                this.limits);
        this.cleanupTempLocked();
        this.settledLatch.countDown();
    }

    /**
     * Initializes all live state, then starts every required asynchronous component.
     *
     * @param command original command
     * @param resolvedProgram absolute executable
     * @param limits execution limits
     * @param streams stream routing
     * @param process direct child
     * @param tempDirectory automatic directory to clean, or {@code null}
     * @param startNanos monotonic pre-launch timestamp
     * @param findLingeringWriters whether Linux pipe discovery is enabled
     * @param filePollInterval interval between polls of the redirect-file sizes against the output cap
     * @throws NullPointerException if a required reference is {@code null}
     */
    private RunningProcess(@NotNull final Command command,
            @NotNull final Path resolvedProgram,
            @NotNull final ExecLimits limits,
            @NotNull final Streams streams,
            @NotNull final Process process,
            @Nullable final Path tempDirectory,
            final long startNanos,
            final boolean findLingeringWriters,
            @NotNull final Duration filePollInterval) {
        this.command = Objects.requireNonNull(command, "command");
        this.resolvedProgram = Objects.requireNonNull(resolvedProgram, "resolvedProgram");
        this.limits = Objects.requireNonNull(limits, "limits");
        this.streams = Objects.requireNonNull(streams, "streams");
        this.process = Objects.requireNonNull(process, "process");
        this.tempDirectory = tempDirectory;
        this.candidates = List.of();
        this.startNanos = startNanos;
        this.findLingeringWriters = findLingeringWriters;
        this.filePollInterval = Objects.requireNonNull(filePollInterval, "filePollInterval");
        this.pid = process.pid();
        final CapturePolicy capture = limits.capture();
        this.stdoutBuffer = new HeadTailBuffer(capture.headBytes(), capture.tailBytes());
        this.stderrBuffer = new HeadTailBuffer(capture.headBytes(), capture.tailBytes());
        final boolean captured = streams instanceof Streams.Capture;
        this.pumpsRunning = captured ? 2 : 0;
        this.pumpLatch = new CountDownLatch(this.pumpsRunning);
        this.stdoutPipe = captured && findLingeringWriters ? ProcFs.pipeId(this.pid, 1) : null;
        this.stderrPipe = captured && findLingeringWriters ? ProcFs.pipeId(this.pid, 2) : null;
        if (captured) {
            StreamPump.start(
                    "aether-exec-pump-" + this.pid + "-out",
                    process.getInputStream(),
                    this.stdoutBuffer,
                    this::countOutput,
                    this::pumpDone);
            StreamPump.start(
                    "aether-exec-pump-" + this.pid + "-err",
                    process.getErrorStream(),
                    this.stderrBuffer,
                    this::countOutput,
                    this::pumpDone);
        }
        this.startStdin();
        this.startExitWaiter();
        final Duration timeout = limits.timeout();
        if (timeout != null) {
            final ScheduledFuture<?> scheduled = ExecScheduler.schedule(
                    () -> this.requestKill(KillReason.TIMEOUT, 0L), timeout);
            synchronized (this.lock) {
                this.timeoutTask = scheduled;
                if (this.exitObserved) {
                    scheduled.cancel(false);
                }
            }
        }
        if (streams instanceof Streams.ToFiles && limits.maxOutputBytes() != ExecLimits.UNLIMITED) {
            final ScheduledFuture<?> scheduled = ExecScheduler.scheduleWithFixedDelay(
                    this::pollFileSizes, this.filePollInterval, this.filePollInterval);
            synchronized (this.lock) {
                this.sizePollTask = scheduled;
                if (this.exitObserved) {
                    scheduled.cancel(false);
                }
            }
        }
    }

    /**
     * Returns the direct child process id.
     *
     * @return the non-negative pid, or {@code -1} when launch failed
     */
    public long pid() {
        return this.pid;
    }

    /**
     * Reports current direct-child liveness without considering descendants.
     *
     * <p>A direct child that the operating system already reports as exited counts as dead even before the JDK has
     * recorded its exit status.
     *
     * @return {@code false} for a launch failure or dead direct child
     */
    public boolean isAlive() {
        if (this.process == null) {
            return false;
        }
        try {
            return this.process.isAlive() && !this.exitedAtOsLevel();
        } catch (final SecurityException exception) {
            return false;
        }
    }

    /**
     * Reports whether the operating system already shows the direct child as exited.
     *
     * <p>The JDK records a child's exit status on its own reaper thread, some time after the operating system has left
     * a stable zombie leader or reaped the child. Under load that lag can outlast a caller who has already watched the
     * pid die, so exit decisions consult the operating system as well. Linux reports task states rather than one
     * process state; the procfs check requires repeated leader-only zombie scans, so a zombie leader with a live or
     * churning worker remains eligible for termination.
     *
     * @return {@code true} when the direct child has no runnable task or no longer exists, {@code false} for a running
     *         child, a launch failure, or when process metadata is unavailable
     */
    private boolean exitedAtOsLevel() {
        final Process child = this.process;
        if (child == null) {
            return false;
        }
        if (ProcFs.isZombie(this.pid)) {
            return true;
        }
        try {
            return !child.toHandle().isAlive();
        } catch (final SecurityException | UnsupportedOperationException exception) {
            return false;
        }
    }

    /**
     * Waits at most the supplied duration for complete settlement without terminating the process.
     *
     * <p>A negative duration is treated as zero. Interruption re-asserts the interrupt flag and returns {@code null}
     * immediately.
     *
     * @param wait maximum observation time
     * @return the stable result, or {@code null} when the wait expired or was interrupted
     * @throws NullPointerException if {@code wait} is {@code null}
     * @throws IllegalStateException if the handle is closed
     */
    @Blocking
    @Nullable
    public ExecResult await(@NotNull final Duration wait) {
        Objects.requireNonNull(wait, "wait");
        this.ensureOpen();
        if (!this.settledLatchAwait(wait)) {
            return null;
        }
        synchronized (this.lock) {
            this.ensureOpenLocked();
            return this.resultLocked();
        }
    }

    /**
     * Waits for settlement while polling cancellation every 50 milliseconds.
     *
     * <p>The first cancellation request starts bounded process-tree termination. Interruption has the same effect, but
     * the
     * method continues until settlement and re-asserts the interrupt flag before returning. With no configured timeout
     * and
     * a token that never cancels, the wait is intentionally unbounded.
     *
     * @param cancellation cooperative cancellation token
     * @return the stable settled result
     * @throws NullPointerException if {@code cancellation} is {@code null}
     * @throws IllegalStateException if the handle is closed
     */
    @Blocking
    @NotNull
    public ExecResult await(@NotNull final Cancellation cancellation) {
        Objects.requireNonNull(cancellation, "cancellation");
        this.ensureOpen();
        boolean interrupted = false;
        while (this.settledLatch.getCount() != 0L) {
            if (cancellation.isCancelled()) {
                this.requestKill(KillReason.CANCELLED, 0L);
            }
            try {
                this.settledLatch.await(CANCELLATION_POLL_MILLIS, TimeUnit.MILLISECONDS);
            } catch (final InterruptedException exception) {
                interrupted = true;
                this.requestKill(KillReason.CANCELLED, 0L);
            }
        }
        try {
            synchronized (this.lock) {
                this.ensureOpenLocked();
                return this.resultLocked();
            }
        } finally {
            if (interrupted) {
                Thread.currentThread().interrupt();
            }
        }
    }

    /**
     * Requests cancellation when needed, performs bounded settlement and cleanup, and permanently closes public waits.
     *
     * <p>The method is idempotent and suppresses cleanup failures. A second call returns immediately.
     */
    @Blocking
    @Override
    public void close() {
        synchronized (this.lock) {
            if (this.closed) {
                return;
            }
            this.closed = true;
        }
        try {
            if (this.settledLatch.getCount() != 0L) {
                this.requestKill(KillReason.CANCELLED, 0L);
                this.awaitCloseBound();
            }
            synchronized (this.lock) {
                if (this.settled) {
                    this.resultLocked();
                } else {
                    this.cleanupTempLocked();
                }
            }
        } catch (final RuntimeException exception) {
            synchronized (this.lock) {
                this.cleanupTempLocked();
            }
        }
    }

    /**
     * Returns a bounded lifecycle description that remains usable after close.
     *
     * @return pid, resolved file name, and running, settled, or closed state
     */
    @NotNull
    @Override
    public String toString() {
        final String state;
        synchronized (this.lock) {
            state = this.closed ? "closed" : this.settled ? "settled" : "running";
        }
        final Path fileName = this.resolvedProgram.getFileName();
        final String program = fileName == null ? this.resolvedProgram.toString() : fileName.toString();
        final String text = "RunningProcess[pid=" + this.pid + ", program=" + program + ", state=" + state + ']';
        return text.length() <= MAX_TO_STRING ? text : text.substring(0, MAX_TO_STRING - 3) + "...";
    }

    /**
     * Starts or closes stdin according to the immutable command policy.
     */
    private void startStdin() {
        if (this.process == null) {
            return;
        }
        if (this.command.stdin() instanceof Stdin.Empty) {
            try {
                this.process.getOutputStream().close();
            } catch (final IOException exception) {
                // The child may close its input before the parent closes the pipe.
            }
        } else if (this.command.stdin() instanceof Stdin.Bytes bytes) {
            final byte[] input = bytes.bytes();
            final Thread writer = Thread.ofPlatform()
                    .daemon()
                    .name("aether-exec-stdin-" + this.pid)
                    .stackSize(WORKER_STACK_BYTES)
                    .unstarted(() -> writeInput(this.process, input));
            writer.start();
        }
    }

    /**
     * Starts a daemon waiter that observes direct-child exit without using a shared executor.
     */
    private void startExitWaiter() {
        final Process child = this.process;
        if (child == null) {
            return;
        }
        final Thread waiter = Thread.ofPlatform()
                .daemon()
                .name("aether-exec-exit-" + this.pid)
                .stackSize(WORKER_STACK_BYTES)
                .unstarted(() -> this.waitForExit(child));
        waiter.start();
    }

    /**
     * Waits for the direct child and records its exit, preserving an unexpected worker interruption.
     *
     * <p>The wait has no bound while the child runs. Once its exit code is known, the child gets one kill wait to end
     * completely, and the exit is recorded in any case. That bound needs no kill request, because a request that comes
     * after the exit is ignored.
     *
     * @param child direct child
     */
    private void waitForExit(@NotNull final Process child) {
        boolean interrupted = false;
        while (true) {
            try {
                if (child.waitFor(EXIT_CODE_POLL_MILLIS, TimeUnit.MILLISECONDS)) {
                    break;
                }
            } catch (final InterruptedException exception) {
                interrupted = true;
            }
            if (exitCodeKnown(child)) {
                awaitExit(child, this.limits.killWait());
                break;
            }
        }
        this.exitCallback();
        if (interrupted) {
            Thread.currentThread().interrupt();
        }
    }

    /**
     * Writes immutable stdin bytes in bounded chunks and silently accepts an early child close.
     *
     * @param process direct child
     * @param input immutable copied input
     */
    private static void writeInput(@NotNull final Process process,
            @NotNull final byte @NotNull [] input) {
        try (OutputStream out = process.getOutputStream()) {
            int offset = 0;
            while (offset < input.length) {
                final int length = Math.min(8_192, input.length - offset);
                out.write(input, offset, length);
                offset += length;
            }
        } catch (final IOException exception) {
            // Broken pipe means the child deliberately stopped reading.
        }
    }

    /**
     * Adds a pump chunk and requests output termination at the first cap crossing.
     *
     * @param bytes newly observed bytes
     */
    private void countOutput(final long bytes) {
        final long total = this.outputBytes.addAndGet(bytes);
        final long maximum = this.limits.maxOutputBytes();
        if (maximum != ExecLimits.UNLIMITED && total > maximum) {
            this.requestKill(KillReason.OUTPUT, total);
        }
    }

    /**
     * Polls direct-output file sizes without blocking the shared scheduler on process waits.
     */
    private void pollFileSizes() {
        final long total = this.fileOutputBytes();
        if (total < 0L) {
            return;
        }
        this.outputBytes.set(total);
        final long maximum = this.limits.maxOutputBytes();
        if (maximum != ExecLimits.UNLIMITED && total > maximum) {
            this.requestKill(KillReason.OUTPUT, total);
        }
    }

    /**
     * Reads the combined redirect-file size, including the final stable size after direct-child exit.
     *
     * @return combined byte count, or {@code -1} when file metadata is unavailable
     */
    private long fileOutputBytes() {
        if (!(this.streams instanceof Streams.ToFiles files)) {
            return -1L;
        }
        try {
            return Math.addExact(Files.size(files.stdout()), Files.size(files.stderr()));
        } catch (final IOException | ArithmeticException | SecurityException exception) {
            // A redirect file can disappear through external interference; result capture handles that case.
            return -1L;
        }
    }

    /**
     * Records direct-child exit after the exit waiter has given the child its time to end completely.
     */
    private void exitCallback() {
        synchronized (this.lock) {
            this.recordExitLocked();
        }
    }

    /**
     * Reports whether the exit code can be read, which does not mean that the child has ended completely.
     *
     * @param child direct child
     * @return {@code true} once {@link Process#exitValue()} answers
     * @since 0.2.0
     */
    private static boolean exitCodeKnown(@NotNull final Process child) {
        try {
            final int ignored = child.exitValue();
            return true;
        } catch (final IllegalThreadStateException exception) {
            return false;
        }
    }

    /**
     * Observes a completed direct child from any lifecycle transition while the lifecycle lock is held.
     *
     * <p>Calling {@link Process#exitValue()} avoids treating a child that has already exited as a timeout when an exit
     * waiter is delayed. The method also makes termination completion independent of executor scheduling.
     *
     * <p>The liveness check comes first because Windows publishes the exit code when termination begins, while the
     * child still holds its working directory and redirect files. {@link Process#isAlive()} turns false only after the
     * child has released them. A child that never gets that far is recorded by the exit waiter.
     */
    private void observeExitedProcessLocked() {
        if (this.process == null || this.process.isAlive()) {
            return;
        }
        this.recordExitLocked();
    }

    /**
     * Records the known exit code once, cancels timers, and schedules bounded drain handling when pumps remain active.
     *
     * <p>Does nothing while the exit code is unknown. The lifecycle lock is held.
     *
     * @since 0.2.0
     */
    private void recordExitLocked() {
        if (this.exitObserved || this.process == null) {
            return;
        }
        try {
            this.exitCode = this.process.exitValue();
        } catch (final IllegalThreadStateException exception) {
            return;
        }
        final long finalFileBytes = this.fileOutputBytes();
        this.exitObserved = true;
        if (finalFileBytes >= 0L) {
            this.outputBytes.set(finalFileBytes);
        }
        this.exitNanos = System.nanoTime();
        this.cancelTasksLocked();
        if (this.pumpsRunning > 0) {
            ExecScheduler.schedule(this::drainCheck, this.limits.drainGrace());
        }
        this.trySettleLocked();
    }

    /**
     * Records one pump completion unless capture was already detached.
     */
    private void pumpDone() {
        this.pumpLatch.countDown();
        synchronized (this.lock) {
            if (this.detached) {
                return;
            }
            if (this.pumpsRunning > 0) {
                this.pumpsRunning--;
            }
            this.trySettleLocked();
        }
    }

    /**
     * Records the first termination reason and starts one dedicated tree worker.
     *
     * <p>A request that arrives after the direct child has exited is ignored, and the child's exit outcome stands. The
     * operating system decides whether the child has exited, not only the JDK: its exit status can still be pending
     * while procfs has confirmed a stable zombie leader or the child has been reaped, and a request in that window
     * must not turn the exit into a kill. Ignoring it cannot delay settlement, because the exit waiter bounds the time
     * between a known exit code and the end of the child.
     *
     * @param reason timeout, cancellation, or output cause
     * @param outputCount combined byte count for output termination
     * @throws NullPointerException if {@code reason} is {@code null}
     */
    void requestKill(@NotNull final KillReason reason, final long outputCount) {
        Objects.requireNonNull(reason, "reason");
        final Process child;
        synchronized (this.lock) {
            this.observeExitedProcessLocked();
            if (this.exitObserved || this.killReason != null || this.process == null || this.settled
                    || this.exitedAtOsLevel()) {
                return;
            }
            this.killReason = reason;
            this.outputAtKill = outputCount;
            this.terminating = true;
            child = this.process;
        }
        final Thread terminator = Thread.ofPlatform()
                .daemon()
                .name("aether-exec-terminate-" + this.pid)
                .stackSize(WORKER_STACK_BYTES)
                .unstarted(() -> this.terminate(child));
        terminator.start();
    }

    /**
     * Performs bounded tree termination outside the lifecycle lock and records its result.
     *
     * <p>Process handles report a child as dead as soon as its exit code is known, which can be before the JDK records
     * the exit and, on Windows, before the child has released its files. The child then gets one more kill wait to end
     * completely. A child that is still not gone after that counts as abandoned.
     *
     * @param child direct child
     */
    private void terminate(@NotNull final Process child) {
        final int survivors = ProcessTree.terminate(child.toHandle(), this.limits.killGrace(), this.limits.killWait());
        if (this.exitedAtOsLevel()) {
            awaitExit(child, this.limits.killWait());
        }
        synchronized (this.lock) {
            this.leftAlive = survivors;
            this.terminating = false;
            if (child.isAlive()) {
                this.rootAbandoned = true;
                this.exitNanos = System.nanoTime();
                this.cancelTasksLocked();
                if (this.pumpsRunning > 0) {
                    this.startLingeringLocked();
                }
            } else {
                this.observeExitedProcessLocked();
            }
            this.trySettleLocked();
        }
    }

    /**
     * Waits a bounded time for a dying child to end completely, preserving an unexpected worker interruption.
     *
     * @param child direct child whose exit code is already known to the operating system
     * @param wait maximum wait
     * @since 0.2.0
     */
    private static void awaitExit(@NotNull final Process child, @NotNull final Duration wait) {
        final long deadline = System.nanoTime() + wait.toNanos();
        boolean interrupted = false;
        while (true) {
            try {
                child.waitFor(deadline - System.nanoTime(), TimeUnit.NANOSECONDS);
                break;
            } catch (final InterruptedException exception) {
                interrupted = true;
            }
        }
        if (interrupted) {
            Thread.currentThread().interrupt();
        }
    }

    /**
     * Runs the post-exit drain check only while a pump remains blocked on an inherited pipe writer.
     */
    private void drainCheck() {
        synchronized (this.lock) {
            if (this.settled || this.lingering || this.pumpsRunning == 0) {
                return;
            }
            this.startLingeringLocked();
        }
    }

    /**
     * Marks lingering handling active and starts its dedicated worker while the lifecycle lock is held.
     */
    private void startLingeringLocked() {
        if (this.lingering || this.pumpsRunning == 0) {
            return;
        }
        this.lingering = true;
        final Thread worker = Thread.ofPlatform()
                .daemon()
                .name("aether-exec-linger-" + this.pid)
                .stackSize(WORKER_STACK_BYTES)
                .unstarted(this::handleLingering);
        worker.start();
    }

    /**
     * Terminates known Linux pipe holders, waits once for pumps, and freezes capture if EOF still has not arrived.
     */
    private void handleLingering() {
        if (this.findLingeringWriters && this.hasKnownPipes()) {
            final Set<String> pipes = new HashSet<>();
            if (this.stdoutPipe != null) {
                pipes.add(this.stdoutPipe);
            }
            if (this.stderrPipe != null) {
                pipes.add(this.stderrPipe);
            }
            final List<ProcessHandle> holders = ProcFs.pipeHolders(pipes, ProcessHandle.current().pid());
            if (!holders.isEmpty()) {
                ProcessTree.terminateAll(holders, this.limits.killGrace(), this.limits.killWait());
                synchronized (this.lock) {
                    this.lingerKilled = true;
                }
            }
        }
        boolean interrupted = false;
        try {
            this.pumpLatch.await(PUMP_JOIN_MILLIS, TimeUnit.MILLISECONDS);
        } catch (final InterruptedException exception) {
            interrupted = true;
        }
        synchronized (this.lock) {
            if (this.pumpsRunning > 0) {
                this.detached = true;
                this.stdoutBuffer.freeze();
                this.stderrBuffer.freeze();
                this.pumpsRunning = 0;
            }
            this.lingering = false;
            this.trySettleLocked();
        }
        if (interrupted) {
            Thread.currentThread().interrupt();
        }
    }

    /**
     * Reports whether Linux discovery retained at least one direct-child pipe identity.
     *
     * @return {@code true} when stdout or stderr can identify a lingering holder
     */
    private boolean hasKnownPipes() {
        return this.findLingeringWriters && (this.stdoutPipe != null || this.stderrPipe != null);
    }

    /**
     * Counts down settlement exactly once when every asynchronous requirement is complete.
     */
    private void trySettleLocked() {
        if (!this.settled
                && (this.exitObserved || this.rootAbandoned)
                && this.pumpsRunning == 0
                && !this.terminating
                && !this.lingering) {
            this.settled = true;
            this.settledLatch.countDown();
        }
    }

    /**
     * Builds and caches the single result after settlement while holding the lifecycle lock.
     *
     * @return the stable result instance
     * @throws IllegalStateException if called before settlement
     */
    @NotNull
    private ExecResult resultLocked() {
        if (!this.settled) {
            throw new IllegalStateException("process has not settled");
        }
        if (this.result == null) {
            final ExecOutcome outcome = switch (this.killReason) {
                case null -> new ExecOutcome.Exited(this.exitCode);
                case TIMEOUT -> new ExecOutcome.TimedOut(
                        Objects.requireNonNull(this.limits.timeout(), "timeout"), this.leftAlive);
                case CANCELLED -> new ExecOutcome.Cancelled(this.leftAlive);
                case OUTPUT -> new ExecOutcome.OutputLimitExceeded(this.outputAtKill, this.leftAlive);
            };
            final Captured stdout;
            final Captured stderr;
            if (this.streams instanceof Streams.ToFiles files) {
                stdout = readCapture(files.stdout(), this.limits.capture());
                stderr = readCapture(files.stderr(), this.limits.capture());
            } else {
                stdout = captured(this.stdoutBuffer.snapshot());
                stderr = captured(this.stderrBuffer.snapshot());
            }
            final long nanos = Math.max(0L, this.exitNanos - this.startNanos);
            this.result = new ExecResult(
                    this.command,
                    this.resolvedProgram,
                    outcome,
                    stdout,
                    stderr,
                    Duration.ofNanos(nanos),
                    this.pid,
                    this.lingerKilled,
                    this.detached,
                    this.candidates,
                    this.limits);
            this.cleanupTempLocked();
        }
        return this.result;
    }

    /**
     * Converts an internal fresh snapshot to its public immutable value.
     *
     * @param snapshot fresh internal snapshot
     * @return public capture taking ownership of its arrays
     */
    @NotNull
    private static Captured captured(@NotNull final HeadTailBuffer.Snapshot snapshot) {
        return new Captured(snapshot.head(), snapshot.tail(), snapshot.total());
    }

    /**
     * Reads bounded non-overlapping ranges and a size snapshot from one redirect file.
     *
     * @param file redirect file
     * @param policy per-stream retained-byte policy
     * @return the bounded capture, or {@link Captured#EMPTY} after an I/O failure
     */
    @NotNull
    private static Captured readCapture(@NotNull final Path file, @NotNull final CapturePolicy policy) {
        try (FileChannel channel = FileChannel.open(file, StandardOpenOption.READ)) {
            final long total = channel.size();
            final int headLength = (int) Math.min(total, policy.headBytes());
            final long afterHead = total - headLength;
            final int tailLength = (int) Math.min(afterHead, policy.tailBytes());
            final byte[] head = readRange(channel, 0L, headLength);
            final byte[] tail = readRange(channel, total - tailLength, tailLength);
            return new Captured(head, tail, total);
        } catch (final IOException | SecurityException exception) {
            return Captured.EMPTY;
        }
    }

    /**
     * Reads at most one configured retained range without an unbounded zero-progress loop.
     *
     * @param channel open regular-file channel
     * @param position absolute starting position
     * @param length maximum bytes to read
     * @return an array truncated to bytes actually read
     * @throws IOException if a provider read fails
     */
    private static byte @NotNull [] readRange(@NotNull final FileChannel channel,
            final long position,
            final int length) throws IOException {
        final byte[] bytes = new byte[length];
        final ByteBuffer target = ByteBuffer.wrap(bytes);
        channel.position(position);
        while (target.hasRemaining()) {
            final int read = channel.read(target);
            if (read <= 0) {
                break;
            }
        }
        if (target.position() == length) {
            return bytes;
        }
        final byte[] shortened = new byte[target.position()];
        System.arraycopy(bytes, 0, shortened, 0, shortened.length);
        return shortened;
    }

    /**
     * Waits for a possibly negative public observation duration.
     *
     * @param wait requested bound
     * @return {@code true} when settled; {@code false} on timeout or interruption
     */
    private boolean settledLatchAwait(@NotNull final Duration wait) {
        long nanos = 0L;
        if (!wait.isNegative() && !wait.isZero()) {
            try {
                nanos = wait.toNanos();
            } catch (final ArithmeticException exception) {
                nanos = Long.MAX_VALUE;
            }
        }
        try {
            return nanos == 0L
                    ? this.settledLatch.getCount() == 0L
                    : this.settledLatch.await(nanos, TimeUnit.NANOSECONDS);
        } catch (final InterruptedException exception) {
            Thread.currentThread().interrupt();
            return false;
        }
    }

    /**
     * Waits through the documented close bound while preserving interruption.
     */
    private void awaitCloseBound() {
        final long duration = closeBoundNanos(this.limits);
        final long started = System.nanoTime();
        boolean interrupted = false;
        while (this.settledLatch.getCount() != 0L) {
            final long elapsed = System.nanoTime() - started;
            final long remaining = duration - elapsed;
            if (remaining <= 0L) {
                break;
            }
            try {
                this.settledLatch.await(remaining, TimeUnit.NANOSECONDS);
            } catch (final InterruptedException exception) {
                interrupted = true;
            }
        }
        if (interrupted) {
            Thread.currentThread().interrupt();
        }
    }

    /**
     * Computes the saturating close wait from both termination passes, the wait for the child to end completely, drain
     * grace, and worker slack.
     *
     * @param limits process limits
     * @return a non-negative nanosecond bound
     */
    private static long closeBoundNanos(@NotNull final ExecLimits limits) {
        long result = 2_000_000_000L;
        result = saturatedAdd(result, limits.killGrace().toNanos());
        result = saturatedAdd(result, limits.killWait().toNanos());
        result = saturatedAdd(result, limits.killWait().toNanos());
        result = saturatedAdd(result, limits.drainGrace().toNanos());
        result = saturatedAdd(result, limits.killGrace().toNanos());
        return saturatedAdd(result, limits.killWait().toNanos());
    }

    /**
     * Adds non-negative durations without wrapping.
     *
     * @param first accumulated duration
     * @param second next duration
     * @return exact sum or {@link Long#MAX_VALUE}
     */
    private static long saturatedAdd(final long first, final long second) {
        return first > Long.MAX_VALUE - second ? Long.MAX_VALUE : first + second;
    }

    /**
     * Cancels deadline and file-size tasks after direct-child exit while holding the lifecycle lock.
     */
    private void cancelTasksLocked() {
        if (this.timeoutTask != null) {
            this.timeoutTask.cancel(false);
        }
        if (this.sizePollTask != null) {
            this.sizePollTask.cancel(false);
        }
    }

    /**
     * Removes the automatic working directory at most once while holding the lifecycle lock.
     */
    private void cleanupTempLocked() {
        if (!this.cleaned && this.tempDirectory != null) {
            this.cleaned = true;
            TempDirectories.deleteRecursively(this.tempDirectory, MAX_TEMP_ENTRIES);
        }
    }

    /**
     * Rejects a public wait after closure.
     *
     * @throws IllegalStateException if closed
     */
    private void ensureOpen() {
        synchronized (this.lock) {
            this.ensureOpenLocked();
        }
    }

    /**
     * Rejects a public wait after closure while the lifecycle lock is already held.
     *
     * @throws IllegalStateException if closed
     */
    private void ensureOpenLocked() {
        if (this.closed) {
            throw new IllegalStateException("process handle is closed");
        }
    }
}
