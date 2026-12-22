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

package de.splatgames.aether.nodes.examples.conf.script;

import de.splatgames.aether.nodes.Language;
import de.splatgames.aether.nodes.control.Budget;
import de.splatgames.aether.nodes.control.Cancellation;
import de.splatgames.aether.nodes.diagnostic.DiagnosticList;
import de.splatgames.aether.nodes.diagnostic.report.Diagnostics;
import de.splatgames.aether.nodes.examples.conf.ConfCheck;
import de.splatgames.aether.nodes.examples.conf.ConfLanguage;
import de.splatgames.aether.nodes.json.JsonObject;
import de.splatgames.aether.nodes.json.JsonValue;
import de.splatgames.aether.nodes.kit.config.ResolvedConfig;
import de.splatgames.aether.nodes.kit.config.ResolvedEntry;
import de.splatgames.aether.nodes.kit.config.value.BooleanValue;
import de.splatgames.aether.nodes.kit.config.value.IntegerValue;
import de.splatgames.aether.nodes.kit.config.value.StringValue;
import de.splatgames.aether.nodes.process.isolation.worker.ClassPath;
import de.splatgames.aether.nodes.process.isolation.limit.IsolationBudget;
import de.splatgames.aether.nodes.process.isolation.limit.IsolationLimits;
import de.splatgames.aether.nodes.process.isolation.IsolationResult;
import de.splatgames.aether.nodes.process.isolation.pool.PoolStatistics;
import de.splatgames.aether.nodes.process.isolation.task.TaskOptions;
import de.splatgames.aether.nodes.process.isolation.worker.WorkerMain;
import de.splatgames.aether.nodes.process.isolation.pool.WorkerPool;
import de.splatgames.aether.nodes.process.isolation.worker.WorkerSpec;
import de.splatgames.aether.nodes.runtime.Evaluator;
import de.splatgames.aether.nodes.source.ResourceId;
import de.splatgames.aether.nodes.source.SourceMap;
import de.splatgames.aether.nodes.source.SourceUnit;
import de.splatgames.aether.nodes.source.load.LoadResult;
import de.splatgames.aether.nodes.source.resource.ResourceResolvers;
import de.splatgames.aether.nodes.source.resource.SourceReports;
import org.jetbrains.annotations.Blocking;
import org.jetbrains.annotations.NotNull;

import java.io.IOException;
import java.nio.file.Path;
import java.time.Duration;
import java.util.Objects;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.function.Consumer;

/**
 * Owns a reusable worker pool for deterministic computed-configuration scripts.
 *
 * <p>The pool starts no process until the first submission and starts at most two workers. A submitted script and its
 * checked configuration values are per-run data, so sequential submissions with the same task reuse one initialized
 * worker. Runtime and isolation diagnostic codes are decoded and rendered with {@link ConfScripts#LANGUAGE}, whose
 * renderer does not advertise an unavailable {@code conf --explain} route.
 *
 * <h2>Command route</h2>
 * {@link #check(Path, Path, Appendable, Appendable)} loads and checks a configuration file, then evaluates a script
 * against its scalar values. A configuration error prevents submission. Guest output and derived values go to the
 * output destination; diagnostics go to the error destination.
 *
 * <h2>Lifecycle and thread safety</h2>
 * Instances are thread-safe, including concurrent submissions and checks. {@link #close()} is idempotent, cancels
 * active work and removes worker-private directories. A submission after close completes exceptionally with {@link
 * de.splatgames.aether.nodes.process.isolation.pool.PoolClosedException}.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see ConfScriptTask
 * @see ConfCheck#run(Path, Appendable)
 */
public final class ConfIsolation implements AutoCloseable {

    /**
     * Minimum future-wait bound used only to turn a lost completion into a named failure.
     */
    @NotNull
    private static final Duration MINIMUM_WAIT = Duration.ofSeconds(60);

    /**
     * Reusable worker pool owned by this facade.
     */
    @NotNull
    private final WorkerPool pool;

    /**
     * Creates a facade around one owned pool.
     *
     * @param pool worker pool to close with the facade
     */
    private ConfIsolation(@NotNull final WorkerPool pool) {
        this.pool = pool;
    }

