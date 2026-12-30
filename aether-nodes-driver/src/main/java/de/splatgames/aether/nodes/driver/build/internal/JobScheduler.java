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

import de.splatgames.aether.nodes.control.CancellationSource;
import de.splatgames.aether.nodes.diagnostic.Diagnostic;
import de.splatgames.aether.nodes.diagnostic.DiagnosticList;
import de.splatgames.aether.nodes.diagnostic.Severity;
import de.splatgames.aether.nodes.diagnostic.report.DiagnosticPolicy;
import de.splatgames.aether.nodes.diagnostic.report.ErrorReported;
import de.splatgames.aether.nodes.diagnostic.report.Diagnostics;
import de.splatgames.aether.nodes.driver.DriverCodes;
import de.splatgames.aether.nodes.driver.ExitCode;
import de.splatgames.aether.nodes.driver.build.BuildReport;
import de.splatgames.aether.nodes.driver.build.Job;
import de.splatgames.aether.nodes.driver.build.JobExecutor;
import de.splatgames.aether.nodes.driver.build.JobOutcome;
import de.splatgames.aether.nodes.driver.build.UnitReport;
import de.splatgames.aether.nodes.driver.build.UnitStatus;
import de.splatgames.aether.nodes.driver.input.UnitId;
import de.splatgames.aether.nodes.driver.internal.CacheDiagnostics;
import de.splatgames.aether.nodes.driver.internal.IoReasons;
import de.splatgames.aether.nodes.driver.output.CommitReport;
import de.splatgames.aether.nodes.driver.output.OutputKind;
import de.splatgames.aether.nodes.driver.output.OutputPath;
import de.splatgames.aether.nodes.driver.output.OutputTarget;
import de.splatgames.aether.nodes.driver.report.BuildEventWriter;
import de.splatgames.aether.nodes.source.SourceId;
import de.splatgames.aether.nodes.source.resource.ResourceResolver;
import de.splatgames.aether.nodes.source.resource.SourceCodes;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.PriorityQueue;
import java.util.SortedMap;
import java.util.TreeMap;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;

