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
import de.splatgames.aether.nodes.control.CancelledException;
import de.splatgames.aether.nodes.diagnostic.Diagnostic;
import de.splatgames.aether.nodes.diagnostic.DiagnosticList;
import de.splatgames.aether.nodes.diagnostic.Severity;
import de.splatgames.aether.nodes.diagnostic.report.DiagnosticPolicy;
import de.splatgames.aether.nodes.diagnostic.report.Diagnostics;
import de.splatgames.aether.nodes.driver.ExitCode;
import de.splatgames.aether.nodes.driver.build.BuildPlan;
import de.splatgames.aether.nodes.driver.build.Job;
import de.splatgames.aether.nodes.driver.cache.Digest;
import de.splatgames.aether.nodes.driver.input.ScanResult;
import de.splatgames.aether.nodes.driver.input.ScannedUnit;
import de.splatgames.aether.nodes.driver.input.SourceRoot;
import de.splatgames.aether.nodes.driver.input.UnitId;
import de.splatgames.aether.nodes.source.ResourceId;
import de.splatgames.aether.nodes.source.SourceId;
import de.splatgames.aether.nodes.source.SourceLimitException;
import de.splatgames.aether.nodes.source.SourceMap;
import de.splatgames.aether.nodes.source.SourceUnit;
import de.splatgames.aether.nodes.source.load.LoadProblem;
import de.splatgames.aether.nodes.source.load.LoadResult;
import de.splatgames.aether.nodes.source.resource.SourceReports;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.io.File;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.PriorityQueue;
import java.util.Set;
import java.util.SortedSet;
import java.util.TreeSet;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;