    // @formatter:off
    // @start region="confIsolationSpec"
    /**
     * Creates the default worker specification builder for computed-configuration scripts.
     *
     * <p>The class path contains only the code sources that own the task, worker main, JSON values, core language
     * facade and runtime evaluator. Serial GC and tier-one compilation reduce startup overhead for the small worker.
     * Callers may add hard limits, cooperative budgets or a launch wrapper before building the specification.
     *
     * @return new mutable worker-specification builder
     */
    @NotNull
    public static WorkerSpec.Builder spec() {
        return WorkerSpec.java()
                .classPath(ClassPath.containing(
                        ConfScriptTask.class,
                        WorkerMain.class,
                        JsonValue.class,
                        Language.class,
                        Evaluator.class))
                .jvmFlags("-XX:+UseSerialGC", "-XX:TieredStopAtLevel=1");
    }
    // @end
    // @formatter:on

    // @formatter:off
    // @start region="confIsolationOpen"
    /**
     * Opens a lazily started pool with capacity for two concurrent scripts.
     *
     * @param spec immutable worker launch specification
     * @return new owned isolation facade
     * @throws NullPointerException if {@code spec} is {@code null}
     */
    @NotNull
    public static ConfIsolation open(@NotNull final WorkerSpec spec) {
        Objects.requireNonNull(spec, "spec");
        return new ConfIsolation(WorkerPool.builder(spec).minIdle(0).maxWorkers(2).build());
    }
    // @end
    // @formatter:on

    // @formatter:off
    // @start region="confIsolationSubmit"
    /**
     * Submits one script with ordered bindings and cooperative limits.
     *
     * <p>The script must belong to {@code sources}. The log consumer runs on the pool's endpoint dispatcher and must be
     * thread-safe. The returned future settles with one of the six {@link IsolationResult} cases. Rejection because the
     * pool is closed or saturated completes it exceptionally with {@link
     * de.splatgames.aether.nodes.process.isolation.pool.PoolClosedException} or {@link
     * de.splatgames.aether.nodes.process.isolation.pool.PoolSaturatedException}. Callers use {@link
     * CompletableFuture#get(long, TimeUnit)} with a lifecycle-appropriate
     * bound rather than {@code join()}, which does not react to interruption.
     *
     * @param script script source owned by {@code sources}
     * @param bindings ordered scalar configuration bindings
     * @param budget deterministic cooperative limits
     * @param log thread-safe guest-output consumer
     * @param sources lineage owning the script and every expected diagnostic span
     * @param cancellation caller cancellation signal
     * @return future completed with the isolated outcome
     * @throws NullPointerException if an argument is {@code null}
     * @throws IllegalArgumentException if {@code script} belongs to another source map or preflight fails
     */
    @NotNull
    public CompletableFuture<IsolationResult<JsonValue>> submit(@NotNull final SourceUnit script,
            @NotNull final JsonObject bindings,
            @NotNull final IsolationBudget budget,
            @NotNull final Consumer<? super String> log,
            @NotNull final SourceMap sources,
            @NotNull final Cancellation cancellation) {
        Objects.requireNonNull(script, "script");
        Objects.requireNonNull(bindings, "bindings");
        Objects.requireNonNull(budget, "budget");
        Objects.requireNonNull(log, "log");
        Objects.requireNonNull(sources, "sources");
        Objects.requireNonNull(cancellation, "cancellation");
        return this.pool.submit(
                ConfScriptTask.class,
                bindings,
                TaskOptions.defaults()
                        .withSource(ConfScriptTask.SOURCE_KEY, script)
                        .withBudget(budget)
                        .withLog(log)
                        .withCodes(ConfScripts.LANGUAGE.codes()),
                sources,
                cancellation);
    }
    // @end
    // @formatter:on

