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

package de.splatgames.aether.nodes.process.isolation.internal.host;

import de.splatgames.aether.nodes.json.rpc.transport.Framing;
import de.splatgames.aether.nodes.json.rpc.transport.MessageTransport;
import de.splatgames.aether.nodes.json.rpc.transport.StreamTransport;
import de.splatgames.aether.nodes.json.rpc.transport.TransportLimits;
import de.splatgames.aether.nodes.process.internal.HeadTailBuffer;
import de.splatgames.aether.nodes.process.internal.ProcessTree;
import de.splatgames.aether.nodes.process.internal.StreamPump;
import de.splatgames.aether.nodes.process.internal.TempDirectories;
import de.splatgames.aether.nodes.process.isolation.limit.IsolationLimits;
import de.splatgames.aether.nodes.process.isolation.worker.AotSession;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.io.IOException;
import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.Objects;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

/**
 * Adapts one child JVM and its private directory to the worker-process supervision seam.
 *
 * <p>A bounded-stack daemon pump starts during construction and captures only the configured stderr tail. Process-tree
 * termination uses {@link ProcessTree}, never {@link Process#destroy()}, so bytes written while the child dies remain
 * available to the pump. Cleanup freezes capture and removes at most 1,000 private-directory entries unless a
 * fatal-error report is present.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class ChildWorkerProcess implements WorkerProcess {

    /**
     * Maximum private-directory entries removed during ordinary cleanup.
     */
    private static final int MAX_DELETE_ENTRIES = 1_000;

    /**
     * Maximum report candidates examined in one bounded directory scan.
     */
    private static final int MAX_CRASH_REPORTS = 256;

    /**
     * Launched JVM process.
     */
    @NotNull
    private final Process process;

    /**
     * Private worker working directory.
     */
    @NotNull
    private final Path directory;

    /**
     * Managed AOT cleanup role for this launch.
     */
    @NotNull
    private final AotSession aot;

    /**
     * Bounded stderr tail capture.
     */
    @NotNull
    private final HeadTailBuffer stderr;

    /**
     * Signals pump completion after EOF or stream failure.
     */
    @NotNull
    private final CountDownLatch stderrDone;

    /**
     * Receive-side maximum frame bytes.
     */
    private final int maxFrameBytes;

    /**
     * Guards idempotent resource release.
     */
    private boolean released;

    /**
     * Starts stderr draining for a newly launched process before returning.
     *
     * @param process launched worker process
     * @param directory private working directory
     * @param limits capture and frame limits
     * @param aot managed AOT cleanup role
     * @throws NullPointerException if an argument is {@code null}
     */
    ChildWorkerProcess(@NotNull final Process process,
            @NotNull final Path directory,
            @NotNull final IsolationLimits limits,
            @NotNull final AotSession aot) {
        this.process = Objects.requireNonNull(process, "process");
        this.directory = Objects.requireNonNull(directory, "directory");
        this.aot = Objects.requireNonNull(aot, "aot");
        final IsolationLimits checked = Objects.requireNonNull(limits, "limits");
        this.stderr = new HeadTailBuffer(0, checked.stderrTailBytes());
        this.stderrDone = new CountDownLatch(1);
        this.maxFrameBytes = checked.maxFrameBytes();
        StreamPump.start(
                "aether-isolation-stderr-" + process.pid(),
                process.getErrorStream(),
                this.stderr,
                ignored -> {
                    // The tail buffer already tracks the complete byte count.
                },
                this.stderrDone::countDown);
    }

    /**
     * Creates the Content-Length transport over child stdout and stdin.
     *
     * @return newly created transport with the configured frame bound
     */
    @NotNull
    @Override
    public MessageTransport transport() {
        return StreamTransport.of(
                this.process.getInputStream(),
                this.process.getOutputStream(),
                Framing.CONTENT_LENGTH,
                TransportLimits.defaults().withMaxMessageBytes(this.maxFrameBytes));
    }

    /**
     * Returns the child JVM pid.
     *
     * @return operating-system process id
     */
    @Override
    public long pid() {
        return this.process.pid();
    }

    /**
     * Delegates liveness to the child process.
     *
     * @return {@code true} while the JVM is alive
     */
    @Override
    public boolean isAlive() {
        return this.process.isAlive();
    }

    /**
     * Waits without consuming an interrupt from the owning thread.
     *
     * @param wait non-negative bounded wait
     * @return {@code true} when process exit was observed
     * @throws NullPointerException if {@code wait} is {@code null}
     * @throws IllegalArgumentException if {@code wait} is negative or overflows nanoseconds
     */
    @Override
    public boolean awaitExit(@NotNull final Duration wait) {
        final long nanos = nanos(wait, "wait");
        try {
            return this.process.waitFor(nanos, TimeUnit.NANOSECONDS);
        } catch (final InterruptedException exception) {
            Thread.currentThread().interrupt();
            return false;
        }
    }

    /**
     * Extends graceful exit while HotSpot assembles a training cache.
     *
     * @param requested caller-requested graceful exit wait
     * @return effective graceful exit wait
     * @throws NullPointerException if {@code requested} is {@code null}
     */
    @NotNull
    @Override
    public Duration exitGrace(@NotNull final Duration requested) {
        return this.aot.exitGrace(requested);
    }

    /**
     * Returns the settled child exit code.
     *
     * @return operating-system exit code
     * @throws IllegalStateException while the process is alive
     */
    @Override
    public int exitCode() {
        try {
            return this.process.exitValue();
        } catch (final IllegalThreadStateException exception) {
            throw new IllegalStateException("worker process is still alive", exception);
        }
    }

    /**
     * Selects the lexicographically first regular fatal-error report from a bounded directory scan.
     *
     * @return report path, or {@code null} when none exists or the directory cannot be read
     */
    @Nullable
    @Override
    public Path crashReport() {
        Path selected = null;
        int examined = 0;
        try (DirectoryStream<Path> reports = Files.newDirectoryStream(this.directory, "hs_err_pid*.log")) {
            for (final Path report : reports) {
                if (examined >= MAX_CRASH_REPORTS) {
                    break;
                }
                examined++;
                if (Files.isRegularFile(report)
                        && (selected == null || report.toString().compareTo(selected.toString()) < 0)) {
                    selected = report;
                }
            }
        } catch (final IOException | SecurityException exception) {
            return null;
        }
        return selected;
    }

    /**
     * Terminates the complete observed worker tree with no normal-destroy grace.
     *
     * @param wait bounded forcible-termination wait
     * @return number of observed processes left alive
     * @throws NullPointerException if {@code wait} is {@code null}
     * @throws IllegalArgumentException if {@code wait} is negative or overflows nanoseconds
     */
    @Override
    public int kill(@NotNull final Duration wait) {
        Objects.requireNonNull(wait, "wait");
        return ProcessTree.terminate(this.process.toHandle(), Duration.ZERO, wait);
    }

    /**
     * Waits for pump EOF up to the bound and decodes the current chronological tail.
     *
     * @param drainWait bounded pump-drain wait
     * @return decoded stderr tail
     * @throws NullPointerException if {@code drainWait} is {@code null}
     * @throws IllegalArgumentException if {@code drainWait} is negative or overflows nanoseconds
     */
    @NotNull
    @Override
    public String stderrTail(@NotNull final Duration drainWait) {
        final long nanos = nanos(drainWait, "drainWait");
        try {
            this.stderrDone.await(nanos, TimeUnit.NANOSECONDS);
        } catch (final InterruptedException exception) {
            Thread.currentThread().interrupt();
        }
        final HeadTailBuffer.Snapshot snapshot = this.stderr.snapshot();
        return StderrText.decode(snapshot.tail(), snapshot.total() > snapshot.tail().length);
    }

    /**
     * Freezes stderr capture and removes the ordinary private directory once.
     */
    @Override
    public synchronized void release() {
        if (this.released) {
            return;
        }
        this.released = true;
        this.stderr.freeze();
        try {
            this.aot.finish(this.directory, this.process.isAlive() ? null : this.process.exitValue());
        } catch (final RuntimeException ignored) {
            // Worker cleanup remains authoritative after optional-cache finalization.
        }
        if (this.crashReport() == null) {
            TempDirectories.deleteRecursively(this.directory, MAX_DELETE_ENTRIES);
        }
    }

    /**
     * Validates a non-negative duration and returns its nanoseconds.
     *
     * @param duration value to validate
     * @param name argument name
     * @return non-negative nanoseconds
     * @throws NullPointerException if {@code duration} is {@code null}
     * @throws IllegalArgumentException if the duration is negative or overflows
     */
    private static long nanos(@NotNull final Duration duration, @NotNull final String name) {
        Objects.requireNonNull(duration, name);
        if (duration.isNegative()) {
            throw new IllegalArgumentException(name + " must not be negative, but was " + duration);
        }
        try {
            return duration.toNanos();
        } catch (final ArithmeticException exception) {
            throw new IllegalArgumentException(name + " must be representable in nanoseconds, but was " + duration,
                    exception);
        }
    }
}