/**
 * Loads, scans, groups, and deterministically orders all units of one build.
 *
 * <p>Parallel work publishes through completion queues. Source-map registration and diagnostic delivery remain on the
 * joiner in scan order, while the condensation graph is ordered independently by each component's smallest unit id.
 *
 * @param <I> language-specific interface type
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class Planner<I> {

    /**
     * Poll interval that keeps caller interruption observable.
     */
    private static final long POLL_MILLIS = 50L;

    /**
     * Session settings.
     */
    @NotNull
    private final BuildSettings<I> settings;

    /**
     * Worker pool owned by the session.
     */
    @NotNull
    private final ExecutorService workers;

    /**
     * Opaque session identity embedded in the result.
     */
    @NotNull
    private final Object owner;

    /**
     * Creates one planner for a session call.
     *
     * @param settings session settings
     * @param workers lazily created worker pool
     * @param owner session identity
     * @throws NullPointerException if an argument is {@code null}
     */
    Planner(@NotNull final BuildSettings<I> settings,
            @NotNull final ExecutorService workers,
            @NotNull final Object owner) {
        this.settings = Objects.requireNonNull(settings, "settings");
        this.workers = Objects.requireNonNull(workers, "workers");
        this.owner = Objects.requireNonNull(owner, "owner");
    }

    /**
     * Produces a complete or cancelled plan without throwing for load or scanner failures.
     *
     * @param scan deterministic input scan
     * @param sources build source map
     * @param diagnostics joiner-owned root collector
     * @param cancellation caller cancellation token
     * @return complete planning result
     * @throws NullPointerException if an argument is {@code null}
     * @throws IllegalStateException if scanned unit identities are duplicated
     */
    @NotNull
    PlannedBuild plan(@NotNull final ScanResult scan,
            @NotNull final SourceMap sources,
            @NotNull final Diagnostics diagnostics,
            @NotNull final Cancellation cancellation) {
        Objects.requireNonNull(scan, "scan");
        Objects.requireNonNull(sources, "sources");
        Objects.requireNonNull(diagnostics, "diagnostics");
        Objects.requireNonNull(cancellation, "cancellation");
        final List<LoadedUnit> units = new ArrayList<>(scan.units().size());
        final Map<UnitId, Integer> index = new LinkedHashMap<>();
        for (final ScannedUnit scanned : scan.units()) {
            final int position = units.size();
            final LoadedUnit unit = new LoadedUnit(scanned);
            if (index.put(unit.id(), position) != null) {
                throw new IllegalStateException("duplicate scanned unit " + unit.id());
            }
            units.add(unit);
        }

        ExitCode exit = ExitCode.SUCCESS;
        try {
            final JobCompletion<LoadWork>[] loads = this.loadAll(scan.units(), index, cancellation);
            for (int position = 0; position < loads.length; position++) {
                cancellation.checkCancelled();
                final JobCompletion<LoadWork> completion = loads[position];
                final LoadedUnit unit = units.get(position);
                switch (completion.kind()) {
                    case SUCCEEDED -> {
                        final LoadWork work = Objects.requireNonNull(completion.value(), "load completion");
                        switch (work.result()) {
                            case LoadResult.Failed failed -> {
                                SourceReports.loadFailed(diagnostics, failed.problem(), null);
                                exit = exit.worst(failed.problem().kind() == LoadProblem.Kind.IO
                                        ? ExitCode.ENVIRONMENT : ExitCode.COMPILATION_FAILED);
                            }
                            case LoadResult.Loaded loaded -> {
                                if (SourceReports.loaded(diagnostics, loaded, null) != null) {
                                    exit = exit.worst(ExitCode.COMPILATION_FAILED);
                                }
                                try {
                                    final Path path = unit.scanned().path().toAbsolutePath().normalize();
                                    final SourceUnit source = sources.addRoot(loaded.text(), ResourceId.file(path));
                                    unit.loaded(source, Objects.requireNonNull(work.digest(), "text digest"));
                                } catch (final SourceLimitException failure) {
                                    SourceReports.limitExceeded(diagnostics, failure);
                                    exit = exit.worst(ExitCode.COMPILATION_FAILED);
                                }
                            }
                        }
                    }
                    case CANCELLED -> throw CancelledException.shared();
                    case INTERNAL_ERROR -> {
                        final Throwable failure = Objects.requireNonNull(completion.failure(), "load failure");
                        diagnostics.internalError(failure, null);
                        diagnostics.emit(BuildDiagnostics.internalCompilerError(
                                unit.id().toWire(), failure, this.iceNote(unit.id().toWire(), failure)));
                        exit = ExitCode.INTERNAL_ERROR;
                    }
                    case OUT_OF_MEMORY -> {
                        diagnostics.emit(BuildDiagnostics.outOfMemory(unit.id().toWire()));
                        exit = exit.worst(ExitCode.ENVIRONMENT);
                    }
                    case STACK_EXHAUSTED -> {
                        diagnostics.emit(BuildDiagnostics.stackExhausted(unit.id().toWire()));
                        exit = exit.worst(ExitCode.ENVIRONMENT);
                    }
                    case FATAL -> throw (VirtualMachineError) Objects.requireNonNull(
                            completion.failure(), "fatal failure");
                }
            }

            if (this.settings.scanner() != null) {
                exit = exit.worst(this.scanAll(units, index, scan.roots(), diagnostics, cancellation));
            }
            cancellation.checkCancelled();
            final PlannedJobs jobs = this.buildJobs(units, index, diagnostics, cancellation);
            if (jobs.internalError()) {
                exit = exit.worst(ExitCode.INTERNAL_ERROR);
            }
            return new PlannedBuild(this.owner, jobs.plan(), false, exit, units, scan.roots(), sources);
        } catch (final CancelledException _) {
            diagnostics.emit(BuildDiagnostics.compilationCancelled());
            return new PlannedBuild(
                    this.owner,
                    new BuildPlan(List.of()),
                    true,
                    exit.worst(ExitCode.CANCELLED),
                    units,
                    scan.roots(),
                    sources);
        } catch (final PlanningInterrupted _) {
            Thread.currentThread().interrupt();
            diagnostics.emit(BuildDiagnostics.compilationCancelled());
            return new PlannedBuild(
                    this.owner,
                    new BuildPlan(List.of()),
                    true,
                    exit.worst(ExitCode.CANCELLED),
                    units,
                    scan.roots(),
                    sources);
        }
    }

    /**
     * Loads and hashes every scanned unit on the worker pool.
     *
     * @param units scan records
     * @param positions immutable unit indexes by id
     * @param cancellation cancellation token
     * @return results indexed by scan order
     */
    private JobCompletion<LoadWork> @NotNull [] loadAll(@NotNull final List<ScannedUnit> units,
            @NotNull final Map<UnitId, Integer> positions,
            @NotNull final Cancellation cancellation) {
        final BlockingQueue<JobCompletion<LoadWork>> queue = new LinkedBlockingQueue<>();
        for (int index = 0; index < units.size(); index++) {
            final int position = index;
            final ScannedUnit unit = units.get(position);
            JobRunner.submit(this.workers, queue, cancellation, unit.id().toWire(), holder -> {
                cancellation.checkCancelled();
                final Path path = unit.path().toAbsolutePath().normalize();
                final LoadResult result = this.settings.loader().load(path, this.displayName(path));
                final DigestOrNull digest = switch (result) {
                    case LoadResult.Loaded loaded -> new DigestOrNull(TextDigest.of(loaded.text(), cancellation));
                    case LoadResult.Failed _ -> new DigestOrNull(null);
                };
                return JobCompletion.succeeded(
                        unit.id().toWire(),
                        new LoadWork(position, result, digest.value()),
                        null);
            });
        }
        final JobCompletion<LoadWork>[] results = loadCompletionArray(units.size());
        for (int completed = 0; completed < units.size(); completed++) {
            final JobCompletion<LoadWork> completion = take(queue, cancellation);
            final LoadWork value = completion.value();
            final int position;
            if (value == null) {
                position = completionIndex(positions, completion.subject());
            } else {
                position = value.index();
            }
            results[position] = completion;
        }
        return results;
    }

    /**
     * Runs dependency scanners and joins diagnostics in scan order.
     *
     * @param units loaded unit state
     * @param positions planned unit indexes by id
     * @param roots roots in declaration order
     * @param diagnostics root collector
     * @param cancellation cancellation token
     * @return worst scanner status
     */
    @NotNull
    private ExitCode scanAll(@NotNull final List<LoadedUnit> units,
            @NotNull final Map<UnitId, Integer> positions,
            @NotNull final List<SourceRoot> roots,
            @NotNull final Diagnostics diagnostics,
            @NotNull final Cancellation cancellation) {
        final Set<UnitId> planned = positions.keySet();
        final Map<SourceId, UnitId> sourceUnits = new LinkedHashMap<>();
        for (final LoadedUnit unit : units) {
            if (unit.source() != null) {
                sourceUnits.put(unit.source().id(), unit.id());
            }
        }
        final DefaultUnitResolver resolver = new DefaultUnitResolver(planned, roots, sourceUnits);
        final BlockingQueue<JobCompletion<ScanWork>> queue = new LinkedBlockingQueue<>();
        int submitted = 0;
        for (int index = 0; index < units.size(); index++) {
            final int position = index;
            final LoadedUnit unit = units.get(position);
            if (unit.source() == null) {
                continue;
            }
            submitted++;
            JobRunner.submit(this.workers, queue, cancellation, unit.id().toWire(), holder -> {
                cancellation.checkCancelled();
                final DiagnosticPolicy policy = diagnostics.policy().toBuilder()
                        .errorLimit(0)
                        .warningLimit(0)
                        .build();
                final Diagnostics collector = Diagnostics.builder().policy(policy).build();
                holder.diagnostics(collector);
                final SortedSet<UnitId> returned = this.settings.scanner().dependencies(
                        unit.source(), resolver, collector);
                if (returned == null) {
                    throw new NullPointerException("unit scanner returned null for " + unit.id());
                }
                final SortedSet<UnitId> filtered = new TreeSet<>();
                for (final UnitId dependency : returned) {
                    final UnitId candidate = Objects.requireNonNull(dependency, "scanner dependency");
                    if (!candidate.equals(unit.id()) && planned.contains(candidate)) {
                        filtered.add(candidate);
                    }
                }
                final DiagnosticList list = collector.finish();
                return JobCompletion.succeeded(
                        unit.id().toWire(), new ScanWork(position, filtered, list), null);
            });
        }

        final JobCompletion<ScanWork>[] completions = completionArray(units.size());
        for (int completed = 0; completed < submitted; completed++) {
            final JobCompletion<ScanWork> completion = take(queue, cancellation);
            final ScanWork value = completion.value();
            if (value != null) {
                completions[value.index()] = completion;
            } else {
                completions[completionIndex(positions, completion.subject())] = completion;
            }
        }

        ExitCode exit = ExitCode.SUCCESS;
        for (int index = 0; index < completions.length; index++) {
            final JobCompletion<ScanWork> completion = completions[index];
            if (completion == null) {
                continue;
            }
            final LoadedUnit unit = units.get(index);
            switch (completion.kind()) {
                case SUCCEEDED -> {
                    final ScanWork work = Objects.requireNonNull(completion.value(), "scan completion");
                    unit.dependencies(work.dependencies());
                    diagnostics.emitAll(work.diagnostics());
                    exit = exit.worst(classify(work.diagnostics()));
                }
                case CANCELLED -> throw CancelledException.shared();
                case INTERNAL_ERROR -> {
                    final DiagnosticList list = finish(completion.diagnostics());
                    diagnostics.emitAll(list);
                    final Throwable failure = Objects.requireNonNull(completion.failure(), "scanner failure");
                    diagnostics.internalError(failure, null);
                    diagnostics.emit(BuildDiagnostics.internalCompilerError(
                            unit.id().toWire(), failure, this.iceNote(unit.id().toWire(), failure)));
                    exit = ExitCode.INTERNAL_ERROR;
                }
                case OUT_OF_MEMORY -> {
                    diagnostics.emit(BuildDiagnostics.outOfMemory(unit.id().toWire()));
                    exit = exit.worst(ExitCode.ENVIRONMENT);
                }
                case STACK_EXHAUSTED -> {
                    diagnostics.emit(BuildDiagnostics.stackExhausted(unit.id().toWire()));
                    exit = exit.worst(ExitCode.ENVIRONMENT);
                }
                case FATAL -> throw (VirtualMachineError) Objects.requireNonNull(
                        completion.failure(), "fatal failure");
            }
        }
        return exit;
    }

    /**
     * Builds scan, compile, package, and external jobs in validated topological order.
     *
     * @param units loaded units
     * @param unitIndex dense scan-order index
     * @param diagnostics root collector
     * @param cancellation cancellation token
     * @return complete validated plan and whether configuration diagnostics contain an internal error
     * @throws IllegalStateException if the condensed graph is cyclic
     */
    @NotNull
    private PlannedJobs buildJobs(@NotNull final List<LoadedUnit> units,
            @NotNull final Map<UnitId, Integer> unitIndex,
            @NotNull final Diagnostics diagnostics,
            @NotNull final Cancellation cancellation) {
        final List<int[]> edges = new ArrayList<>(units.size());
        for (final LoadedUnit unit : units) {
            final int[] outgoing = new int[unit.dependencies().size()];
            int position = 0;
            for (final UnitId dependency : unit.dependencies()) {
                outgoing[position++] = Objects.requireNonNull(unitIndex.get(dependency), "dependency index");
            }
            edges.add(outgoing);
        }
        final List<int[]> raw = StronglyConnected.find(edges, cancellation);
        final List<Component> components = new ArrayList<>(raw.size());
        final int[] componentOf = new int[units.size()];
        for (int componentIndex = 0; componentIndex < raw.size(); componentIndex++) {
            final int[] members = raw.get(componentIndex);
            final List<UnitId> group = new ArrayList<>(members.length);
            for (final int member : members) {
                group.add(units.get(member).id());
                componentOf[member] = componentIndex;
            }
            group.sort(Comparator.naturalOrder());
            components.add(new Component(componentIndex, group));
        }
        final List<Set<Integer>> dependencies = new ArrayList<>(components.size());
        final List<Set<Integer>> dependents = new ArrayList<>(components.size());
        for (int index = 0; index < components.size(); index++) {
            dependencies.add(new HashSet<>());
            dependents.add(new HashSet<>());
        }
        for (int node = 0; node < edges.size(); node++) {
            final int from = componentOf[node];
            for (final int target : edges.get(node)) {
                final int dependency = componentOf[target];
                if (from != dependency && dependencies.get(from).add(dependency)) {
                    dependents.get(dependency).add(from);
                }
            }
        }
        final int[] remaining = new int[components.size()];
        final PriorityQueue<Component> ready = new PriorityQueue<>(Comparator.comparing(Component::first));
        for (final Component component : components) {
            remaining[component.index()] = dependencies.get(component.index()).size();
            if (remaining[component.index()] == 0) {
                ready.add(component);
            }
        }
        final List<Job> jobs = new ArrayList<>();
        for (final LoadedUnit unit : units) {
            jobs.add(new Job.Scan("scan:" + unit.id().toWire(), unit.id(), List.of()));
        }
        final String[] compileIds = new String[components.size()];
        final List<String> allCompileIds = new ArrayList<>(components.size());
        int emitted = 0;
        while (!ready.isEmpty()) {
            cancellation.checkCancelled();
            final Component component = ready.remove();
            final String id = "compile:" + component.first().toWire();
            final List<String> jobDependencies = new ArrayList<>();
            for (final int dependency : dependencies.get(component.index())) {
                jobDependencies.add(Objects.requireNonNull(compileIds[dependency], "compile dependency"));
            }
            jobDependencies.sort(String::compareTo);
            jobs.add(new Job.Compile(id, component.members(), jobDependencies));
            compileIds[component.index()] = id;
            allCompileIds.add(id);
            emitted++;
            for (final int dependent : dependents.get(component.index())) {
                remaining[dependent]--;
                if (remaining[dependent] == 0) {
                    ready.add(components.get(dependent));
                }
            }
        }
        if (emitted != components.size()) {
            throw new IllegalStateException("component condensation contains a cycle");
        }
        allCompileIds.sort(String::compareTo);
        String packageId = null;
        if (this.settings.packaging() != null) {
            packageId = "package:" + this.settings.packaging().format();
            jobs.add(new Job.Package(packageId, this.settings.packaging().format(), allCompileIds));
        }
        boolean internalError = false;
        for (int index = 0; index < this.settings.external().size(); index++) {
            final ExternalJobRequest request = this.settings.external().get(index);
            final String id = "external:" + request.executor() + ':' + index;
            if (!this.settings.executors().containsKey(request.executor())) {
                diagnostics.emit(BuildDiagnostics.unknownJobExecutor(id, request.executor()));
                internalError = true;
                continue;
            }
            final List<String> jobDependencies = new ArrayList<>(allCompileIds);
            if (packageId != null) {
                jobDependencies.add(packageId);
                jobDependencies.sort(String::compareTo);
            }
            jobs.add(new Job.External(id, request.executor(), request.payload(), jobDependencies));
        }
        return new PlannedJobs(new BuildPlan(jobs), internalError);
    }

    /**
     * Converts one source path to a stable display name relative to the working directory when possible.
     *
     * @param path absolute normalized source path
     * @return portable relative or platform absolute display text
     */
    @NotNull
    private String displayName(@NotNull final Path path) {
        if (path.startsWith(this.settings.workingDirectory())) {
            return this.settings.workingDirectory().relativize(path).toString()
                    .replace(File.separatorChar, '/');
        }
        return path.toString();
    }

    /**
     * Waits for one completion while observing token cancellation and caller interruption.
     *
     * @param <T> task value type
     * @param queue completion queue
     * @param cancellation cancellation token
     * @return next completion
     */
    @NotNull
    private static <T> JobCompletion<T> take(@NotNull final BlockingQueue<JobCompletion<T>> queue,
            @NotNull final Cancellation cancellation) {
        while (true) {
            cancellation.checkCancelled();
            try {
                final JobCompletion<T> completion = queue.poll(POLL_MILLIS, TimeUnit.MILLISECONDS);
                if (completion != null) {
                    return completion;
                }
            } catch (final InterruptedException _) {
                throw PlanningInterrupted.INSTANCE;
            }
        }
    }

    /**
     * Finishes a worker collector after failure publication.
     *
     * @param diagnostics optional collector
     * @return finished diagnostics or an empty list
     */
    @NotNull
    private static DiagnosticList finish(@Nullable final Diagnostics diagnostics) {
        return diagnostics == null ? DiagnosticList.empty() : diagnostics.finish();
    }

    /**
     * Classifies a finished job list for exit-code folding.
     *
     * @param diagnostics finished list
     * @return internal, compilation-failed, or success
     */
    @NotNull
    private static ExitCode classify(@NotNull final DiagnosticList diagnostics) {
        boolean errors = false;
        for (final Diagnostic diagnostic : diagnostics) {
            if (diagnostic.severity() == Severity.BUG) {
                return ExitCode.INTERNAL_ERROR;
            }
            errors |= diagnostic.severity().isError();
        }
        return errors ? ExitCode.COMPILATION_FAILED : ExitCode.SUCCESS;
    }

    /**
     * Returns a report note for one internal failure without propagating reporter failures.
     *
     * @param subject unit or job identity
     * @param failure unexpected failure
     * @return note text, or {@code null} when no reporter is configured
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
     * Returns the scan-order index carried by a task subject without rescanning all units.
     *
     * @param positions immutable unit indexes by id
     * @param subject unit wire id supplied to the worker
     * @return matching scan-order index
     * @throws NullPointerException if {@code positions} or {@code subject} is {@code null}
     * @throws IllegalStateException if the completion names no scanned unit
     */
    private static int completionIndex(@NotNull final Map<UnitId, Integer> positions,
            @NotNull final String subject) {
        final UnitId unit = UnitId.parse(Objects.requireNonNull(subject, "subject"));
        final Integer index = positions.get(unit);
        if (index == null) {
            throw new IllegalStateException("completion for unknown unit " + subject);
        }
        return index;
    }

    /**
     * Allocates a load-completion array behind one localized unchecked cast.
     *
     * @param size array length
     * @return empty completion array
     */
    @SuppressWarnings("unchecked")
    private static JobCompletion<LoadWork> @NotNull [] loadCompletionArray(final int size) {
        return (JobCompletion<LoadWork>[]) new JobCompletion<?>[size];
    }

    /**
     * Allocates a scan-completion array behind one localized unchecked cast.
     *
     * @param size array length
     * @return empty completion array
     */
    @SuppressWarnings("unchecked")
    private static JobCompletion<ScanWork> @NotNull [] completionArray(final int size) {
        return (JobCompletion<ScanWork>[]) new JobCompletion<?>[size];
    }

    /**
     * Carries one load result and its optional text digest.
     *
     * @param index scan-order index
     * @param result loader result
     * @param digest text digest on success, otherwise {@code null}
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record LoadWork(int index, @NotNull LoadResult result, @Nullable Digest digest) {

        /**
         * Validates the loader result.
         *
         * @throws NullPointerException if {@code result} is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        private LoadWork {
            Objects.requireNonNull(result, "result");
        }
    }

    /**
     * Allows a switch expression to retain a nullable digest without unsafe casts.
     *
     * @param value digest or {@code null}
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record DigestOrNull(@Nullable Digest value) {
    }

    /**
     * Carries one successful scanner result and its finished diagnostics.
     *
     * @param index scan-order index
     * @param dependencies filtered dependencies
     * @param diagnostics finished private collector list
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record ScanWork(int index,
            @NotNull SortedSet<UnitId> dependencies,
            @NotNull DiagnosticList diagnostics) {

        /**
         * Snapshots dependencies and validates diagnostics.
         *
         * @throws NullPointerException if a component is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        private ScanWork {
            dependencies = java.util.Collections.unmodifiableSortedSet(
                    new TreeSet<>(Objects.requireNonNull(dependencies, "dependencies")));
            Objects.requireNonNull(diagnostics, "diagnostics");
        }
    }

    /**
     * Carries a validated plan and its configuration-failure classification.
     *
     * @param plan immutable build plan
     * @param internalError whether plan construction reported an internal configuration error
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record PlannedJobs(@NotNull BuildPlan plan, boolean internalError) {

        /**
         * Validates the plan.
         *
         * @throws NullPointerException if {@code plan} is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        private PlannedJobs {
            Objects.requireNonNull(plan, "plan");
        }
    }

    /**
     * Holds one sorted component and its dense internal index.
     *
     * @param index dense component index
     * @param members members in natural unit-id order
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record Component(int index, @NotNull List<UnitId> members) {

        /**
         * Snapshots a non-empty group.
         *
         * @throws NullPointerException if {@code members} or an element is {@code null}
         * @throws IllegalArgumentException if {@code members} is empty
         */
        @SuppressWarnings("RequireJavadocComplete")
        private Component {
            members = List.copyOf(Objects.requireNonNull(members, "members"));
            if (members.isEmpty()) {
                throw new IllegalArgumentException("component must not be empty");
            }
        }

        /**
         * Returns the smallest member used for deterministic ready-queue order.
         *
         * @return first sorted member
         */
        @NotNull
        UnitId first() {
            return this.members.getFirst();
        }
    }

    /**
     * Signals caller interruption without manufacturing a cancellation token proof.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class PlanningInterrupted extends RuntimeException {

        /**
         * Shared stackless control-flow value.
         */
        @NotNull
        private static final PlanningInterrupted INSTANCE = new PlanningInterrupted();

        /**
         * Serialization version for the internal control-flow exception.
         */
        private static final long serialVersionUID = 1L;

        /**
         * Creates the shared stackless value.
         */
        private PlanningInterrupted() {
            super(null, null, false, false);
        }
    }
}