    // @formatter:off
    // @start region="confIsolationBindings"
    /**
     * Converts scalar resolved configuration leaves to dotted script bindings.
     *
     * <p>Integers, strings and booleans are retained in configuration entry order. Lists, tables, nulls and poisoned
     * values are skipped. A path's segments are joined by a period. Two retained paths that form the same dotted name
     * are rejected rather than silently choosing one configuration value.
     *
     * @param config checked resolved configuration
     * @return immutable ordered JSON bindings object
     * @throws NullPointerException if {@code config} is {@code null}
     * @throws IllegalArgumentException if retained scalar paths form the same dotted binding name
     */
    @NotNull
    public static JsonObject bindings(@NotNull final ResolvedConfig config) {
        Objects.requireNonNull(config, "config");
        final JsonObject.Builder values = JsonObject.builder();
        for (final ResolvedEntry entry : config.entries()) {
            final String name = String.join(".", entry.path().segments());
            switch (entry.value()) {
                case IntegerValue integer -> values.put(name, integer.value());
                case StringValue string -> values.put(name, string.value());
                case BooleanValue bool -> values.put(name, bool.value());
                default -> {
                    // Non-scalar configuration values are deliberately absent from the script environment.
                }
            }
        }
        return values.build();
    }
    // @end
    // @formatter:on

    /**
     * Returns a lock-consistent pool snapshot.
     *
     * @return current occupancy and lifetime counters, including after close
     */
    @NotNull
    public PoolStatistics statistics() {
        return this.pool.statistics();
    }

    // @formatter:off
    // @start region="confIsolationCheck"
    /**
     * Checks one configuration file and evaluates one script against its resolved scalar values.
     *
     * <p>Both files are loaded with the configuration language's strict loader. Includes resolve from a snapshot of the
     * configuration file's absolute parent directory. Configuration diagnostics are rendered before any task starts. A
     * completed script without errors returns zero; guest, syntax and cooperative-budget failures return one; hard
     * process limits, cancellation, worker failure and pool rejection return two.
     *
     * @param conf configuration file to preprocess, parse, resolve and validate
     * @param script computed-configuration script file
     * @param out guest output followed by derived values
     * @param err rendered diagnostics and host failures
     * @return {@code 0} on success, {@code 1} for guest errors, or {@code 2} for host and process failures
     * @throws NullPointerException if an argument is {@code null}
     * @throws IOException if writing to {@code out} or {@code err} fails
     * @throws IllegalStateException if the task returns a completed non-object value
     * @see ConfCheck#check(SourceUnit, de.splatgames.aether.nodes.source.resource.ResourceResolver, Budget,
     *         Diagnostics, Cancellation)
     */
    @Blocking
    public int check(@NotNull final Path conf, @NotNull final Path script,
                     @NotNull final Appendable out, @NotNull final Appendable err) throws IOException {
        Objects.requireNonNull(conf, "conf");
        Objects.requireNonNull(script, "script");
        Objects.requireNonNull(out, "out");
        Objects.requireNonNull(err, "err");

        final SourceMap sources = SourceMap.create(ConfLanguage.LANGUAGE.sourceLimits());
        final Diagnostics diagnostics = ConfLanguage.LANGUAGE.newDiagnostics();
        final ResolvedConfig resolved;
        switch (ConfLanguage.LANGUAGE.loader().load(conf)) {
            case LoadResult.Loaded loaded -> {
                final Path real = conf.toRealPath();
                resolved = ConfCheck.check(
                        sources.addRoot(loaded.text(), ResourceId.file(real)),
                        ResourceResolvers.snapshot(ResourceResolvers.directory(
                                Objects.requireNonNull(real.getParent()))),
                        Budget.defaults(),
                        diagnostics,
                        Cancellation.NONE);
            }
            case LoadResult.Failed failed -> {
                SourceReports.loadFailed(diagnostics, failed.problem(), null);
                resolved = ResolvedConfig.empty();
            }
        }

        SourceUnit scriptUnit = null;
        switch (ConfLanguage.LANGUAGE.loader().load(script)) {
            case LoadResult.Loaded loaded ->
                    scriptUnit = sources.addRoot(loaded.text(), ResourceId.file(script));
            case LoadResult.Failed failed -> SourceReports.loadFailed(diagnostics, failed.problem(), null);
        }
        if (diagnostics.hasErrors()) {
            final DiagnosticList result = diagnostics.finish();
            ConfScripts.LANGUAGE.render(result, sources, err);
            return 1;
        }

        final StringBuffer log = new StringBuffer();
        final CompletableFuture<IsolationResult<JsonValue>> future = this.submit(
                Objects.requireNonNull(scriptUnit),
                bindings(resolved),
                this.pool.spec().limits().budget(),
                log::append,
                sources,
                Cancellation.NONE);
        final IsolationLimits limits = this.pool.spec().limits();
        final Duration calculated = limits.startTimeout()
                .plus(limits.wallTime())
                .plus(limits.cancelGrace().multipliedBy(2L))
                .plusSeconds(10L);
        final Duration bound = calculated.compareTo(MINIMUM_WAIT) < 0 ? MINIMUM_WAIT : calculated;
        final IsolationResult<JsonValue> isolationResult;
        try {
            isolationResult = future.get(bound.toMillis(), TimeUnit.MILLISECONDS);
        } catch (final TimeoutException exception) {
            future.cancel(true);
            err.append("isolated evaluation did not finish\n");
            return 2;
        } catch (final InterruptedException exception) {
            Thread.currentThread().interrupt();
            future.cancel(true);
            return 2;
        } catch (final ExecutionException exception) {
            final Throwable cause = Objects.requireNonNull(exception.getCause());
            err.append("isolated evaluation was rejected: ")
                    .append(String.valueOf(cause.getMessage()))
                    .append('\n');
            return 2;
        }

        out.append(log);
        if (isolationResult instanceof final IsolationResult.Completed<JsonValue> completed) {
            if (!(completed.value() instanceof final JsonObject object)) {
                throw new IllegalStateException("script task returned a non-object value");
            }
            out.append(ConfScripts.format(ConfScripts.bindings(object)));
        }
        diagnostics.emitAll(isolationResult.toDiagnostics().all());
        final DiagnosticList result = diagnostics.finish();
        ConfScripts.LANGUAGE.render(result, sources, err);
        return exitStatus(isolationResult, result.hasErrors());
    }
    // @end
    // @formatter:on

