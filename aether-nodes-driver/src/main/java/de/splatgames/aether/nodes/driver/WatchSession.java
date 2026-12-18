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

package de.splatgames.aether.nodes.driver;

import de.splatgames.aether.nodes.control.CancellationSource;
import de.splatgames.aether.nodes.diagnostic.Diagnostic;
import de.splatgames.aether.nodes.diagnostic.DiagnosticList;
import de.splatgames.aether.nodes.diagnostic.render.HumanRenderer;
import de.splatgames.aether.nodes.diagnostic.report.Diagnostics;
import de.splatgames.aether.nodes.driver.cli.ParsedOptions;
import de.splatgames.aether.nodes.driver.watch.WatchOptions;
import de.splatgames.aether.nodes.driver.watch.internal.ChangeMonitor;
import de.splatgames.aether.nodes.driver.watch.internal.WatchScope;
import de.splatgames.aether.nodes.driver.watch.internal.WatchStart;
import de.splatgames.aether.nodes.source.SourceMap;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.nio.file.Files;
import java.nio.file.InvalidPathException;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.SortedSet;
import java.util.TreeSet;

/**
 * Coordinates the caller-owned build loop with the daemon change monitor for one invocation.
 *
 * <p>The caller thread alone runs builds and writes invocation appendables. The watch thread publishes verified paths,
 * fallback notices and failures through one short-held lock; cancellation listeners and all other foreign code run
 * after that lock is released.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class WatchSession implements ChangeMonitor.Listener {

    /**
     * Describes ownership of the prepared change source and running monitor.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private enum State {
        /**
         * No watch setup has succeeded.
         */
        NEW,
        /**
         * A source and pre-build baseline are owned by the session.
         */
        PREPARED,
        /**
         * The monitor owns the source and publishes rebuild requests.
         */
        WATCHING,
        /**
         * Monitoring has ended and every owned resource has been closed.
         */
        ENDED
    }

    /**
     * Immutable driver configuration reused for each iteration build.
     */
    @NotNull
    private final ConfiguredDriver config;

    /**
     * Invocation whose appendables remain confined to the caller thread.
     */
    @NotNull
    private final DriverInvocation invocation;

    /**
     * Guards lifecycle transitions and values exchanged with the watch thread.
     */
    @NotNull
    private final Object lock = new Object();

    /**
     * Writes an internal-error report if monitoring fails.
     */
    @NotNull
    private final IceReports ice;

    /**
     * Verified changed paths accumulated until the next build starts.
     */
    @NotNull
    private final SortedSet<Path> changed = new TreeSet<>();

    /**
     * Current lifecycle state guarded by {@link #lock}.
     */
    @NotNull
    private State state = State.NEW;

    /**
     * Prepared source and baseline before monitor ownership begins, guarded by {@link #lock}.
     */
    @Nullable
    private WatchStart.Started started;

    /**
     * Fixed first-build operand scope, guarded by {@link #lock}.
     */
    @Nullable
    private WatchScope scope;

    /**
     * Cancellation source for the build currently running on the caller thread, guarded by {@link #lock}.
     */
    @Nullable
    private CancellationSource current;

    /**
     * Last completed build result, confined to the caller thread after watching starts.
     */
    @Nullable
    private DriverResult last;

    /**
     * Requests another build after the current one, guarded by {@link #lock}.
     */
    private boolean rebuild;

    /**
     * Requests an overflow notice before the next build diagnostics, guarded by {@link #lock}.
     */
    private boolean overflowNotice;

    /**
     * Number of unique paths represented by the next separator, guarded by {@link #lock}.
     */
    private int pendingCount;

    /**
     * Latest pending polling-fallback notice, guarded by {@link #lock}.
     */
    @Nullable
    private Fallback fallbackNotice;

    /**
     * Failure that stopped the watch thread, guarded by {@link #lock}.
     */
    @Nullable
    private Throwable monitorFailure;

    /**
     * Creates a dormant session without opening file-system resources.
     *
     * @param config immutable driver configuration
     * @param invocation invocation watched and rerun by the session
     * @throws NullPointerException if an argument is {@code null}
     */
    WatchSession(@NotNull final ConfiguredDriver config, @NotNull final DriverInvocation invocation) {
        this.config = Objects.requireNonNull(config, "config");
        this.invocation = Objects.requireNonNull(invocation, "invocation");
        this.ice = new IceReports(
                config.identity(), config.framework(), invocation.iceReportDirectory(), Clock.systemUTC());
        this.ice.arguments(invocation.arguments());
    }

    /**
     * Prepares the initial baseline or writes notices immediately before an iteration build.
     *
     * @param options parsed options for the build about to start
     * @param output build-local diagnostic destination
     * @param collector build-local root collector
     * @throws NullPointerException if an argument is {@code null}
     */
    void beforeBuild(@NotNull final ParsedOptions options,
            @NotNull final DiagnosticOutput output,
            @NotNull final Diagnostics collector) {
        Objects.requireNonNull(options, "options");
        Objects.requireNonNull(output, "output");
        Objects.requireNonNull(collector, "collector");
        final State observed;
        synchronized (this.lock) {
            observed = this.state;
        }
        if (observed == State.NEW) {
            this.prepare(options, collector);
        } else if (observed == State.WATCHING) {
            this.writeIterationNotices(output, collector);
        }
    }

    /**
     * Starts monitoring after the first build and runs replacement builds until cancellation or monitor failure.
     *
     * @param first first completed build result
     * @return the last result folded with cancellation or monitoring failure
     * @throws NullPointerException if {@code first} is {@code null}
     * @throws VirtualMachineError if a fatal non-stack virtual-machine failure reaches the watch boundary
     */
    @NotNull
    DriverResult continueAfter(@NotNull final DriverResult first) {
        Objects.requireNonNull(first, "first");
        final WatchStart.Started prepared;
        final WatchScope preparedScope;
        synchronized (this.lock) {
            if (this.state != State.PREPARED) {
                return first;
            }
            prepared = Objects.requireNonNull(this.started, "started");
            preparedScope = Objects.requireNonNull(this.scope, "scope");
        }
        this.last = first;
        if (this.invocation.cancellation().isCancelled()) {
            this.endPrepared(prepared);
            return withExit(first, first.exitCode().worst(ExitCode.CANCELLED));
        }

        final CancellationSource watching = CancellationSource.linkedTo(this.invocation.cancellation());
        final CancellationSource.Registration wake = watching.onCancel(this::signal);
        if (watching.isCancelled()) {
            wake.close();
            watching.close();
            this.endPrepared(prepared);
            return withExit(first, first.exitCode().worst(ExitCode.CANCELLED));
        }
        final ChangeMonitor monitor = new ChangeMonitor(
                preparedScope, prepared, this.config.watchOptions(), this);
        synchronized (this.lock) {
            this.state = State.WATCHING;
        }

        LoopEnd end;
        Throwable cleanupFailure = null;
        try {
            monitor.start();
            end = this.runBuildLoop(watching);
        } catch (final Throwable failure) {
            end = new LoopEnd(failure, false);
        } finally {
            try {
                monitor.close();
            } catch (final Throwable closeFailure) {
                cleanupFailure = closeFailure;
            }
            wake.close();
            watching.close();
            synchronized (this.lock) {
                this.current = null;
                this.started = null;
                this.scope = null;
                this.state = State.ENDED;
            }
        }
        if (end.failure() == null && !end.interrupted() && cleanupFailure != null) {
            end = new LoopEnd(cleanupFailure, false);
        }
        if (end.interrupted()) {
            Thread.currentThread().interrupt();
        }
        final DriverResult completed = Objects.requireNonNull(this.last, "last");
        if (end.failure() != null) {
            return this.failureResult(completed, end.failure());
        }
        return withExit(completed, completed.exitCode().worst(ExitCode.CANCELLED));
    }

    /**
     * Closes a prepared source when a fatal first build exits before monitoring starts.
     */
    void abandon() {
        final WatchStart.Started prepared;
        synchronized (this.lock) {
            if (this.state != State.PREPARED) {
                return;
            }
            prepared = this.started;
            this.started = null;
            this.scope = null;
            this.state = State.ENDED;
        }
        if (prepared != null) {
            prepared.source().close();
        }
    }

    /**
     * Publishes verified changes and cancels the superseded build after releasing the session lock.
     *
     * @param paths immutable changed paths
     * @param overflow whether event loss preceded the verifying scan
     * @throws NullPointerException if {@code paths} is {@code null}
     */
    @Override
    public void changed(@NotNull final SortedSet<Path> paths, final boolean overflow) {
        Objects.requireNonNull(paths, "paths");
        final CancellationSource running;
        synchronized (this.lock) {
            this.changed.addAll(paths);
            this.overflowNotice |= overflow;
            this.rebuild = true;
            running = this.current;
            this.lock.notifyAll();
        }
        if (running != null) {
            running.cancel();
        }
    }

    /**
     * Retains the newest polling-fallback notice for the next build.
     *
     * @param reason deterministic I/O reason
     * @param interval configured polling interval
     */
    @Override
    public void fellBack(@NotNull final String reason, @NotNull final Duration interval) {
        final Fallback notice = new Fallback(reason, interval);
        synchronized (this.lock) {
            this.fallbackNotice = notice;
        }
    }

    /**
     * Wakes the caller so a monitor failure can become the terminal driver result.
     *
     * @param failure throwable that stopped monitoring
     * @throws NullPointerException if {@code failure} is {@code null}
     */
    @Override
    public void failed(@NotNull final Throwable failure) {
        Objects.requireNonNull(failure, "failure");
        synchronized (this.lock) {
            this.monitorFailure = failure;
            this.lock.notifyAll();
        }
    }

    /**
     * Resolves fixed operands, opens a change source and captures the baseline before input scanning.
     *
     * @param options first build's parsed options
     * @param collector first build's collector
     */
    private void prepare(@NotNull final ParsedOptions options, @NotNull final Diagnostics collector) {
        final List<Path> directories = new ArrayList<>();
        final List<Path> files = new ArrayList<>();
        for (final String operand : options.operands()) {
            try {
                final Path path = Path.of(operand);
                final Path absolute = (path.isAbsolute()
                        ? path
                        : this.invocation.workingDirectory().resolve(path)).normalize();
                if (Files.isDirectory(absolute)) {
                    directories.add(absolute);
                } else {
                    files.add(absolute);
                }
            } catch (final InvalidPathException _) {
                // Input scanning reports malformed operands; they cannot contribute a watchable path.
            }
        }
        final ReservedPaths reserved = ReservedPaths.of(options, this.invocation);
        final WatchOptions watchOptions = this.config.watchOptions();
        final WatchScope scope = WatchScope.of(
                directories, files, watchOptions.ignored(), reserved::reserved);
        final WatchStart.Started opened = WatchStart.open(
                scope, watchOptions, this.invocation.cancellation());
        try {
            if (opened.fallbackReason() != null) {
                collector.emit(FacadeDiagnostics.watchUnavailable(
                        opened.fallbackReason(), watchOptions.pollInterval()));
            }
            synchronized (this.lock) {
                this.started = opened;
                this.scope = scope;
                this.state = State.PREPARED;
            }
        } catch (final Throwable failure) {
            opened.source().close();
            throw failure;
        }
    }

    /**
     * Emits a rebuild separator and deferred monitor notices without holding the exchange lock.
     *
     * @param output current build destination
     * @param collector current build collector
     */
    private void writeIterationNotices(@NotNull final DiagnosticOutput output,
            @NotNull final Diagnostics collector) {
        final int count;
        final boolean overflow;
        final Fallback fallback;
        synchronized (this.lock) {
            count = this.pendingCount;
            overflow = this.overflowNotice;
            fallback = this.fallbackNotice;
            this.overflowNotice = false;
            this.fallbackNotice = null;
        }
        output.separator(separator(count));
        if (overflow) {
            collector.emit(FacadeDiagnostics.watchOverflow());
        }
        if (fallback != null) {
            collector.emit(FacadeDiagnostics.watchUnavailable(fallback.reason(), fallback.interval()));
        }
    }

    /**
     * Runs caller-thread builds in response to monitor publications.
     *
     * @param watching invocation-linked session cancellation
     * @return cancellation, interruption or monitor-failure termination
     */
    @NotNull
    private LoopEnd runBuildLoop(@NotNull final CancellationSource watching) {
        while (true) {
            final CancellationSource buildCancellation;
            synchronized (this.lock) {
                while (!this.rebuild && this.monitorFailure == null && !watching.isCancelled()) {
                    try {
                        this.lock.wait(100L);
                    } catch (final InterruptedException _) {
                        return new LoopEnd(null, true);
                    }
                }
                if (watching.isCancelled()) {
                    return new LoopEnd(null, false);
                }
                if (this.monitorFailure != null) {
                    return new LoopEnd(this.monitorFailure, false);
                }
                this.pendingCount = this.changed.size();
                this.changed.clear();
                this.rebuild = false;
                buildCancellation = CancellationSource.linkedTo(this.invocation.cancellation());
                this.current = buildCancellation;
            }
            try {
                final DriverInvocation iteration = this.invocation.toBuilder()
                        .cancellation(buildCancellation.token())
                        .build();
                this.last = new DriverRun(
                        this.config, iteration, DriverRun.Mode.RUN, this).execute();
            } finally {
                synchronized (this.lock) {
                    if (this.current == buildCancellation) {
                        this.current = null;
                    }
                }
                buildCancellation.close();
            }
        }
    }

    /**
     * Closes a baseline that will never be handed to a monitor and marks the session ended.
     *
     * @param prepared owned prepared state
     */
    private void endPrepared(@NotNull final WatchStart.Started prepared) {
        synchronized (this.lock) {
            this.started = null;
            this.scope = null;
            this.state = State.ENDED;
        }
        prepared.source().close();
    }

    /**
     * Converts a monitoring failure to an appended driver diagnostic and internal-error status.
     *
     * @param completed last completed build
     * @param failure monitoring failure
     * @return immutable failed watch-session result
     * @throws VirtualMachineError if {@code failure} is a fatal non-stack virtual-machine error
     */
    @NotNull
    private DriverResult failureResult(@NotNull final DriverResult completed,
            @NotNull final Throwable failure) {
        if (failure instanceof VirtualMachineError fatal && !(failure instanceof StackOverflowError)) {
            try {
                this.ice.report("driver:watching", failure);
            } catch (final Throwable _) {
                // The original fatal failure remains authoritative.
            }
            throw fatal;
        }
        final String note = this.iceNote(failure);
        final Diagnostic internal = FacadeDiagnostics.internalDriverError("watching", failure, note);
        this.renderBestEffort(internal);
        final DiagnosticList diagnostics = completed.diagnostics().concat(DiagnosticList.of(List.of(internal)));
        final Path report = completed.iceReport() == null ? this.ice.firstReport() : completed.iceReport();
        return new DriverResult(
                completed.exitCode().worst(ExitCode.INTERNAL_ERROR),
                diagnostics,
                completed.report(),
                report);
    }

    /**
     * Creates the best available report note for a monitor failure.
     *
     * @param failure monitoring failure
     * @return successful path note or bounded report-failure note
     */
    @NotNull
    private String iceNote(@NotNull final Throwable failure) {
        try {
            return "the report was written to " + this.ice.report("driver:watching", failure);
        } catch (final Throwable reportFailure) {
            final String simple = reportFailure.getClass().getSimpleName();
            return simple.isEmpty()
                    ? "an internal error report could not be written"
                    : "an internal error report could not be written: " + simple;
        }
    }

    /**
     * Renders an appended watch failure without letting destination failure replace the result.
     *
     * @param diagnostic final watch failure diagnostic
     */
    private void renderBestEffort(@NotNull final Diagnostic diagnostic) {
        try {
            HumanRenderer.builder().build().render(
                    diagnostic, SourceMap.create(), this.invocation.stderr());
        } catch (final Throwable _) {
            // A best-effort fallback has no further reporting destination.
        }
    }

    /**
     * Wakes a caller waiting for invocation cancellation.
     */
    private void signal() {
        synchronized (this.lock) {
            this.lock.notifyAll();
        }
    }

    /**
     * Builds the deterministic changed-file separator.
     *
     * @param count number of unique changed paths
     * @return singular or plural separator text
     */
    @NotNull
    private static String separator(final int count) {
        return count == 1
                ? "---- 1 changed file ----"
                : "---- " + count + " changed files ----";
    }

    /**
     * Copies a result with one replacement exit status.
     *
     * @param result source result
     * @param exit replacement folded status
     * @return immutable copy preserving diagnostics and report details
     */
    @NotNull
    private static DriverResult withExit(@NotNull final DriverResult result,
            @NotNull final ExitCode exit) {
        return new DriverResult(exit, result.diagnostics(), result.report(), result.iceReport());
    }

    /**
     * Stores one polling fallback notice until a build can report it.
     *
     * @param reason deterministic I/O reason
     * @param interval polling interval now active
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record Fallback(@NotNull String reason, @NotNull Duration interval) {

        /**
         * Validates the deferred notice.
         *
         * @param reason deterministic reason
         * @param interval positive interval
         * @throws NullPointerException if an argument is {@code null}
         */
        private Fallback(@NotNull final String reason, @NotNull final Duration interval) {
            this.reason = Objects.requireNonNull(reason, "reason");
            this.interval = Objects.requireNonNull(interval, "interval");
        }
    }

    /**
     * Describes why the caller-thread watch loop ended.
     *
     * @param failure monitor or loop failure, or {@code null} for cancellation
     * @param interrupted whether the caller interrupt status must be restored
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record LoopEnd(@Nullable Throwable failure, boolean interrupted) {
    }
}
