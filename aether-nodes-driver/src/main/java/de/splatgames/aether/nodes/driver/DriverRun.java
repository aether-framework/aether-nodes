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

import de.splatgames.aether.nodes.control.CancelledException;
import de.splatgames.aether.nodes.diagnostic.Diagnostic;
import de.splatgames.aether.nodes.diagnostic.DiagnosticList;
import de.splatgames.aether.nodes.diagnostic.Severity;
import de.splatgames.aether.nodes.diagnostic.render.HumanRenderer;
import de.splatgames.aether.nodes.diagnostic.report.DiagnosticPolicy;
import de.splatgames.aether.nodes.diagnostic.report.Diagnostics;
import de.splatgames.aether.nodes.driver.build.BuildPlan;
import de.splatgames.aether.nodes.driver.build.BuildReport;
import de.splatgames.aether.nodes.driver.build.JobExecutor;
import de.splatgames.aether.nodes.driver.build.internal.BuildDiagnostics;
import de.splatgames.aether.nodes.driver.build.internal.BuildSession;
import de.splatgames.aether.nodes.driver.build.internal.BuildSettings;
import de.splatgames.aether.nodes.driver.build.internal.ExecutionResult;
import de.splatgames.aether.nodes.driver.build.internal.ExternalJobRequest;
import de.splatgames.aether.nodes.driver.build.internal.KeySalt;
import de.splatgames.aether.nodes.driver.build.internal.PlannedBuild;
import de.splatgames.aether.nodes.driver.cache.ActionKey;
import de.splatgames.aether.nodes.driver.cache.BuildCache;
import de.splatgames.aether.nodes.driver.cache.BuildCacheFactory;
import de.splatgames.aether.nodes.driver.cache.CachePolicy;
import de.splatgames.aether.nodes.driver.cache.CacheStats;
import de.splatgames.aether.nodes.driver.cache.KeyContributor;
import de.splatgames.aether.nodes.driver.cache.KeyWriter;
import de.splatgames.aether.nodes.driver.cli.ArgumentFileExpander;
import de.splatgames.aether.nodes.driver.cli.ExpandedArguments;
import de.splatgames.aether.nodes.driver.cli.OptionKey;
import de.splatgames.aether.nodes.driver.cli.ParseOutcome;
import de.splatgames.aether.nodes.driver.cli.ParsedOptions;
import de.splatgames.aether.nodes.driver.cli.StandardOptions;
import de.splatgames.aether.nodes.driver.input.InputScanner;
import de.splatgames.aether.nodes.driver.input.ScanResult;
import de.splatgames.aether.nodes.driver.input.ScannedUnit;
import de.splatgames.aether.nodes.driver.input.SourceRoot;
import de.splatgames.aether.nodes.driver.internal.CacheDiagnostics;
import de.splatgames.aether.nodes.driver.internal.IoReasons;
import de.splatgames.aether.nodes.driver.output.CleanupReport;
import de.splatgames.aether.nodes.driver.output.OutputTarget;
import de.splatgames.aether.nodes.driver.report.ExplainCommand;
import de.splatgames.aether.nodes.source.SourceMap;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.io.IOException;
import java.nio.file.InvalidPathException;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Duration;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * Executes one run-local expansion, reporting, scanning, planning and optional execution pipeline.
 *
 * <p>The instance is confined to the thread that called the public facade. Build workers see only immutable settings
 * and their engine-owned state. Every failure path converges on one epilogue unless a fatal virtual-machine error is
 * rethrown.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class DriverRun {

    /**
     * Distinguishes full execution from planning-only facade calls.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    enum Mode {
        /**
         * Runs planning, compilation, packaging and output finishing.
         */
        RUN,
        /**
         * Stops after planning without opening a cache or output target.
         */
        PLAN
    }

    /**
     * Stores immutable driver configuration.
     */
    @NotNull
    private final ConfiguredDriver config;

    /**
     * Stores immutable invocation inputs.
     */
    @NotNull
    private final DriverInvocation invocation;

    /**
     * Stores whether execution is enabled.
     */
    @NotNull
    private final Mode mode;

    /**
     * Stores the optional watch session that surrounds executed builds.
     */
    @Nullable
    private final WatchSession watch;

    /**
     * Stores the monotonic start point for elapsed reporting.
     */
    private final long started;

    /**
     * Stores one run-local source lineage.
     */
    @NotNull
    private final SourceMap sources = SourceMap.create();

    /**
     * Stores run-local internal-error report state.
     */
    @NotNull
    private final IceReports ice;

    /**
     * Stores requested standard output through a sticky never-throwing writer.
     */
    @NotNull
    private final DestinationWriter stdout;

    /**
     * Stores reached phase durations in user-visible order.
     */
    @NotNull
    private final LinkedHashMap<String, Duration> timings = new LinkedHashMap<>();

    /**
     * Stores the worst status observed so far.
     */
    @NotNull
    private ExitCode exit = ExitCode.SUCCESS;

    /**
     * Names the operation guarded by the current failure boundary.
     */
    @NotNull
    private String phase = "argument expansion";

    /**
     * Stores current parsed options, initialized to declaration defaults for early failures.
     */
    @NotNull
    private ParsedOptions options;

    /**
     * Stores parse dispatch state once expansion and parsing complete.
     */
    @Nullable
    private ParseOutcome outcome;

    /**
     * Stores lint-option diagnostics computed before collector creation.
     */
    @NotNull
    private List<Diagnostic> lintDiagnostics = List.of();

    /**
     * Stores the open diagnostic destination after parsing.
     */
    @Nullable
    private DiagnosticOutput output;

    /**
     * Stores the root collector after output and policy configuration.
     */
    @Nullable
    private Diagnostics collector;

    /**
     * Stores the best available report, including an empty pre-planning report.
     */
    @Nullable
    private BuildReport report;

    /**
     * Records whether cancellation was already reported by the engine or facade.
     */
    private boolean cancelReported;

    /**
     * Records whether standard-output failure has already been emitted.
     */
    private boolean stdoutFailureReported;

    /**
     * Creates one run-local state object without performing I/O.
     *
     * @param config immutable driver configuration
     * @param invocation invocation inputs and destinations
     * @param mode execution mode
     * @param watch watch session for executed builds, or {@code null} for planning
     * @throws NullPointerException if a required argument is {@code null}
     */
    DriverRun(@NotNull final ConfiguredDriver config,
            @NotNull final DriverInvocation invocation,
            @NotNull final Mode mode,
            @Nullable final WatchSession watch) {
        this.config = Objects.requireNonNull(config, "config");
        this.invocation = Objects.requireNonNull(invocation, "invocation");
        this.mode = Objects.requireNonNull(mode, "mode");
        this.watch = watch;
        this.started = System.nanoTime();
        this.options = config.options().defaults();
        this.ice = new IceReports(
                config.identity(), config.framework(), invocation.iceReportDirectory(), Clock.systemUTC());
        this.ice.arguments(invocation.arguments());
        this.stdout = DestinationWriter.appendable(invocation.stdout(), "standard output");
    }

    /**
     * Runs the complete pipeline and returns its immutable outcome.
     *
     * @return result for ordinary failures and cancellation
     * @throws VirtualMachineError if a non-stack fatal virtual-machine error reaches the facade boundary
     */
    @NotNull
    DriverResult execute() {
        try {
            this.prepareArgumentsAndReporting();
            this.dispatch();
        } catch (final CancelledException _) {
            this.ensureFailureReporting();
            this.reportCancellation();
        } catch (final Throwable failure) {
            this.ensureFailureReporting();
            this.handleFailure(failure);
        }
        return this.epilogue();
    }

    /**
     * Expands and parses raw arguments, then creates destination, policy and root collector.
     */
    private void prepareArgumentsAndReporting() {
        final long argumentsStarted = System.nanoTime();
        try {
            this.phase = "argument expansion";
            final ExpandedArguments expanded = ArgumentFileExpander.expand(
                    this.invocation.arguments(),
                    this.invocation.workingDirectory(),
                    this.invocation.environment(),
                    this.config.envOptionsVariable(),
                    this.invocation.cancellation());
            this.ice.arguments(expanded.arguments());
            this.phase = "option parsing";
            this.outcome = this.config.options().parse(expanded);
            this.options = Objects.requireNonNull(this.outcome, "outcome").options();
        } finally {
            this.recordTiming("arguments", argumentsStarted);
        }
        this.configureReporting();
    }

    /**
     * Configures diagnostics output and applies command-line policy in source occurrence order.
     */
    private void configureReporting() {
        this.output = DiagnosticOutput.open(this.options, this.invocation, this.sources, this.config.identity());
        final DiagnosticPolicy.Builder policy = this.config.diagnosticPolicy().toBuilder();
        if (this.occurred(StandardOptions.ERROR_LIMIT)) {
            policy.errorLimit(this.options.get(StandardOptions.ERROR_LIMIT));
        }
        if (this.occurred(StandardOptions.WARNING_LIMIT)) {
            policy.warningLimit(this.options.get(StandardOptions.WARNING_LIMIT));
        }
        if (flag(StandardOptions.WERROR)) {
            policy.warningsAsErrors(true);
        }
        if (this.outcome instanceof ParseOutcome.Parsed || this.outcome instanceof ParseOutcome.Invalid) {
            this.lintDiagnostics = LintLevels.apply(this.options, this.config.codes(), policy);
        }
        this.collector = Diagnostics.builder()
                .policy(policy.build())
                .sink(Objects.requireNonNull(this.output, "output").sink())
                .build();
    }

    /**
     * Dispatches opening failure, cancellation, parse outcomes or the build pipeline in strict precedence order.
     *
     * @throws Exception if a user-supplied build service fails
     */
    private void dispatch() throws Exception {
        final DiagnosticOutput selectedOutput = Objects.requireNonNull(this.output, "output");
        final Diagnostics diagnostics = Objects.requireNonNull(this.collector, "collector");
        if (selectedOutput.openFailure() != null) {
            diagnostics.emit(FacadeDiagnostics.diagnosticOutputFailed(
                    Objects.requireNonNull(selectedOutput.openFailureDisplay(), "openFailureDisplay"),
                    IoReasons.of(selectedOutput.openFailure())));
            this.fold(ExitCode.ENVIRONMENT);
            return;
        }
        final ParseOutcome selectedOutcome = Objects.requireNonNull(this.outcome, "outcome");
        switch (selectedOutcome) {
            case ParseOutcome.Invalid invalid -> {
                this.emitAll(invalid.diagnostics());
                this.emitAll(this.lintDiagnostics);
                this.fold(ExitCode.USAGE);
            }
            case ParseOutcome.Help help -> this.writeHelp(help);
            case ParseOutcome.Version _ -> this.writeStandardOutput(
                    this.config.identity().language() + ' ' + this.config.identity().version() + "\n");
            case ParseOutcome.Explain explain -> this.explain(explain);
            case ParseOutcome.Parsed _ -> {
                if (!this.lintDiagnostics.isEmpty()) {
                    this.emitAll(this.lintDiagnostics);
                    this.fold(ExitCode.USAGE);
                } else {
                    if (this.watch != null && this.mode == Mode.RUN && flag(StandardOptions.WATCH)) {
                        this.phase = "watch setup";
                        this.watch.beforeBuild(this.options, selectedOutput, diagnostics);
                    }
                    this.build();
                }
            }
        }
        this.checkStandardOutput();
    }

    /**
     * Formats requested help through the never-throwing standard-output destination.
     *
     * @param help parsed help request
     */
    private void writeHelp(@NotNull final ParseOutcome.Help help) {
        try {
            this.config.options().formatHelp(
                    this.stdout,
                    this.config.identity().language(),
                    help.level(),
                    de.splatgames.aether.nodes.driver.cli.OptionSet.helpWidth(this.invocation.environment()));
        } catch (final IOException exception) {
            this.stdout.record(exception);
        }
    }

    /**
     * Runs one diagnostic explanation request and folds its command status.
     *
     * @param explain parsed explanation request
     */
    private void explain(@NotNull final ParseOutcome.Explain explain) {
        final int status;
        try {
            status = ExplainCommand.run(
                    explain.code(),
                    this.config.codes(),
                    this.stdout,
                    Objects.requireNonNull(this.collector, "collector"));
        } catch (final IOException exception) {
            this.stdout.record(exception);
            return;
        }
        this.fold(switch (status) {
            case 0 -> ExitCode.SUCCESS;
            case 1 -> ExitCode.COMPILATION_FAILED;
            default -> ExitCode.USAGE;
        });
    }

    /**
     * Scans inputs, computes key material, opens the cache, plans and optionally executes.
     *
     * @throws Exception if a user-supplied build service fails
     */
    private void build() throws Exception {
        final List<String> operands = this.options.operands();
        if (operands.isEmpty()) {
            this.emit(FacadeDiagnostics.noInputFiles());
            this.fold(ExitCode.USAGE);
            return;
        }
        final List<Path> paths = this.operandPaths(operands);
        if (paths.size() != operands.size()) {
            this.fold(ExitCode.USAGE);
            return;
        }
        this.phase = "input scanning";
        final long scanStarted = System.nanoTime();
        final ScanResult unfiltered;
        try {
            unfiltered = this.effectiveScanner().scan(
                    paths, this.invocation.workingDirectory(), this.invocation.cancellation());
        } finally {
            this.recordTiming("scan", scanStarted);
        }
        this.classifyScanDiagnostics(unfiltered.diagnostics());
        if (unfiltered.hasErrors()) {
            return;
        }
        final ScanResult scan = this.filterReserved(unfiltered);
        if (scan.units().isEmpty()) {
            this.emit(FacadeDiagnostics.noInputFiles());
            this.fold(ExitCode.USAGE);
            return;
        }
        this.phase = "key material";
        final KeySalt salt = this.keySalt();
        this.phase = "build cache setup";
        final String cacheDisplay = this.cacheDisplay();
        final BuildCache cache = this.openCache(cacheDisplay);
        try (cache) {
            this.runSession(scan, salt, cache, cacheDisplay, this.config.compiler());
        }
    }

    /**
     * Converts operands to paths while reporting every malformed path as {@code AN0820}.
     *
     * @param operands raw operand text
     * @return successfully converted paths in operand order
     */
    @NotNull
    private List<Path> operandPaths(@NotNull final List<String> operands) {
        final List<Path> paths = new ArrayList<>(operands.size());
        for (final String operand : operands) {
            try {
                paths.add(Path.of(operand));
            } catch (final InvalidPathException _) {
                this.emit(FacadeDiagnostics.inputNotFound(operand));
            }
        }
        return paths;
    }

    /**
     * Applies replacement includes and appended excludes to the configured scanner.
     *
     * @return run-specific immutable scanner
     */
    @NotNull
    private InputScanner effectiveScanner() {
        final List<String> includes = this.options.optionSet().contains(StandardOptions.INCLUDE)
                ? this.options.getAll(StandardOptions.INCLUDE)
                : List.of();
        final InputScanner included = includes.isEmpty()
                ? this.config.sources()
                : InputScanner.globs(includes, this.config.sources().excludes())
                        .withGlobOptions(this.config.sources().globOptions())
                        .withMaxUnits(this.config.sources().maxUnits());
        final List<String> excludes = this.options.optionSet().contains(StandardOptions.EXCLUDE)
                ? this.options.getAll(StandardOptions.EXCLUDE)
                : List.of();
        return excludes.isEmpty() ? included : included.withExcludes(excludes);
    }

    /**
     * Emits scan diagnostics and folds proof-based failure classification.
     *
     * @param diagnostics ordered scan diagnostics
     */
    private void classifyScanDiagnostics(@NotNull final DiagnosticList diagnostics) {
        for (final Diagnostic diagnostic : diagnostics) {
            final boolean effectiveError = Objects.requireNonNull(this.collector, "collector").emit(diagnostic) != null;
            if (!effectiveError) {
                continue;
            }
            if (hasCode(diagnostic, DriverCodes.UNREADABLE_INPUT.id())) {
                this.fold(ExitCode.ENVIRONMENT);
            } else if (diagnostic.severity() == Severity.ERROR) {
                this.fold(ExitCode.USAGE);
            } else {
                this.fold(ExitCode.COMPILATION_FAILED);
            }
        }
    }

    /**
     * Drops discovered output, cache, diagnostics and internal-error-report descendants without affecting explicit
     * file operands.
     *
     * @param scan successful deterministic scan
     * @return filtered scan preserving roots and diagnostics
     */
    @NotNull
    private ScanResult filterReserved(@NotNull final ScanResult scan) {
        final Map<String, Path> roots = new LinkedHashMap<>();
        for (final SourceRoot root : scan.roots()) {
            final Path directory = root.directory().isAbsolute()
                    ? root.directory().normalize()
                    : this.invocation.workingDirectory().resolve(root.directory()).normalize();
            roots.put(root.id(), directory);
        }
        final ReservedPaths reservedPaths = ReservedPaths.of(this.options, this.invocation);
        final List<ScannedUnit> retained = new ArrayList<>(scan.units().size());
        for (final ScannedUnit unit : scan.units()) {
            if (".".equals(unit.id().root())) {
                retained.add(unit);
                continue;
            }
            final Path root = roots.get(unit.id().root());
            final Path file = unit.path().toAbsolutePath().normalize();
            if (root == null || !reservedPaths.reserved(root, file)) {
                retained.add(unit);
            }
        }
        return new ScanResult(scan.roots(), retained, scan.diagnostics());
    }

    /**
     * Computes framework, compiler and optional user key material.
     *
     * @return immutable build salt
     * @throws Exception through the enclosing facade boundary when a contributor fails
     */
    @NotNull
    private KeySalt keySalt() throws Exception {
        final CompilerIdentity identity = this.config.identity();
        final KeyContributor contributor = this.config.keyMaterial();
        if (contributor == null) {
            return KeySalt.of(
                    this.config.framework(),
                    identity.language(),
                    identity.version(),
                    identity.implementationDigest());
        }
        final KeyWriter writer = KeyWriter.start("aether-nodes/key-material/v1");
        contributor.contribute(this.options, writer);
        final ActionKey key = writer.finish();
        return new KeySalt(
                this.config.framework(),
                identity.language(),
                identity.version(),
                identity.implementationDigest(),
                key.digest(),
                writer.describe());
    }

    /**
     * Chooses the path text used by cache warnings and build settings.
     *
     * @return explicit option, non-empty invocation environment value or default relative path
     */
    @NotNull
    private String cacheDisplay() {
        if (this.options.optionSet().contains(StandardOptions.CACHE_DIR)) {
            final Path configured = this.options.find(StandardOptions.CACHE_DIR);
            if (configured != null) {
                return configured.toString();
            }
        }
        final String environment = this.invocation.environment().get("AETHER_NODES_CACHE");
        return environment == null || environment.isEmpty() ? ".aether-nodes/cache" : environment;
    }

    /**
     * Opens or disables the build cache and applies the forced-rebuild view for {@code --clean}.
     *
     * @param display cache display path
     * @return build-owned open cache
     */
    @NotNull
    private BuildCache openCache(@NotNull final String display) {
        if (this.mode == Mode.PLAN || flag(StandardOptions.PRINT_PLAN)) {
            return BuildCache.disabled();
        }
        final BuildCacheFactory explicit = this.config.cache();
        final BuildCacheFactory factory = explicit == null
                ? BuildCacheFactory.standard(CachePolicy.defaults(), this.invocation.environment()::get)
                : explicit;
        final BuildCache opened;
        try {
            opened = factory.open(this.options, this.invocation.workingDirectory());
        } catch (final IOException exception) {
            final boolean promoted = Objects.requireNonNull(this.collector, "collector")
                    .emit(CacheDiagnostics.unusableCache(display, IoReasons.of(exception))) != null;
            if (promoted) {
                this.fold(ExitCode.COMPILATION_FAILED);
            }
            return BuildCache.disabled();
        }
        return flag(StandardOptions.CLEAN) ? new ForcedRebuildCache(opened) : opened;
    }

    /**
     * Preserves the compiler/codec type while configuring and running one internal session.
     *
     * @param <I> language-specific interface type
     * @param scan filtered scan
     * @param salt build-wide key salt
     * @param cache build-owned cache
     * @param cacheDisplay cache display path
     * @param setup compiler and matching codec
     */
    private <I> void runSession(@NotNull final ScanResult scan,
            @NotNull final KeySalt salt,
            @NotNull final BuildCache cache,
            @NotNull final String cacheDisplay,
            @NotNull final CompilerSetup<I> setup) {
        final Integer requestedJobs = this.options.optionSet().contains(StandardOptions.JOBS)
                ? this.options.find(StandardOptions.JOBS)
                : null;
        final int jobs = requestedJobs == null
                ? Math.min(4096, Runtime.getRuntime().availableProcessors())
                : requestedJobs;
        final BuildSettings.Builder<I> settings = BuildSettings.builder(
                        setup.compiler(),
                        this.options,
                        this.invocation.workingDirectory(),
                        salt)
                .codec(setup.codec())
                .scanner(this.config.scanner())
                .cache(cache)
                .cacheDisplayPath(cacheDisplay)
                .environment(this.invocation.environment())
                .codes(this.config.codes())
                .jobs(jobs)
                .stackSize(this.config.compileThreadStackSize())
                .packaging(this.config.packaging())
                .events(Objects.requireNonNull(this.output, "output").events())
                .iceReporter(this.ice::report)
                .verifyCache(flag(StandardOptions.VERIFY_CACHE))
                .explainCache(flag(StandardOptions.EXPLAIN_CACHE));
        for (final ExternalJobRequest request : this.config.external()) {
            settings.external(request);
        }
        for (final JobExecutor executor : this.config.executors().values()) {
            settings.executor(executor);
        }
        try (BuildSession<I> session = BuildSession.open(settings.build())) {
            this.phase = "planning";
            final long planStarted = System.nanoTime();
            final PlannedBuild planned;
            try {
                planned = session.plan(
                        scan,
                        this.sources,
                        Objects.requireNonNull(this.collector, "collector"),
                        this.invocation.cancellation());
            } finally {
                this.recordTiming("plan", planStarted);
            }
            this.fold(planned.exitCode());
            this.cancelReported |= planned.cancelled();
            this.report = new BuildReport(planned.plan(), List.of(), this.elapsed(), cache.stats());
            if (this.mode == Mode.PLAN || flag(StandardOptions.PRINT_PLAN)) {
                if (this.mode == Mode.RUN) {
                    this.writeStandardOutput(planned.plan().render());
                }
                return;
            }
            if (planned.cancelled()) {
                return;
            }
            this.executePlanned(session, planned, cache);
        }
    }

    /**
     * Opens the output target, executes a plan, conditionally finishes outputs and writes cache explanations.
     *
     * @param <I> language-specific interface type
     * @param session owning build session
     * @param planned plan owned by the session
     * @param cache build cache used for the report
     */
    private <I> void executePlanned(@NotNull final BuildSession<I> session,
            @NotNull final PlannedBuild planned,
            @NotNull final BuildCache cache) {
        this.phase = "output setup";
        final OutputTarget target = this.config.output().open(this.options, this.invocation.workingDirectory());
        try (target) {
            this.phase = "execution";
            final long executeStarted = System.nanoTime();
            final ExecutionResult executed;
            try {
                executed = session.execute(
                        planned,
                        target,
                        Objects.requireNonNull(this.collector, "collector"),
                        this.invocation.cancellation());
            } finally {
                this.recordTiming("execute", executeStarted);
            }
            this.fold(executed.exitCode());
            final boolean cancelled = executed.cancelled() || this.invocation.cancellation().isCancelled();
            if (cancelled && !executed.cancelled()) {
                this.reportCancellation();
            }
            this.cancelReported |= cancelled;
            if (executed.mayFinishOutputs() && !cancelled) {
                this.phase = "output finishing";
                this.classifyCleanup(target.finish());
            }
            if (flag(StandardOptions.EXPLAIN_CACHE)) {
                this.writeStandardOutput(executed.explainCache());
            }
            this.report = executed.report();
        }
    }

    /**
     * Emits output-finishing problems and folds their proof-based classifications.
     *
     * @param cleanup output cleanup report
     */
    private void classifyCleanup(@NotNull final CleanupReport cleanup) {
        for (final Diagnostic diagnostic : cleanup.problems()) {
            final boolean effectiveError = Objects.requireNonNull(this.collector, "collector").emit(diagnostic) != null;
            if (!effectiveError) {
                continue;
            }
            if (hasCode(diagnostic, DriverCodes.UNWRITABLE_OUTPUT.id())) {
                this.fold(ExitCode.ENVIRONMENT);
            } else if (diagnostic.severity() == Severity.BUG) {
                this.fold(ExitCode.INTERNAL_ERROR);
            } else {
                this.fold(ExitCode.COMPILATION_FAILED);
            }
        }
    }

    /**
     * Handles one unexpected failure, rethrowing only fatal non-stack virtual-machine errors.
     *
     * @param failure unexpected failure
     * @throws VirtualMachineError for fatal non-stack failures
     */
    private void handleFailure(@NotNull final Throwable failure) {
        if (failure instanceof VirtualMachineError fatal && !(failure instanceof StackOverflowError)) {
            try {
                this.ice.report("driver:" + this.phase, failure);
            } catch (final Throwable _) {
                // The original fatal error remains authoritative.
            } finally {
                this.closeFatalOutput();
            }
            throw fatal;
        }
        final Diagnostics diagnostics = Objects.requireNonNull(this.collector, "collector");
        final long before = diagnostics.errorCount();
        final String note = this.iceNote("driver:" + this.phase, failure);
        diagnostics.internalError(failure, null);
        diagnostics.emit(FacadeDiagnostics.internalDriverError(this.phase, failure, note));
        if (before > 0L) {
            diagnostics.emit(BuildDiagnostics.internalErrorAfterErrors(before));
        }
        this.fold(ExitCode.INTERNAL_ERROR);
    }

    /**
     * Flushes and closes an already-open diagnostic destination without running a normal epilogue.
     *
     * <p>A fatal virtual-machine error skips format completion because process state is not trustworthy. The owned
     * destination still needs closing so diagnostics delivered before the fatal failure are not lost in its buffer.
     */
    private void closeFatalOutput() {
        if (this.output != null) {
            this.output.close();
        }
    }

    /**
     * Ensures early cancellation or failure has a deterministic output and root collector.
     */
    private void ensureFailureReporting() {
        if (this.output == null) {
            this.output = DiagnosticOutput.open(this.options, this.invocation, this.sources, this.config.identity());
        }
        if (this.collector == null) {
            this.collector = Diagnostics.builder()
                    .policy(this.config.diagnosticPolicy())
                    .sink(Objects.requireNonNull(this.output, "output").sink())
                    .build();
        }
    }

    /**
     * Emits cancellation at most once and folds exit 130.
     */
    private void reportCancellation() {
        if (!this.cancelReported) {
            this.emit(BuildDiagnostics.compilationCancelled());
            this.cancelReported = true;
        }
        this.fold(ExitCode.CANCELLED);
    }

    /**
     * Finishes diagnostics, format epilogue and result construction, containing reporting failures separately.
     *
     * @return immutable final result
     */
    @NotNull
    private DriverResult epilogue() {
        this.ensureFailureReporting();
        this.stdout.close();
        this.checkStandardOutput();
        final Diagnostics diagnostics = Objects.requireNonNull(this.collector, "collector");
        DiagnosticList list;
        try {
            list = diagnostics.finish();
            if (diagnostics.errorCount() > 0) {
                this.fold(ExitCode.COMPILATION_FAILED);
            }
            final DiagnosticOutput selectedOutput = Objects.requireNonNull(this.output, "output");
            if (selectedOutput.bugDelivered()) {
                this.fold(ExitCode.INTERNAL_ERROR);
            }
            this.recordTotalTiming();
            selectedOutput.flush();
            if (selectedOutput.failure() != null) {
                this.fold(ExitCode.ENVIRONMENT);
            }
            selectedOutput.finish(diagnostics, list, this.exit, this.timings, this.timingsEnabled());
            selectedOutput.close();
            final IOException failure = selectedOutput.failure();
            if (failure != null) {
                final Diagnostic destination = FacadeDiagnostics.diagnosticOutputFailed(
                        selectedOutput.display(), IoReasons.of(failure));
                list = list.concat(DiagnosticList.of(List.of(destination)));
                if (selectedOutput.fileDestination()) {
                    this.renderBestEffort(destination);
                }
                this.fold(ExitCode.ENVIRONMENT);
            }
        } catch (final Throwable failure) {
            if (failure instanceof VirtualMachineError fatal && !(failure instanceof StackOverflowError)) {
                throw fatal;
            }
            final String note = this.iceNote("driver:reporting", failure);
            final Diagnostic internal = FacadeDiagnostics.internalDriverError("reporting", failure, note);
            list = diagnostics.snapshot().concat(DiagnosticList.of(List.of(internal)));
            this.renderBestEffort(internal);
            this.fold(ExitCode.INTERNAL_ERROR);
        }
        final BuildReport selectedReport = this.report == null
                ? new BuildReport(new BuildPlan(List.of()), List.of(), this.elapsed(), new CacheStats(0L, 0L, 0L, 0L))
                : this.report;
        return new DriverResult(this.exit, list, selectedReport, this.ice.firstReport());
    }

    /**
     * Emits one failure for a sticky standard-output stream and folds environment status.
     */
    private void checkStandardOutput() {
        this.stdout.flush();
        final IOException failure = this.stdout.failure();
        if (failure != null && !this.stdoutFailureReported) {
            this.emit(FacadeDiagnostics.unwritableOutput("standard output", IoReasons.of(failure)));
            this.stdoutFailureReported = true;
            this.fold(ExitCode.ENVIRONMENT);
        }
    }

    /**
     * Writes requested output without exposing checked stream failures.
     *
     * @param text requested output text
     */
    private void writeStandardOutput(@NotNull final String text) {
        this.stdout.write(text, 0, text.length());
    }

    /**
     * Produces the report-path note shared by facade internal-error diagnostics.
     *
     * @param subject report subject
     * @param failure original failure
     * @return successful path note or bounded report-failure note
     */
    @NotNull
    private String iceNote(@NotNull final String subject, @NotNull final Throwable failure) {
        try {
            return "the report was written to " + this.ice.report(subject, failure);
        } catch (final Throwable reportFailure) {
            final String simple = reportFailure.getClass().getSimpleName();
            return simple.isEmpty()
                    ? "an internal error report could not be written"
                    : "an internal error report could not be written: " + simple;
        }
    }

    /**
     * Renders a result-only diagnostic to standard error without letting fallback failure replace the result.
     *
     * @param diagnostic diagnostic omitted from the finished collector
     */
    private void renderBestEffort(@NotNull final Diagnostic diagnostic) {
        try {
            HumanRenderer.builder().build().render(diagnostic, this.sources, this.invocation.stderr());
        } catch (final Throwable _) {
            // A best-effort fallback has no further reporting destination.
        }
    }

    /**
     * Emits one diagnostic into the root collector.
     *
     * @param diagnostic immutable diagnostic
     */
    private void emit(@NotNull final Diagnostic diagnostic) {
        Objects.requireNonNull(this.collector, "collector").emit(diagnostic);
    }

    /**
     * Emits an immutable diagnostic list in its stable order.
     *
     * @param diagnostics ordered diagnostics
     */
    private void emitAll(@NotNull final DiagnosticList diagnostics) {
        for (final Diagnostic diagnostic : diagnostics) {
            this.emit(diagnostic);
        }
    }

    /**
     * Emits an immutable diagnostic collection in its stable order.
     *
     * @param diagnostics ordered diagnostics
     */
    private void emitAll(@NotNull final List<Diagnostic> diagnostics) {
        for (final Diagnostic diagnostic : diagnostics) {
            this.emit(diagnostic);
        }
    }

    /**
     * Determines whether an option has an explicit command-line or API occurrence.
     *
     * <p>Declaration defaults are deliberately excluded, so an absent command-line limit preserves the caller's base
     * diagnostic policy.
     *
     * @param key option identity to find
     * @return whether an occurrence specifies {@code key}
     */
    private boolean occurred(@NotNull final OptionKey<?> key) {
        return this.options.occurrences().stream().anyMatch(occurrence -> occurrence.key() == key);
    }

    /**
     * Tests one optional standard flag without assuming it belongs to a custom option set.
     *
     * @param key standard boolean option
     * @return whether the set contains it and its effective value is true
     */
    private boolean flag(@NotNull final OptionKey<Boolean> key) {
        return this.options.optionSet().contains(key) && this.options.get(key);
    }

    /**
     * Folds one status with the run's current status.
     *
     * @param next newly observed status
     */
    private void fold(@NotNull final ExitCode next) {
        this.exit = this.exit.worst(next);
    }

    /**
     * Records a reached phase duration from a monotonic start point.
     *
     * @param name phase name
     * @param phaseStarted monotonic phase start
     */
    private void recordTiming(@NotNull final String name, final long phaseStarted) {
        this.timings.put(name, elapsedSince(phaseStarted));
    }

    /**
     * Records the total duration after every other reached phase.
     */
    private void recordTotalTiming() {
        this.timings.put("total", this.elapsed());
    }

    /**
     * Returns elapsed run duration, clamped to zero for a negative platform anomaly.
     *
     * @return non-negative elapsed duration
     */
    @NotNull
    private Duration elapsed() {
        return elapsedSince(this.started);
    }

    /**
     * Converts a monotonic interval to a non-negative duration.
     *
     * @param start monotonic start
     * @return non-negative duration
     */
    @NotNull
    private static Duration elapsedSince(final long start) {
        final long nanos = System.nanoTime() - start;
        return nanos < 0L ? Duration.ZERO : Duration.ofNanos(nanos);
    }

    /**
     * Tests whether timing output is enabled by the current option set.
     *
     * @return requested timing flag
     */
    private boolean timingsEnabled() {
        return flag(StandardOptions.TIMINGS);
    }

    /**
     * Tests a diagnostic's non-null code id.
     *
     * @param diagnostic diagnostic
     * @param id expected code id
     * @return whether the code id matches
     */
    private static boolean hasCode(@NotNull final Diagnostic diagnostic, @NotNull final String id) {
        return diagnostic.code() != null && diagnostic.code().id().equals(id);
    }
}