    /**
     * Classifies a settled isolated result for the command route.
     *
     * <p>Completed results inherit whether their rendered diagnostics contain errors. Guest and cooperative-budget
     * failures are command failures, while hard limits, cancellation and worker failures are host failures.
     *
     * @param result settled isolated outcome
     * @param hasErrors whether a completed result's rendered diagnostics contain errors
     * @return {@code 0} for a clean completion, {@code 1} for guest or budget failures, or {@code 2} for host failures
     * @throws NullPointerException if {@code result} is {@code null}
     */
    static int exitStatus(@NotNull final IsolationResult<?> result, final boolean hasErrors) {
        Objects.requireNonNull(result, "result");
        return switch (result) {
            case IsolationResult.Completed<?> _ -> hasErrors ? 1 : 0;
            case IsolationResult.GuestFailure<?> _, IsolationResult.BudgetExceeded<?> _ -> 1;
            case IsolationResult.LimitExceeded<?> _, IsolationResult.Cancelled<?> _,
                    IsolationResult.WorkerFailed<?> _ -> 2;
        };
    }

    /**
     * Closes the owned worker pool and boundedly waits for worker cleanup.
     *
     * <p>The operation is idempotent.
     */
    @Blocking
    @Override
    public void close() {
        this.pool.close();
    }

    // @formatter:off
    // @start region="confIsolationMain"
    /**
     * Checks a configuration and evaluates a script, then terminates with the resulting status.
     *
     * <p>The worker pool is closed before process termination. Exiting from inside the resource block would skip
     * cleanup and leave the worker's private directory in the platform temporary directory.
     *
     * @param args exactly the configuration path and script path
     * @throws NullPointerException if {@code args} is {@code null}
     * @throws IOException if output fails
     */
    public static void main(@NotNull final String[] args) throws IOException {
        Objects.requireNonNull(args, "args");
        if (args.length != 2) {
            System.err.print("usage: confscript CONF SCRIPT\n");
            System.exit(2);
            return;
        }
        final int status;
        try (ConfIsolation isolation = open(spec().build())) {
            status = isolation.check(Path.of(args[0]), Path.of(args[1]), System.out, System.err);
        }
        System.exit(status);
    }
    // @end
    // @formatter:on
}
