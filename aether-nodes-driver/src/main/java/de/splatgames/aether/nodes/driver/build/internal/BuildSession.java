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

package de.splatgames.aether.nodes.driver.build.internal;

import de.splatgames.aether.nodes.control.Cancellation;
import de.splatgames.aether.nodes.control.CancellationSource;
import de.splatgames.aether.nodes.diagnostic.report.Diagnostics;
import de.splatgames.aether.nodes.driver.ExitCode;
import de.splatgames.aether.nodes.driver.build.BuildReport;
import de.splatgames.aether.nodes.driver.build.UnitReport;
import de.splatgames.aether.nodes.driver.build.UnitStatus;
import de.splatgames.aether.nodes.driver.input.ScanResult;
import de.splatgames.aether.nodes.driver.input.SourceRoot;
import de.splatgames.aether.nodes.driver.output.OutputTarget;
import de.splatgames.aether.nodes.source.SourceMap;
import de.splatgames.aether.nodes.source.resource.ResourcePolicy;
import de.splatgames.aether.nodes.source.resource.ResourceResolvers;
import de.splatgames.aether.nodes.source.resource.ResourceSnapshot;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.Blocking;
import org.jetbrains.annotations.CheckReturnValue;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

/**
 * Owns the planning and execution lifecycle, worker pool, and build-local action-key state for one compiler invocation.
 *
 * <p>A session is confined to one caller thread. Planning and execution are each one-shot operations. The configured
 * cache and caller-owned output target are never closed or finished by the session. Closing is idempotent and bounds
 * its wait by the configured cancellation grace.
 *
 * @param <I> interface type
 * @author Erik Pförtner
 * @since 0.1.0
 */
@ApiStatus.Internal
public final class BuildSession<I> implements AutoCloseable {

    /**
     * Immutable build settings.
     */
    @NotNull
    private final BuildSettings<I> settings;

    /**
     * Opaque identity embedded in planned builds.
     */
    @NotNull
    private final Object identity = new Object();

    /**
     * Lazily created platform worker pool.
     */
    @Nullable
    private ExecutorService workers;

    /**
     * Session-wide action-key parts computed during planning.
     */
    @Nullable
    private ActionKeys keys;

    /**
     * Whether planning was called.
     */
    private boolean planned;

    /**
     * Whether execution was called.
     */
    private boolean executed;

    /**
     * Whether the session is closed.
     */
    private boolean closed;

    /**
     * Stores settings without creating workers or performing I/O.
     *
     * @param settings immutable settings
     */
    private BuildSession(@NotNull final BuildSettings<I> settings) {
        this.settings = settings;
    }

    /**
     * Opens a single-build session without creating worker threads.
     *
     * @param <I> interface type
     * @param settings immutable build settings
     * @return new open session
     * @throws NullPointerException if {@code settings} is {@code null}
     */
    @NotNull
    @CheckReturnValue
    public static <I> BuildSession<I> open(@NotNull final BuildSettings<I> settings) {
        return new BuildSession<>(Objects.requireNonNull(settings, "settings"));
    }

    /**
     * Loads, scans, groups, and orders one deterministic build plan.
     *
     * @param scan deterministic input scan whose own diagnostics were already reported
     * @param sources build source lineage
     * @param diagnostics caller-thread root collector
     * @param cancellation caller cancellation token
     * @return complete or cancelled planned build owned by this session
     * @throws NullPointerException if an argument is {@code null}
     * @throws IllegalStateException if the session is closed or planning was already called
     * @throws VirtualMachineError for a non-memory fatal virtual-machine failure after worker shutdown
     */
    @Blocking
    @NotNull
    public PlannedBuild plan(@NotNull final ScanResult scan,
            @NotNull final SourceMap sources,
            @NotNull final Diagnostics diagnostics,
            @NotNull final Cancellation cancellation) {
        this.ensureOpen();
        Objects.requireNonNull(scan, "scan");
        Objects.requireNonNull(sources, "sources");
        Objects.requireNonNull(diagnostics, "diagnostics");
        Objects.requireNonNull(cancellation, "cancellation");
        if (this.planned) {
            throw new IllegalStateException("plan was already called");
        }
        this.planned = true;
        this.keys = new ActionKeys(this.settings);
        final Planner<I> planner = new Planner<>(this.settings, this.workers(), this.identity);
        try {
            final PlannedBuild result = planner.plan(scan, sources, diagnostics, cancellation);
            if (result.cancelled()) {
                this.shutdownWorkers();
            }
            return result;
        } catch (final VirtualMachineError fatal) {
            this.shutdownWorkers();
            throw fatal;
        }
    }

