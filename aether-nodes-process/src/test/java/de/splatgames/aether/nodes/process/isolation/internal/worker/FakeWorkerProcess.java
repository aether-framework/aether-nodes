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

package de.splatgames.aether.nodes.process.isolation.internal.worker;

import de.splatgames.aether.nodes.json.rpc.endpoint.EndpointTermination;
import de.splatgames.aether.nodes.json.rpc.transport.Framing;
import de.splatgames.aether.nodes.json.rpc.transport.MessageTransport;
import de.splatgames.aether.nodes.json.rpc.transport.StreamTransport;
import de.splatgames.aether.nodes.json.rpc.transport.TransportLimits;
import de.splatgames.aether.nodes.process.isolation.IsolationProtocol;
import de.splatgames.aether.nodes.process.isolation.internal.host.WorkerProcess;
import de.splatgames.aether.nodes.process.isolation.task.TaskRegistry;
import de.splatgames.aether.nodes.process.isolation.worker.WorkerMain;
import de.splatgames.aether.nodes.process.isolation.worker.WorkerServing;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.channels.Channels;
import java.nio.channels.Pipe;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.time.Duration;
import java.util.Objects;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;

/**
 * Provides a deterministic pipe-backed worker-process seam for host supervision tests.
 *
 * <p>The host owns one Content-Length transport while tests either use the opposite worker transport or write hostile
 * bytes directly. Exit and delayed stderr publication are independent, reproducing the process-exit versus pump-drain
 * race without spawning an operating-system process. Every wait and test-thread join is bounded.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class FakeWorkerProcess implements WorkerProcess, AutoCloseable {

    /**
     * Bound used to join fake worker helper threads.
     */
    private static final Duration JOIN_WAIT = Duration.ofSeconds(60);

    /**
     * Stable fake pid allocator.
     */
    @NotNull
    private static final AtomicLong NEXT_PID = new AtomicLong(40_000L);

    /**
     * Stable fake process id.
     */
    private final long pid = NEXT_PID.incrementAndGet();

    /**
     * Host-side transport returned exactly as the process seam.
     */
    @NotNull
    private final MessageTransport hostTransport;

    /**
     * Worker-side transport used by the real worker server fixture.
     */
    @NotNull
    private final MessageTransport workerTransport;

    /**
     * Raw worker input from host messages.
     */
    @NotNull
    private final InputStream workerInput;

    /**
     * Raw worker output to host messages.
     */
    @NotNull
    private final OutputStream workerOutput;

    /**
     * Signals process exit.
     */
    @NotNull
    private final CountDownLatch exited = new CountDownLatch(1);

    /**
     * Signals stderr publication.
     */
    @NotNull
    private final CountDownLatch stderrDone = new CountDownLatch(1);

    /**
     * Number of host kill operations that changed a live process to exited.
     */
    @NotNull
    private final AtomicInteger kills = new AtomicInteger();

    /**
     * Whether release was called.
     */
    @NotNull
    private final AtomicBoolean released = new AtomicBoolean();

    /**
     * Eventual worker-server termination when one is running.
     */
    @NotNull
    private final CompletableFuture<EndpointTermination> serverTermination = new CompletableFuture<>();

    /**
     * Guards alive and exit-code state.
     */
    @NotNull
    private final Object stateLock = new Object();

    /**
     * Whether the fake process is alive.
     */
    private volatile boolean alive = true;

    /**
     * Settled process exit code.
     */
    private int exitCode;

    /**
     * Published decoded standard error.
     */
    @NotNull
    private volatile String stderr = "";

    /**
     * Minimum graceful-exit wait requested by the fake process.
     */
    @NotNull
    private volatile Duration exitGrace = Duration.ZERO;

    /**
     * Optional crash-report path.
     */
    @Nullable
    private volatile Path crashReport;

    /**
     * Optional worker-serving thread.
     */
    @Nullable
    private volatile Thread workerThread;

    /**
     * Optional delayed-stderr publisher thread.
     */
    @Nullable
    private volatile Thread stderrThread;

    /**
     * Creates a fake using the default maximum frame size.
     *
     * @throws IOException if a pipe cannot be opened
     */
    public FakeWorkerProcess() throws IOException {
        this(TransportLimits.DEFAULT_MAX_MESSAGE_BYTES);
    }

    /**
     * Creates a fake with one receive bound on each pipe-backed transport.
     *
     * @param maxFrameBytes positive maximum frame bytes
     * @throws IOException if a pipe cannot be opened
     */
    public FakeWorkerProcess(final int maxFrameBytes) throws IOException {
        final Pipe toHost = Pipe.open();
        final Pipe toWorker = Pipe.open();
        final InputStream hostInput = Channels.newInputStream(toHost.source());
        final OutputStream hostOutput = Channels.newOutputStream(toWorker.sink());
        this.workerInput = Channels.newInputStream(toWorker.source());
        this.workerOutput = Channels.newOutputStream(toHost.sink());
        final TransportLimits limits = TransportLimits.defaults().withMaxMessageBytes(maxFrameBytes);
        this.hostTransport = StreamTransport.of(hostInput, hostOutput, Framing.CONTENT_LENGTH, limits);
        this.workerTransport = StreamTransport.of(
                this.workerInput, this.workerOutput, Framing.CONTENT_LENGTH, limits);
    }

    /**
     * Returns the host-side transport.
     *
     * @return stable host transport
     */
    @NotNull
    @Override
    public MessageTransport transport() {
        return this.hostTransport;
    }

    /**
     * Returns the fixed fake pid.
     *
     * @return fake process id
     */
    @Override
    public long pid() {
        return this.pid;
    }

    /**
     * Reports current fake liveness.
     *
     * @return {@code true} before exit or host kill
     */
    @Override
    public boolean isAlive() {
        return this.alive;
    }

    /**
     * Waits boundedly for fake process exit.
     *
     * @param wait non-negative bounded wait
     * @return {@code true} when exit was observed
     */
    @Override
    public boolean awaitExit(@NotNull final Duration wait) {
        final long nanos = nanos(wait, "wait");
        try {
            return this.exited.await(nanos, TimeUnit.NANOSECONDS);
        } catch (final InterruptedException exception) {
            Thread.currentThread().interrupt();
            return false;
        }
    }

    /**
     * Returns the greater of the supervisor request and the configured fake minimum.
     *
     * @param requested caller-requested graceful exit wait
     * @return effective graceful exit wait
     */
    @NotNull
    @Override
    public Duration exitGrace(@NotNull final Duration requested) {
        Objects.requireNonNull(requested, "requested");
        return requested.compareTo(this.exitGrace) >= 0 ? requested : this.exitGrace;
    }

    /**
     * Returns the settled fake exit code.
     *
     * @return exit code
     * @throws IllegalStateException while alive
     */
    @Override
    public int exitCode() {
        synchronized (this.stateLock) {
            if (this.alive) {
                throw new IllegalStateException("fake worker is still alive");
            }
            return this.exitCode;
        }
    }

    /**
     * Returns the configured crash-report path.
     *
     * @return path or {@code null}
     */
    @Nullable
    @Override
    public Path crashReport() {
        return this.crashReport;
    }

    /**
     * Kills a live fake process and closes its worker-side streams.
     *
     * @param wait ignored validated kill bound
     * @return zero processes left alive
     */
    @Override
    public int kill(@NotNull final Duration wait) {
        nanos(wait, "wait");
        if (this.alive) {
            this.kills.incrementAndGet();
            this.exit(137, this.stderr, Duration.ZERO);
        }
        return 0;
    }

    /**
     * Waits boundedly for delayed stderr publication.
     *
     * @param drainWait non-negative publication wait
     * @return current stderr text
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
        return this.stderr;
    }

    /**
     * Closes remaining worker-side resources and marks release idempotently.
     */
    @Override
    public void release() {
        if (!this.released.compareAndSet(false, true)) {
            return;
        }
        close(this.workerTransport);
    }

    /**
     * Returns the worker-side Content-Length transport.
     *
     * @return stable worker transport
     */
    @NotNull
    public MessageTransport workerTransport() {
        return this.workerTransport;
    }

    /**
     * Returns the raw stream receiving host bytes.
     *
     * @return worker input stream
     */
    @NotNull
    InputStream workerInput() {
        return this.workerInput;
    }

    /**
     * Returns the raw stream sending bytes to the host.
     *
     * @return worker output stream
     */
    @NotNull
    public OutputStream workerOutput() {
        return this.workerOutput;
    }

    /**
     * Writes and flushes hostile or hand-built protocol bytes to the host.
     *
     * @param bytes exact bytes to write
     * @throws IOException if the host side is closed
     */
    public void writeToHost(@NotNull final byte @NotNull [] bytes) throws IOException {
        Objects.requireNonNull(bytes, "bytes");
        this.workerOutput.write(bytes);
        this.workerOutput.flush();
    }

    /**
     * Writes and flushes UTF-8 protocol text to the host.
     *
     * @param text exact text to encode
     * @throws IOException if the host side is closed
     */
    public void writeToHost(@NotNull final String text) throws IOException {
        this.writeToHost(Objects.requireNonNull(text, "text").getBytes(StandardCharsets.UTF_8));
    }

    /**
     * Starts a real standard worker server backed by one task registry.
     *
     * @param registry worker task registry
     * @throws NullPointerException if {@code registry} is {@code null}
     * @throws IllegalStateException if a worker thread was already started
     */
    public void serve(@NotNull final TaskRegistry registry) {
        this.serve(TaskLoader.of(Objects.requireNonNull(registry, "registry")), null);
    }

    /**
     * Starts a real custom worker server.
     *
     * @param custom custom worker main
     * @throws NullPointerException if {@code custom} is {@code null}
     * @throws IllegalStateException if a worker thread was already started
     */
    public void serve(@NotNull final WorkerMain custom) {
        this.serve(
                TaskLoader.of(TaskRegistry.builder().build()),
                Objects.requireNonNull(custom, "custom"));
    }

    /**
     * Starts one real worker-server thread over the worker-side transport.
     *
     * @param loader standard task loader
     * @param custom optional custom worker main
     */
    private synchronized void serve(@NotNull final TaskLoader loader,
            @Nullable final WorkerMain custom) {
        if (this.workerThread != null) {
            throw new IllegalStateException("fake worker server already started");
        }
        final Thread thread = Thread.ofPlatform().name("fake-worker-" + this.pid).daemon(true).unstarted(() -> {
            try {
                final EndpointTermination termination = WorkerServing.serve(
                        this.workerTransport,
                        loader,
                        new WorkerArguments(
                                IsolationProtocol.DEFAULT_EVALUATION_STACK_BYTES,
                                TransportLimits.DEFAULT_MAX_MESSAGE_BYTES),
                        custom);
                this.serverTermination.complete(termination);
                this.exit(0, "", Duration.ZERO);
            } catch (final Throwable failure) {
                this.serverTermination.completeExceptionally(failure);
                this.exit(1, failure.toString(), Duration.ZERO);
            }
        });
        this.workerThread = thread;
        thread.start();
    }

    /**
     * Marks the fake exited, closes worker streams, and publishes stderr after an optional bounded delay.
     *
     * @param code settled exit code
     * @param stderrText stderr text to publish
     * @param stderrDelay non-negative publication delay
     * @throws NullPointerException if a reference argument is {@code null}
     * @throws IllegalArgumentException if {@code stderrDelay} is negative or overflows nanoseconds
     */
    public void exit(final int code,
            @NotNull final String stderrText,
            @NotNull final Duration stderrDelay) {
        Objects.requireNonNull(stderrText, "stderrText");
        final long delayNanos = nanos(stderrDelay, "stderrDelay");
        synchronized (this.stateLock) {
            if (!this.alive) {
                return;
            }
            this.alive = false;
            this.exitCode = code;
        }
        close(this.workerTransport);
        this.exited.countDown();
        if (delayNanos == 0) {
            this.publishStderr(stderrText);
            return;
        }
        final Thread publisher = Thread.ofPlatform()
                .name("fake-worker-stderr-" + this.pid)
                .daemon(true)
                .unstarted(() -> {
                    try {
                        new CountDownLatch(1).await(delayNanos, TimeUnit.NANOSECONDS);
                    } catch (final InterruptedException exception) {
                        Thread.currentThread().interrupt();
                    }
                    this.publishStderr(stderrText);
                });
        this.stderrThread = publisher;
        publisher.start();
    }

    /**
     * Configures a minimum graceful-exit wait for supervision tests.
     *
     * @param wait non-negative wait
     * @throws NullPointerException if {@code wait} is {@code null}
     * @throws IllegalArgumentException if {@code wait} is negative or cannot be represented in nanoseconds
     */
    public void minimumExitGrace(@NotNull final Duration wait) {
        nanos(wait, "wait");
        this.exitGrace = wait;
    }

    /**
     * Configures optional fatal-error report evidence.
     *
     * @param report report path, or {@code null}
     */
    public void crashReport(@Nullable final Path report) {
        this.crashReport = report;
    }

    /**
     * Returns the number of kills that changed a live fake to exited.
     *
     * @return non-negative kill count
     */
    public int killCount() {
        return this.kills.get();
    }

    /**
     * Reports whether process resources were released.
     *
     * @return release state
     */
    public boolean released() {
        return this.released.get();
    }

    /**
     * Returns the eventual real worker-server termination.
     *
     * @return stable termination future
     */
    @NotNull
    CompletableFuture<EndpointTermination> serverTermination() {
        return this.serverTermination;
    }

    /**
     * Kills, releases, and joins every fake helper thread within two seconds per thread.
     */
    @Override
    public void close() {
        this.kill(JOIN_WAIT);
        this.release();
        join(this.workerThread, "worker server");
        join(this.stderrThread, "stderr publisher");
    }

    /**
     * Publishes one immutable stderr value and releases drain waiters.
     *
     * @param text stderr text
     */
    private void publishStderr(@NotNull final String text) {
        this.stderr = text;
        this.stderrDone.countDown();
    }

    /**
     * Joins one optional helper thread with the common bound.
     *
     * @param thread helper thread, or {@code null}
     * @param role assertion role
     */
    private static void join(@Nullable final Thread thread, @NotNull final String role) {
        if (thread == null || thread == Thread.currentThread()) {
            return;
        }
        try {
            thread.join(JOIN_WAIT.toMillis());
        } catch (final InterruptedException exception) {
            Thread.currentThread().interrupt();
            throw new AssertionError("interrupted while joining fake " + role, exception);
        }
        if (thread.isAlive()) {
            throw new AssertionError("fake " + role + " did not stop within " + JOIN_WAIT);
        }
    }

    /**
     * Closes one transport without replacing the test's primary observation.
     *
     * @param transport transport to close
     */
    private static void close(@NotNull final MessageTransport transport) {
        try {
            transport.close();
        } catch (final IOException ignored) {
            // Closing the opposite pipe can race this idempotent cleanup.
        }
    }

    /**
     * Validates a non-negative duration and returns nanoseconds.
     *
     * @param duration duration to validate
     * @param name argument name
     * @return non-negative nanoseconds
     */
    private static long nanos(@NotNull final Duration duration, @NotNull final String name) {
        Objects.requireNonNull(duration, name);
        if (duration.isNegative()) {
            throw new IllegalArgumentException(name + " must not be negative, but was " + duration);
        }
        try {
            return duration.toNanos();
        } catch (final ArithmeticException exception) {
            throw new IllegalArgumentException(
                    name + " must be representable in nanoseconds, but was " + duration, exception);
        }
    }
}