/**
 * Dispatches compile work, reorders completions, and performs every observable joiner-thread operation in plan order.
 *
 * <p>Worker results become visible only through the completion queue. Diagnostics, output commits, artifact events,
 * unit events, status classification, and cache warnings all occur on the caller thread. Cancellation waits for one
 * bounded grace period and never commits work that completed after cancellation was observed.
 *
 * @param <I> interface type
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class JobScheduler<I> {

    /**
     * Queue poll interval for cancellation and interrupt observation.
     */
    private static final long POLL_MILLIS = 50L;

    /**
     * Session settings.
     */
    @NotNull
    private final BuildSettings<I> settings;

    /**
     * Planned build state.
     */
    @NotNull
    private final PlannedBuild planned;

    /**
     * Session worker pool.
     */
    @NotNull
    private final ExecutorService workers;

    /**
     * Output target supplied by the caller.
     */
    @NotNull
    private final OutputTarget target;

    /**
     * Root collector owned by the joiner thread.
     */
    @NotNull
    private final Diagnostics diagnostics;

    /**
     * Linked build cancellation source.
     */
    @NotNull
    private final CancellationSource cancellation;

    /**
     * Shared build resource resolver.
     */
    @NotNull
    private final ResourceResolver resources;

    /**
     * Session action-key calculator.
     */
    @NotNull
    private final ActionKeys keys;

    /**
     * Unlimited private-job policy.
     */
    @NotNull
    private final DiagnosticPolicy jobPolicy;

    /**
     * Compile jobs in plan order.
     */
    @NotNull
    private final List<Job.Compile> compileJobs;

    /**
     * Stable plan-order indexes by compile job id.
     */
    @NotNull
    private final Map<String, Integer> jobOrder = new HashMap<>();

    /**
     * Compile dependencies whose completions have not become observable by job id.
     */
    @NotNull
    private final Map<String, Integer> remainingDependencies = new HashMap<>();

    /**
     * Compile jobs released by each completed dependency.
     */
    @NotNull
    private final Map<String, List<Job.Compile>> dependents = new HashMap<>();

    /**
     * Ready compile jobs ordered by their stable plan position.
     */
    @NotNull
    private final PriorityQueue<Job.Compile> ready = new PriorityQueue<>(
            Comparator.comparingInt(job -> this.jobOrder.get(job.id())));

    /**
     * Compile state by job id.
     */
    @NotNull
    private final Map<String, State> states = new LinkedHashMap<>();

    /**
     * Completed immutable compile results by job id.
     */
    @NotNull
    private final Map<String, CompileTask.Result<I>> results = new HashMap<>();

    /**
     * Completions waiting for their plan-order turn.
     */
    @NotNull
    private final Map<String, JobCompletion<CompileTask.Result<I>>> completed = new HashMap<>();

    /**
     * Final reports in compile-job and group order.
     */
    @NotNull
    private final List<UnitReport> reports = new ArrayList<>();

    /**
     * Compile output bytes retained only for packaging.
     */
    @NotNull
    private final SortedMap<OutputPath, byte[]> committedOutputs = new TreeMap<>();

    /**
     * Shared cache-disable state.
     */
    @NotNull
    private final CompileTask.CacheControl cacheControl = new CompileTask.CacheControl();

    /**
     * Source ids of loaded planned roots.
     */
    @NotNull
    private final Map<SourceId, UnitId> scannedRoots;

    /**
     * Optional deterministic cache explanation.
     */
    @NotNull
    private final StringBuilder explanation = new StringBuilder();

    /**
     * Worst execution status delivered by this scheduler.
     */
    @NotNull
    private ExitCode exit = ExitCode.SUCCESS;

    /**
     * Whether cancellation was observed.
     */
    private boolean cancelled;

    /**
     * Whether the caller interrupt must be restored.
     */
    private boolean interrupted;

    /**
     * Whether AN0853 was emitted.
     */
    private boolean cachePutWarning;

    /**
     * Whether event delivery remains available after a sticky destination failure.
     */
    private boolean eventsAvailable = true;

    /**
     * Creates one scheduler call.
     *
     * @param settings session settings
     * @param planned planned build
     * @param workers worker pool
     * @param target output target
     * @param diagnostics root collector
     * @param cancellation linked build cancellation source
     * @param resources shared resource resolver
     * @param keys session action keys
     * @throws NullPointerException if an argument is {@code null}
     */
    JobScheduler(@NotNull final BuildSettings<I> settings,
            @NotNull final PlannedBuild planned,
            @NotNull final ExecutorService workers,
            @NotNull final OutputTarget target,
            @NotNull final Diagnostics diagnostics,
            @NotNull final CancellationSource cancellation,
            @NotNull final ResourceResolver resources,
            @NotNull final ActionKeys keys) {
        this.settings = Objects.requireNonNull(settings, "settings");
        this.planned = Objects.requireNonNull(planned, "planned");
        this.workers = Objects.requireNonNull(workers, "workers");
        this.target = Objects.requireNonNull(target, "target");
        this.diagnostics = Objects.requireNonNull(diagnostics, "diagnostics");
        this.cancellation = Objects.requireNonNull(cancellation, "cancellation");
        this.resources = Objects.requireNonNull(resources, "resources");
        this.keys = Objects.requireNonNull(keys, "keys");
        this.jobPolicy = diagnostics.policy().toBuilder().errorLimit(0).warningLimit(0).build();
        final List<Job.Compile> jobs = new ArrayList<>();
        for (final Job job : planned.plan().jobs()) {
            if (job instanceof Job.Compile compile) {
                jobs.add(compile);
                this.states.put(compile.id(), State.WAITING);
            }
        }
        this.compileJobs = List.copyOf(jobs);
        for (int index = 0; index < this.compileJobs.size(); index++) {
            final Job.Compile job = this.compileJobs.get(index);
            this.jobOrder.put(job.id(), index);
            this.remainingDependencies.put(job.id(), job.dependsOn().size());
            for (final String dependency : job.dependsOn()) {
                this.dependents.computeIfAbsent(dependency, _ -> new ArrayList<>()).add(job);
            }
        }
        for (final Job.Compile job : this.compileJobs) {
            if (Objects.requireNonNull(this.remainingDependencies.get(job.id()), "dependency count") == 0) {
                this.ready.add(job);
            }
        }
        final Map<SourceId, UnitId> roots = new HashMap<>();
        for (final LoadedUnit unit : planned.units()) {
            if (unit.source() != null) {
                roots.put(unit.source().id(), unit.id());
            }
        }
        this.scannedRoots = Map.copyOf(roots);
        if (settings.explainCache()) {
            this.appendExplanationHeader();
        }
    }

    /**
     * Executes all jobs and returns after normal completion or bounded cancellation cleanup.
     *
     * @return complete execution result
     * @throws IllegalStateException if the compile graph cannot make progress
     */
    @NotNull
    ExecutionResult run() {
        final long started = System.nanoTime();
        final BlockingQueue<JobCompletion<CompileTask.Result<I>>> queue = new LinkedBlockingQueue<>();
        int running = 0;
        int nextToJoin = 0;
        try {
            while (nextToJoin < this.compileJobs.size()) {
                if (this.observeCancellation()) {
                    this.cancelCompileJobs(queue, running, nextToJoin);
                    nextToJoin = this.compileJobs.size();
                    break;
                }
                boolean dispatched = false;
                while (running < this.settings.jobs() && !this.diagnostics.isSaturated()) {
                    final Job.Compile job = this.ready.poll();
                    if (job == null) {
                        break;
                    }
                    if (this.states.get(job.id()) != State.WAITING) {
                        continue;
                    }
                    this.submitCompile(job, queue);
                    this.states.put(job.id(), State.RUNNING);
                    running++;
                    dispatched = true;
                }
                if (running == 0) {
                    if (this.diagnostics.isSaturated()) {
                        nextToJoin = this.skipWaiting(nextToJoin);
                        break;
                    }
                    if (!dispatched) {
                        throw new IllegalStateException("compile scheduler made no progress");
                    }
                }
                final JobCompletion<CompileTask.Result<I>> completion = this.poll(queue);
                if (completion == null) {
                    continue;
                }
                running--;
                this.completed.put(completion.subject(), completion);
                this.states.put(completion.subject(), State.DONE);
                this.publishCompletedResult(completion);
                if (completion.kind() != JobCompletion.Kind.CANCELLED
                        && completion.kind() != JobCompletion.Kind.FATAL) {
                    this.releaseDependents(this.compileJob(completion.subject()));
                }
                while (nextToJoin < this.compileJobs.size()) {
                    final Job.Compile job = this.compileJobs.get(nextToJoin);
                    final JobCompletion<CompileTask.Result<I>> ready = this.completed.remove(job.id());
                    if (ready == null) {
                        break;
                    }
                    this.joinCompile(job, ready, true);
                    this.states.put(job.id(), State.JOINED);
                    nextToJoin++;
                }
            }
            if (!this.cancelled) {
                this.runNonCompileJobs();
            }
        } catch (final FatalCompletion fatal) {
            this.cancelled = true;
            this.cancelSilently();
            this.workers.shutdownNow();
            throw fatal.failure();
        } finally {
            if (this.interrupted) {
                Thread.currentThread().interrupt();
            }
        }
        final long elapsedNanos = Math.max(0L, System.nanoTime() - started);
        final ExitCode resultCode = this.planned.exitCode().worst(this.exit);
        final BuildReport report = new BuildReport(
                this.planned.plan(),
                this.reports,
                Duration.ofNanos(elapsedNanos),
                this.settings.cache().stats());
        return new ExecutionResult(report, resultCode, this.cancelled,
                this.settings.explainCache() ? this.explanation.toString() : "");
    }

    /**
     * Submits one compile task with snapshots of dependency completions already visible to the joiner.
     *
     * @param job compile job
     * @param queue completion queue
     */
    private void submitCompile(@NotNull final Job.Compile job,
            @NotNull final BlockingQueue<JobCompletion<CompileTask.Result<I>>> queue) {
        final Map<String, CompileTask.Result<I>> dependencies = new HashMap<>();
        for (final String id : job.dependsOn()) {
            dependencies.put(id, Objects.requireNonNull(this.results.get(id), "completed dependency " + id));
        }
        final CompileTask<I> task = new CompileTask<>(
                this.settings,
                this.planned,
                job,
                this.keys,
                dependencies,
                this.resources,
                this.cacheControl,
                this.cancellation.token(),
                this.jobPolicy,
                this.scannedRoots);
        JobRunner.submit(this.workers, queue, this.cancellation.token(), job.id(), task::call);
    }

    /**
     * Publishes the dependency view of one completed job before its plan-order join.
     *
     * <p>Dependents receive immutable compiler results as soon as their prerequisite completion is visible. A later
     * output-commit failure changes only the prerequisite's final report; it cannot invalidate an interface already
     * decoded from that completed compiler result.
     *
     * @param completion completed compile task
     */
    private void publishCompletedResult(@NotNull final JobCompletion<CompileTask.Result<I>> completion) {
        final Job.Compile job = this.compileJob(completion.subject());
        final CompileTask.Result<I> result = completion.kind() == JobCompletion.Kind.SUCCEEDED
                ? Objects.requireNonNull(completion.value(), "compile completion result")
                : CompileTask.Result.loadFailed(job);
        this.results.put(job.id(), result);
    }

    /**
     * Returns a compile job by its stable id.
     *
     * @param id compile job id
     * @return matching planned compile job
     * @throws IllegalStateException if the completion names no compile job
     */
    @NotNull
    private Job.Compile compileJob(@NotNull final String id) {
        final Integer index = this.jobOrder.get(id);
        if (index == null) {
            throw new IllegalStateException("completion for unknown compile job " + id);
        }
        return this.compileJobs.get(index);
    }

    /**
     * Releases waiting dependents after one compile completion became visible to the joiner.
     *
     * @param completed joined compile job
     * @throws IllegalStateException if a dependency is released more than once
     */
    private void releaseDependents(@NotNull final Job.Compile completed) {
        for (final Job.Compile dependent : this.dependents.getOrDefault(completed.id(), List.of())) {
            final int remaining = Objects.requireNonNull(
                    this.remainingDependencies.get(dependent.id()), "dependency count") - 1;
            if (remaining < 0) {
                throw new IllegalStateException("compile dependency released twice: " + dependent.id());
            }
            this.remainingDependencies.put(dependent.id(), remaining);
            if (remaining == 0 && this.states.get(dependent.id()) == State.WAITING) {
                this.ready.add(dependent);
            }
        }
    }

    /**
     * Joins one compile completion and optionally commits successful outputs.
     *
     * @param job compile job
     * @param completion worker completion
     * @param mayCommit whether output commits are allowed
     */
    private void joinCompile(@NotNull final Job.Compile job,
            @NotNull final JobCompletion<CompileTask.Result<I>> completion,
            final boolean mayCommit) {
        switch (completion.kind()) {
            case SUCCEEDED -> this.joinSuccessfulCompile(
                    job,
                    Objects.requireNonNull(completion.value(), "compile result"),
                    completion.duration(),
                    mayCommit);
            case CANCELLED -> this.cancelledReports(job, completion.duration(), completion.diagnostics());
            case INTERNAL_ERROR -> this.joinCompileIce(job, completion);
            case OUT_OF_MEMORY -> this.joinResourceFailure(job, completion, true);
            case STACK_EXHAUSTED -> this.joinResourceFailure(job, completion, false);
            case FATAL -> throw new FatalCompletion(
                    (VirtualMachineError) Objects.requireNonNull(completion.failure(), "fatal failure"));
        }
    }

    /**
     * Joins a task value, commits it when allowed, and emits deterministic events.
     *
     * @param job compile job
     * @param result compile result
     * @param duration worker duration
     * @param mayCommit whether commits are allowed
     */
    private void joinSuccessfulCompile(@NotNull final Job.Compile job,
            @NotNull final CompileTask.Result<I> result,
            @NotNull final Duration duration,
            final boolean mayCommit) {
        if (result.corruption() != null) {
            this.emit(CacheDiagnostics.corruptResult(job.group().getFirst(), result.corruption()));
        }
        this.emitAll(result.diagnostics());
        if (result.unorderedUnit() != null) {
            this.emit(BuildDiagnostics.unorderedInterfaceCollection(
                    result.unorderedUnit(), Objects.requireNonNullElse(result.unorderedField(), "<none>")));
        }
        if (result.verification() != null) {
            this.emit(BuildDiagnostics.cacheVerificationFailed(job.group().getFirst(), result.verification()));
        }
        boolean committed = false;
        boolean commitFailed = false;
        if (mayCommit && !result.failed() && result.verification() == null) {
            final CommitReport commit = this.commit(job.id(), result.outputs());
            this.emitAll(commit.problems());
            commitFailed = !commit.isSuccess();
            committed = commit.isSuccess();
            if (committed && this.settings.packaging() != null) {
                this.committedOutputs.putAll(result.outputs().snapshot());
            }
            if (committed) {
                this.artifactEvents(job.group().getFirst(), result.outputs());
            }
        } else if (mayCommit && !result.failed() && result.verification() != null) {
            final CommitReport commit = this.commit(job.id(), result.outputs());
            this.emitAll(commit.problems());
            commitFailed = !commit.isSuccess();
            committed = commit.isSuccess();
            if (committed && this.settings.packaging() != null) {
                this.committedOutputs.putAll(result.outputs().snapshot());
            }
            if (committed) {
                this.artifactEvents(job.group().getFirst(), result.outputs());
            }
        }
        this.results.put(job.id(), commitFailed ? CompileTask.Result.loadFailed(job) : result);
        if (result.key() != null && this.settings.explainCache()) {
            this.appendJobExplanation(job.id(), result.key());
        }
        for (final UnitId member : job.group()) {
            final CompileTask.MemberResult<I> memberResult = result.members().get(member);
            final UnitStatus status;
            if (!mayCommit) {
                status = UnitStatus.CANCELLED;
            } else if (result.loadFailed() || result.failed() || commitFailed
                    || memberResult == null || memberResult.failed()) {
                status = UnitStatus.FAILED;
            } else if (result.cached()) {
                status = UnitStatus.CACHED;
            } else {
                status = UnitStatus.COMPILED;
            }
            this.addReport(new UnitReport(member, status,
                    status == UnitStatus.COMPILED || status == UnitStatus.FAILED
                            ? result.reasons() : List.of(), duration));
        }
        if (result.putFailure() != null && !this.cachePutWarning) {
            this.cachePutWarning = true;
            this.emit(CacheDiagnostics.unusableCache(
                    this.settings.cacheDisplayPath(), result.putFailure()));
        }
        if (result.failed() || commitFailed || result.verification() != null) {
            this.exit = this.exit.worst(ExitCode.COMPILATION_FAILED);
        }
    }

    /**
     * Joins an unexpected compiler failure.
     *
     * @param job compile job
     * @param completion failure completion
     */
    private void joinCompileIce(@NotNull final Job.Compile job,
            @NotNull final JobCompletion<CompileTask.Result<I>> completion) {
        final int errorsBefore = this.diagnostics.errorCount();
        final Diagnostics collector = completion.diagnostics();
        if (collector != null) {
            this.emitAll(collector.finish());
        }
        final Throwable failure = Objects.requireNonNull(completion.failure(), "compiler failure");
        this.diagnostics.internalError(failure, null);
        for (final UnitId member : job.group()) {
            this.emit(BuildDiagnostics.internalCompilerError(
                    member.toWire(), failure, this.iceNote(member.toWire(), failure)));
            this.addReport(new UnitReport(
                    member, UnitStatus.FAILED, completion.reasons(), completion.duration()));
        }
        if (errorsBefore > 0) {
            this.emit(BuildDiagnostics.internalErrorAfterErrors(errorsBefore));
        }
        this.results.put(job.id(), CompileTask.Result.loadFailed(job));
        this.exit = ExitCode.INTERNAL_ERROR;
    }

    /**
     * Joins heap or stack exhaustion without touching the abandoned collector.
     *
     * @param job compile job
     * @param completion failure completion carrying worker duration and rebuild reasons
     * @param heap whether heap rather than stack was exhausted
     */
    private void joinResourceFailure(@NotNull final Job.Compile job,
            @NotNull final JobCompletion<CompileTask.Result<I>> completion,
            final boolean heap) {
        for (final UnitId member : job.group()) {
            this.emit(heap
                    ? BuildDiagnostics.outOfMemory(member.toWire())
                    : BuildDiagnostics.stackExhausted(member.toWire()));
            this.addReport(new UnitReport(
                    member, UnitStatus.FAILED, completion.reasons(), completion.duration()));
        }
        this.results.put(job.id(), CompileTask.Result.loadFailed(job));
        this.exit = this.exit.worst(ExitCode.ENVIRONMENT);
    }

    /**
     * Adds cancellation reports and joins any safely published private diagnostics.
     *
     * @param job compile job
     * @param duration worker duration
     * @param collector optional private collector
     */
    private void cancelledReports(@NotNull final Job.Compile job,
            @NotNull final Duration duration,
            @Nullable final Diagnostics collector) {
        if (collector != null) {
            this.emitAll(collector.finish());
        }
        for (final UnitId member : job.group()) {
            this.addReport(new UnitReport(member, UnitStatus.CANCELLED, List.of(), duration));
        }
    }

    /**
     * Waits a bounded grace for running jobs, joins arrived diagnostics without committing, and marks the rest
     * cancelled.
     *
     * @param queue compile completion queue
     * @param running number of running jobs
     * @param nextToJoin first not-yet-joined plan index
     */
    private void cancelCompileJobs(@NotNull final BlockingQueue<JobCompletion<CompileTask.Result<I>>> queue,
            final int running,
            final int nextToJoin) {
        this.cancelled = true;
        this.cancelSilently();
        final long grace = BuildSession.graceNanos(this.settings.cancelGrace());
        final long started = System.nanoTime();
        int remaining = running;
        while (remaining > 0 && System.nanoTime() - started < grace) {
            final long left = grace - (System.nanoTime() - started);
            try {
                final JobCompletion<CompileTask.Result<I>> completion = queue.poll(
                        Math.min(TimeUnit.NANOSECONDS.toMillis(Math.max(1L, left)), POLL_MILLIS),
                        TimeUnit.MILLISECONDS);
                if (completion != null) {
                    this.completed.put(completion.subject(), completion);
                    remaining--;
                }
            } catch (final InterruptedException _) {
                this.interrupted = true;
            }
        }
        this.workers.shutdownNow();
        for (int index = nextToJoin; index < this.compileJobs.size(); index++) {
            final Job.Compile job = this.compileJobs.get(index);
            final JobCompletion<CompileTask.Result<I>> completion = this.completed.remove(job.id());
            if (completion == null) {
                for (final UnitId member : job.group()) {
                    this.addReport(new UnitReport(member, UnitStatus.CANCELLED, List.of(), Duration.ZERO));
                }
            } else if (completion.kind() == JobCompletion.Kind.FATAL) {
                throw new FatalCompletion(
                        (VirtualMachineError) Objects.requireNonNull(completion.failure(), "fatal failure"));
            } else {
                this.joinCompile(job, completion, false);
            }
        }
        this.emit(BuildDiagnostics.compilationCancelled());
        this.exit = this.exit.worst(ExitCode.CANCELLED);
    }

    /**
     * Stops undispatched jobs and drains every already-completed job in plan order after saturation.
     *
     * @param nextToJoin first report not yet emitted
     * @return index after the final emitted report
     * @throws IllegalStateException if a job is neither completed, skipped, nor already joined
     */
    private int skipWaiting(final int nextToJoin) {
        for (final Job.Compile job : this.compileJobs) {
            if (this.states.get(job.id()) == State.WAITING) {
                this.states.put(job.id(), State.SKIPPED);
            }
        }
        int index = nextToJoin;
        while (index < this.compileJobs.size()) {
            final Job.Compile job = this.compileJobs.get(index);
            final State state = Objects.requireNonNull(this.states.get(job.id()), "compile state");
            if (state == State.DONE) {
                final JobCompletion<CompileTask.Result<I>> completion = Objects.requireNonNull(
                        this.completed.remove(job.id()), "completed compile job " + job.id());
                this.joinCompile(job, completion, true);
                this.states.put(job.id(), State.JOINED);
            } else if (state == State.SKIPPED) {
                for (final UnitId member : job.group()) {
                    this.addReport(new UnitReport(member, UnitStatus.SKIPPED, List.of(), Duration.ZERO));
                }
                this.states.put(job.id(), State.JOINED);
            } else if (state != State.JOINED) {
                throw new IllegalStateException("saturated compile job has not completed: " + job.id());
            }
            index++;
        }
        this.exit = this.exit.worst(ExitCode.COMPILATION_FAILED);
        return index;
    }

    /**
     * Runs package and external jobs sequentially after successful compile joins.
     */
    private void runNonCompileJobs() {
        if (this.diagnostics.hasErrors()) {
            return;
        }
        for (final Job job : this.planned.plan().jobs()) {
            if (job instanceof Job.Scan || job instanceof Job.Compile) {
                continue;
            }
            if (this.observeCancellation()) {
                this.cancelled = true;
                this.cancelSilently();
                this.workers.shutdownNow();
                this.emit(BuildDiagnostics.compilationCancelled());
                this.exit = this.exit.worst(ExitCode.CANCELLED);
                return;
            }
            this.runNonCompile(job);
            if (this.diagnostics.hasErrors()) {
                return;
            }
        }
    }

    /**
     * Runs and joins one package or external job.
     *
     * @param job non-compile job
     */
    private void runNonCompile(@NotNull final Job job) {
        final BlockingQueue<JobCompletion<NonCompileResult>> queue = new LinkedBlockingQueue<>();
        JobRunner.submit(this.workers, queue, this.cancellation.token(), job.id(), holder -> {
            final Diagnostics collector = Diagnostics.builder().policy(this.jobPolicy).build();
            holder.diagnostics(collector);
            final JobOutputs outputs = new JobOutputs();
            final NonCompileResult result;
            try (SimpleJobContext context = new SimpleJobContext(
                    collector,
                    outputs,
                    this.cancellation.token(),
                    this.settings.options(),
                    this.settings.workingDirectory())) {
                if (job instanceof Job.Package) {
                    final SortedMap<OutputPath, byte[]> packageInputs = copyOutputs(this.committedOutputs);
                    this.settings.packaging().step().run(context, packageInputs);
                    result = NonCompileResult.success(outputs, collector.finish());
                } else {
                    final Job.External external = (Job.External) job;
                    final JobExecutor executor = Objects.requireNonNull(
                            this.settings.executors().get(external.executor()), "planned executor");
                    final JobOutcome outcome = executor.execute(external, context);
                    if (outcome == null) {
                        result = NonCompileResult.failed(
                                outputs, collector.finish(), "the executor returned no outcome");
                    } else if (outcome instanceof JobOutcome.Failed failed
                            && !collector.vouchesFor(failed.proof())) {
                        result = NonCompileResult.failed(
                                outputs,
                                collector.finish(),
                                "the executor reported failure without an error");
                    } else if (outcome instanceof JobOutcome.Failed) {
                        result = NonCompileResult.failed(outputs, collector.finish(), null);
                    } else {
                        result = NonCompileResult.success(outputs, collector.finish());
                    }
                }
            }
            return JobCompletion.succeeded(job.id(), result, collector);
        });
        JobCompletion<NonCompileResult> completion = null;
        while (completion == null) {
            if (this.observeCancellation()) {
                this.cancelled = true;
                this.cancelSilently();
                this.workers.shutdownNow();
                this.emit(BuildDiagnostics.compilationCancelled());
                this.exit = this.exit.worst(ExitCode.CANCELLED);
                return;
            }
            completion = this.poll(queue);
        }
        this.joinNonCompile(job, completion);
    }

    /**
     * Joins one package or external completion.
     *
     * @param job non-compile job
     * @param completion worker completion
     */
    private void joinNonCompile(@NotNull final Job job,
            @NotNull final JobCompletion<NonCompileResult> completion) {
        switch (completion.kind()) {
            case SUCCEEDED -> {
                final NonCompileResult result = Objects.requireNonNull(completion.value(), "job result");
                this.emitAll(result.diagnostics());
                if (result.detail() != null) {
                    this.emit(BuildDiagnostics.jobFailed(job.id(), result.detail()));
                    this.exit = this.exit.worst(ExitCode.COMPILATION_FAILED);
                } else if (!result.failed() && !result.diagnostics().hasErrors()) {
                    final CommitReport commit = this.commit(job.id(), result.outputs());
                    this.emitAll(commit.problems());
                    if (!commit.isSuccess()) {
                        this.exit = this.exit.worst(ExitCode.COMPILATION_FAILED);
                    }
                }
            }
            case INTERNAL_ERROR -> {
                final Diagnostics collector = completion.diagnostics();
                if (collector != null) {
                    this.emitAll(collector.finish());
                }
                final Throwable failure = Objects.requireNonNull(completion.failure(), "job failure");
                this.emit(BuildDiagnostics.jobFailed(job.id(), failureDetail(failure)));
                this.exit = this.exit.worst(ExitCode.COMPILATION_FAILED);
            }
            case OUT_OF_MEMORY -> {
                this.emit(BuildDiagnostics.outOfMemory(job.id()));
                this.exit = this.exit.worst(ExitCode.ENVIRONMENT);
            }
            case STACK_EXHAUSTED -> {
                this.emit(BuildDiagnostics.stackExhausted(job.id()));
                this.exit = this.exit.worst(ExitCode.ENVIRONMENT);
            }
            case CANCELLED -> {
                this.cancelled = true;
                this.emit(BuildDiagnostics.compilationCancelled());
                this.exit = this.exit.worst(ExitCode.CANCELLED);
            }
            case FATAL -> throw new FatalCompletion(
                    (VirtualMachineError) Objects.requireNonNull(completion.failure(), "fatal failure"));
        }
    }

    /**
     * Commits one output buffer through a closed-on-return transaction.
     *
     * @param jobId transaction identity
     * @param outputs output buffer
     * @return commit report
     */
    @NotNull
    private CommitReport commit(@NotNull final String jobId, @NotNull final JobOutputs outputs) {
        try (OutputTarget.Transaction transaction = this.target.begin(jobId)) {
            outputs.replay(transaction);
            return transaction.commit();
        }
    }

    /**
     * Emits artifact events in output-path order after a successful compile commit.
     *
     * @param unit first group member
     * @param outputs committed outputs
     */
    private void artifactEvents(@NotNull final UnitId unit, @NotNull final JobOutputs outputs) {
        final BuildEventWriter events = this.events();
        if (events == null) {
            return;
        }
        try {
            for (final Map.Entry<OutputPath, OutputKind> artifact : outputs.artifacts().entrySet()) {
                events.artifact(artifact.getKey(), unit, artifact.getValue());
            }
        } catch (final UncheckedIOException failure) {
            this.disableEvents(failure);
        }
    }

    /**
     * Adds one unit report and emits its event on the joiner thread.
     *
     * @param report final unit report
     */
    private void addReport(@NotNull final UnitReport report) {
        this.reports.add(report);
        final BuildEventWriter events = this.events();
        if (events == null) {
            return;
        }
        try {
            events.unit(report);
        } catch (final UncheckedIOException failure) {
            this.disableEvents(failure);
        }
    }

    /**
     * Returns the configured event writer while its destination remains usable.
     *
     * @return event writer, or {@code null} after its first I/O failure or when events are disabled
     */
    @Nullable
    private BuildEventWriter events() {
        return this.eventsAvailable ? this.settings.events() : null;
    }

    /**
     * Converts an event destination failure to one root diagnostic and prevents later event attempts.
     *
     * @param failure sticky event-writer failure
     */
    private void disableEvents(@NotNull final UncheckedIOException failure) {
        this.eventsAvailable = false;
        this.diagnostics.internalError(failure, null);
        this.exit = ExitCode.INTERNAL_ERROR;
    }

    /**
     * Emits one session-owned diagnostic and folds its status.
     *
     * @param diagnostic diagnostic
     */
    private void emit(@NotNull final Diagnostic diagnostic) {
        final ErrorReported proof = this.diagnostics.emit(diagnostic);
        this.classify(diagnostic, proof != null);
    }

    /**
     * Emits a finished job list in order and folds every root-policy-mapped status.
     *
     * @param diagnostics finished list
     */
    private void emitAll(@NotNull final DiagnosticList diagnostics) {
        for (final Diagnostic diagnostic : diagnostics) {
            this.emit(diagnostic);
        }
    }

    /**
     * Folds one delivered diagnostic into execution status after root-policy severity mapping.
     *
     * @param diagnostic session-owned diagnostic
     * @param effectiveError whether root delivery accepted an effective error or bug
     */
    private void classify(@NotNull final Diagnostic diagnostic, final boolean effectiveError) {
        if (diagnostic.severity() == Severity.BUG) {
            this.exit = ExitCode.INTERNAL_ERROR;
            return;
        }
        if (!effectiveError) {
            return;
        }
        final String id = diagnostic.code() == null ? "" : diagnostic.code().id();
        if (DriverCodes.UNWRITABLE_OUTPUT.id().equals(id)
                || DriverCodes.OUT_OF_MEMORY.id().equals(id)
                || DriverCodes.STACK_EXHAUSTED.id().equals(id)
                || SourceCodes.CANNOT_READ.id().equals(id)) {
            this.exit = this.exit.worst(ExitCode.ENVIRONMENT);
        } else {
            this.exit = this.exit.worst(ExitCode.COMPILATION_FAILED);
        }
    }

    /**
     * Polls a completion queue while converting caller interruption to cancellation.
     *
     * @param <T> result type
     * @param queue completion queue
     * @return completion or {@code null} after a timeout or interrupt
     */
    @Nullable
    private <T> JobCompletion<T> poll(@NotNull final BlockingQueue<JobCompletion<T>> queue) {
        try {
            return queue.poll(POLL_MILLIS, TimeUnit.MILLISECONDS);
        } catch (final InterruptedException _) {
            this.interrupted = true;
            this.cancelSilently();
            return null;
        }
    }

    /**
     * Observes caller interruption and linked token cancellation.
     *
     * @return whether cancellation is visible
     */
    private boolean observeCancellation() {
        if (Thread.interrupted()) {
            this.interrupted = true;
            this.cancelSilently();
        }
        return this.cancellation.isCancelled();
    }

    /**
     * Cancels the linked build source without allowing listener failures to break cleanup.
     */
    private void cancelSilently() {
        try {
            this.cancellation.cancel();
        } catch (final RuntimeException | Error _) {
            // Cleanup and bounded return take precedence over cancellation-listener failures.
        }
    }

    /**
     * Returns a report note for one internal failure.
     *
     * @param subject unit identity
     * @param failure unexpected failure
     * @return note or {@code null}
     */
    @Nullable
    private String iceNote(@NotNull final String subject, @NotNull final Throwable failure) {
        final IceReporter reporter = this.settings.iceReporter();
        if (reporter == null) {
            return null;
        }
        try {
            final Path path = reporter.report(subject, failure);
            return path == null
                    ? "an internal error report could not be written"
                    : "the report was written to " + path;
        } catch (final Exception reportFailure) {
            return "an internal error report could not be written: "
                    + reportFailure.getClass().getSimpleName();
        }
    }

    /**
     * Appends options and key-material explanation blocks once.
     */
    private void appendExplanationHeader() {
        this.explanation.append("cache options ").append(this.keys.optionsDigest().toHex()).append('\n');
        for (final String line : this.keys.optionsDescription()) {
            this.explanation.append("  ").append(line).append('\n');
        }
        this.explanation.append("cache key-material ")
                .append(this.settings.salt().material().toHex()).append('\n');
        for (final String line : this.settings.salt().materialDescription()) {
            this.explanation.append("  ").append(line).append('\n');
        }
    }

    /**
     * Appends one compile-key explanation block.
     *
     * @param jobId compile job id
     * @param key key and descriptions
     */
    private void appendJobExplanation(@NotNull final String jobId,
            @NotNull final ActionKeys.CompileKey key) {
        this.explanation.append("cache key ").append(jobId).append(' ')
                .append(key.key().digest().toHex()).append('\n');
        for (final String line : key.description()) {
            this.explanation.append("  ").append(line).append('\n');
        }
    }

    /**
     * Copies package inputs and every byte array.
     *
     * @param source committed compile output map
     * @return immutable sorted map
     */
    @NotNull
    private static SortedMap<OutputPath, byte[]> copyOutputs(@NotNull final SortedMap<OutputPath, byte[]> source) {
        final SortedMap<OutputPath, byte[]> copy = new TreeMap<>();
        for (final Map.Entry<OutputPath, byte[]> entry : source.entrySet()) {
            copy.put(entry.getKey(), entry.getValue().clone());
        }
        return Collections.unmodifiableSortedMap(copy);
    }

    /**
     * Formats one thrown job failure.
     *
     * <p>An I/O failure, which a package or external step may declare, keeps the path-free reason of
     * {@link IoReasons#of(Throwable)}. Any other failure is unexpected and is named by its class only, because its
     * message may carry data of the program being compiled.
     *
     * @param failure failure
     * @return I/O reason or class name
     */
    @NotNull
    private static String failureDetail(@NotNull final Throwable failure) {
        if (failure instanceof IOException) {
            return IoReasons.of(failure);
        }
        return failure.getClass().getName();
    }

    /**
     * Describes the joiner's compile lifecycle state.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private enum State {
        /**
         * Waiting for dependencies and capacity.
         */
        WAITING,
        /**
         * Running on a worker.
         */
        RUNNING,
        /**
         * Completion received but not necessarily joined.
         */
        DONE,
        /**
         * Observable state joined.
         */
        JOINED,
        /**
         * Never dispatched due to saturation.
         */
        SKIPPED
    }

    /**
     * Carries one package or external result.
     *
     * @param outputs job outputs
     * @param diagnostics finished diagnostics
     * @param failed whether a vouched error ended the job
     * @param detail AN0859 detail or {@code null}
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record NonCompileResult(@NotNull JobOutputs outputs,
            @NotNull DiagnosticList diagnostics,
            boolean failed,
            @Nullable String detail) {

        /**
         * Validates result components.
         *
         * @throws NullPointerException if a required component is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        private NonCompileResult {
            Objects.requireNonNull(outputs, "outputs");
            Objects.requireNonNull(diagnostics, "diagnostics");
        }

        /**
         * Creates success.
         *
         * @param outputs outputs
         * @param diagnostics diagnostics
         * @return result
         */
        @NotNull
        static NonCompileResult success(@NotNull final JobOutputs outputs,
                @NotNull final DiagnosticList diagnostics) {
            return new NonCompileResult(outputs, diagnostics, false, null);
        }

        /**
         * Creates failure.
         *
         * @param outputs outputs
         * @param diagnostics diagnostics
         * @param detail optional AN0859 detail
         * @return result
         */
        @NotNull
        static NonCompileResult failed(@NotNull final JobOutputs outputs,
                @NotNull final DiagnosticList diagnostics,
                @Nullable final String detail) {
            return new NonCompileResult(outputs, diagnostics, true, detail);
        }
    }

    /**
     * Transfers a fatal virtual-machine error through local control flow.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class FatalCompletion extends RuntimeException {

        /**
         * Serialization version.
         */
        private static final long serialVersionUID = 1L;

        /**
         * Fatal VM failure.
         */
        @NotNull
        private final VirtualMachineError failure;

        /**
         * Stores a fatal VM failure without another stack trace.
         *
         * @param failure fatal failure
         * @throws NullPointerException if {@code failure} is {@code null}
         */
        FatalCompletion(@NotNull final VirtualMachineError failure) {
            super(null, null, false, false);
            this.failure = Objects.requireNonNull(failure, "failure");
        }

        /**
         * Returns the fatal VM failure.
         *
         * @return retained failure
         */
        @NotNull
        VirtualMachineError failure() {
            return this.failure;
        }
    }
}