    /**
     * Executes a plan owned by this session and commits successful job outputs.
     *
     * @param planned planned build returned by this session
     * @param target caller-owned output target
     * @param diagnostics caller-thread root collector
     * @param cancellation caller cancellation token
     * @return completed execution result
     * @throws NullPointerException if an argument is {@code null}
     * @throws IllegalStateException if the session is closed, execution was already called, or the plan has another
     *         owner
     * @throws VirtualMachineError for a non-memory fatal virtual-machine failure after worker shutdown
     */
    @Blocking
    @NotNull
    public ExecutionResult execute(@NotNull final PlannedBuild planned,
            @NotNull final OutputTarget target,
            @NotNull final Diagnostics diagnostics,
            @NotNull final Cancellation cancellation) {
        this.ensureOpen();
        Objects.requireNonNull(planned, "planned");
        Objects.requireNonNull(target, "target");
        Objects.requireNonNull(diagnostics, "diagnostics");
        Objects.requireNonNull(cancellation, "cancellation");
        if (!planned.ownedBy(this.identity)) {
            throw new IllegalStateException("execute requires a plan of this session");
        }
        if (this.executed) {
            throw new IllegalStateException("execute was already called");
        }
        this.executed = true;
        if (planned.cancelled()) {
            final List<UnitReport> reports = new ArrayList<>(planned.units().size());
            for (final LoadedUnit unit : planned.units()) {
                reports.add(new UnitReport(unit.id(), UnitStatus.CANCELLED, List.of(), Duration.ZERO));
            }
            final BuildReport report = new BuildReport(
                    planned.plan(), reports, Duration.ZERO, this.settings.cache().stats());
            return new ExecutionResult(report, planned.exitCode().worst(ExitCode.CANCELLED), true, "");
        }
        final ResourceSnapshot snapshot = this.resources(planned);
        try (CancellationSource source = CancellationSource.linkedTo(cancellation)) {
            final JobScheduler<I> scheduler = new JobScheduler<>(
                    this.settings,
                    planned,
                    this.workers(),
                    target,
                    diagnostics,
                    source,
                    snapshot,
                    Objects.requireNonNull(this.keys, "action keys"));
            return scheduler.run();
        } catch (final VirtualMachineError fatal) {
            this.shutdownWorkers();
            throw fatal;
        }
    }

    /**
     * Cancels workers and waits for at most the configured grace.
     *
     * <p>The operation is idempotent, never throws, and restores a caught interrupt.
     */
    @Blocking
    @Override
    public void close() {
        if (this.closed) {
            return;
        }
        this.closed = true;
        this.shutdownWorkers();
    }

    /**
     * Returns a bounded lifecycle description.
     *
     * @return planning, execution, and closed flags
     */
    @NotNull
    @Override
    public String toString() {
        return "BuildSession[planned=" + this.planned + ", executed=" + this.executed
                + ", closed=" + this.closed + ']';
    }

    /**
     * Creates or returns the fixed daemon platform-thread pool.
     *
     * @return worker pool
     */
    @NotNull
    private ExecutorService workers() {
        if (this.workers == null) {
            this.workers = Executors.newFixedThreadPool(
                    this.settings.jobs(),
                    Thread.ofPlatform()
                            .name("aether-driver-job-", 0L)
                            .daemon(true)
                            .stackSize(this.settings.stackSize())
                            .factory());
        }
        return this.workers;
    }

    /**
     * Creates one resource snapshot confined to declared source roots.
     *
     * @param planned planned build
     * @return memoizing build resolver
     */
    @NotNull
    @SuppressWarnings("CheckReturnValue")
    private ResourceSnapshot resources(@NotNull final PlannedBuild planned) {
        final ResourcePolicy.Builder policy = ResourcePolicy.builder()
                .allowListing(true)
                .loader(this.settings.loader());
        for (final SourceRoot root : planned.roots()) {
            final Path directory = root.directory().isAbsolute()
                    ? root.directory().normalize()
                    : this.settings.workingDirectory().resolve(root.directory()).normalize();
            policy.allowRoot(directory);
        }
        return ResourceResolvers.snapshot(ResourceResolvers.fileSystem(policy.build()));
    }

    /**
     * Shuts down the pool if created, bounding its first shutdown wait and preserving interruption.
     *
     * <p>A cancelled scheduler has already requested shutdown and consumed the operation's grace. Repeating that wait
     * while closing the session would make one cancellation consume two grace periods.
     */
    private void shutdownWorkers() {
        shutdownWorkers(this.workers, this.settings.cancelGrace());
    }

    /**
     * Shuts down supplied workers and waits only when this call starts their termination.
     *
     * <p>A scheduler that has already cancelled a job pool consumed the operation's grace before the session closes.
     * Skipping a second await keeps cancellation to one bounded wait while still requesting interruption again.
     *
     * @param current worker executor, or {@code null} when no execution started
     * @param grace maximum first-shutdown wait
     * @throws NullPointerException if {@code grace} is {@code null}
     */
    static void shutdownWorkers(@Nullable final ExecutorService current, @NotNull final Duration grace) {
        Objects.requireNonNull(grace, "grace");
        if (current == null) {
            return;
        }
        final boolean alreadyShutdown = current.isShutdown();
        current.shutdownNow();
        if (alreadyShutdown) {
            return;
        }
        boolean interrupted = false;
        try {
            current.awaitTermination(graceNanos(grace), TimeUnit.NANOSECONDS);
        } catch (final InterruptedException _) {
            interrupted = true;
        }
        if (interrupted) {
            Thread.currentThread().interrupt();
        }
    }

    /**
     * Converts a positive duration to a saturating nanosecond timeout.
     *
     * @param duration positive duration
     * @return nanoseconds, saturated at {@link Long#MAX_VALUE}
     */
    static long graceNanos(@NotNull final Duration duration) {
        final long seconds = duration.getSeconds();
        final int nanos = duration.getNano();
        if (seconds > (Long.MAX_VALUE - nanos) / 1_000_000_000L) {
            return Long.MAX_VALUE;
        }
        return seconds * 1_000_000_000L + nanos;
    }

    /**
     * Rejects use after close.
     *
     * @throws IllegalStateException if closed
     */
    private void ensureOpen() {
        if (this.closed) {
            throw new IllegalStateException("session is closed");
        }
    }
}
