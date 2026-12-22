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

import de.splatgames.aether.nodes.control.Cancellation;
import de.splatgames.aether.nodes.control.CancellationSource;
import de.splatgames.aether.nodes.diagnostic.Diagnostic;
import de.splatgames.aether.nodes.diagnostic.DiagnosticList;
import de.splatgames.aether.nodes.diagnostic.report.Diagnostics;
import de.splatgames.aether.nodes.json.JsonObject;
import de.splatgames.aether.nodes.json.JsonValue;
import de.splatgames.aether.nodes.kit.config.ConfigPath;
import de.splatgames.aether.nodes.kit.config.Layer;
import de.splatgames.aether.nodes.kit.config.LayeredConfig;
import de.splatgames.aether.nodes.kit.config.ResolvedConfig;
import de.splatgames.aether.nodes.kit.config.value.BooleanValue;
import de.splatgames.aether.nodes.kit.config.value.IntegerValue;
import de.splatgames.aether.nodes.kit.config.value.ListValue;
import de.splatgames.aether.nodes.kit.config.value.StringValue;
import de.splatgames.aether.nodes.process.isolation.limit.BudgetKind;
import de.splatgames.aether.nodes.process.isolation.limit.HardLimit;
import de.splatgames.aether.nodes.process.isolation.limit.IsolationBudget;
import de.splatgames.aether.nodes.process.isolation.limit.IsolationLimits;
import de.splatgames.aether.nodes.process.isolation.IsolationResult;
import de.splatgames.aether.nodes.process.isolation.worker.LaunchWrapper;
import de.splatgames.aether.nodes.process.isolation.pool.PoolClosedException;
import de.splatgames.aether.nodes.process.isolation.pool.PoolStatistics;
import de.splatgames.aether.nodes.process.isolation.worker.WorkerFailure;
import de.splatgames.aether.nodes.process.isolation.worker.WorkerSpec;
import de.splatgames.aether.nodes.runtime.EvaluationResult;
import de.splatgames.aether.nodes.runtime.ExecutionLimits;
import de.splatgames.aether.nodes.runtime.capability.CapabilitySet;
import de.splatgames.aether.nodes.runtime.capability.GuestOutput;
import de.splatgames.aether.nodes.source.ResourceId;
import de.splatgames.aether.nodes.source.SourceMap;
import de.splatgames.aether.nodes.source.SourceUnit;
import de.splatgames.aether.nodes.source.text.SourceText;
import de.splatgames.aether.nodes.testkit.Golden;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.MethodOrderer;
import org.junit.jupiter.api.Order;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;
import org.junit.jupiter.api.TestMethodOrder;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertIterableEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Verifies all worker-backed computed-script routes with exactly one reused child JVM.
 *
 * <p>Only the cancellation test opens a pool of its own, because a worker that observes a cancellation is retired.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
@TestMethodOrder(MethodOrderer.OrderAnnotation.class)
@Timeout(value = 180, unit = TimeUnit.SECONDS)
class ConfIsolationTest {

    /**
     * Wait bound used by every asynchronous task observation.
     */
    private static final long FUTURE_WAIT_SECONDS = 60L;

    /**
     * Poll interval for asynchronous process teardown.
     */
    private static final long DEATH_POLL_MILLIS = 5L;

    /**
     * Maximum process-death polls spanning sixty seconds.
     */
    private static final int MAX_DEATH_POLLS = 12_000;

    /**
     * Default deterministic task budget.
     */
    @NotNull
    private static final IsolationBudget BUDGET = IsolationBudget.defaults()
            .withSteps(100_000)
            .withCallDepth(200);

    /**
     * Start, wall-clock and default budget limits of every pool the tests start.
     */
    @NotNull
    private static final IsolationLimits LIMITS = IsolationLimits.defaults()
            .withStartTimeout(Duration.ofSeconds(60))
            .withWallTime(Duration.ofSeconds(60))
            .withBudget(IsolationBudget.defaults().withCallDepth(50));

    /**
     * Captures worker launch count and private directory without changing the command.
     */
    @NotNull
    private final RecordingLaunchWrapper wrapper = new RecordingLaunchWrapper();

    /**
     * Child process ids that existed before this test class opened its pool.
     */
    @NotNull
    private Set<Long> before = Set.of();

    /**
     * Shared lazily started isolation facade.
     */
    @Nullable
    private ConfIsolation isolation;

    /**
     * Sole worker pid observed after the first task.
     */
    private long workerPid = -1L;

    @BeforeAll
    void openPool() {
        this.before = descendantPids();
        final WorkerSpec spec = ConfIsolation.spec()
                .limits(LIMITS)
                .launchWrapper(this.wrapper)
                .build();
        this.isolation = ConfIsolation.open(spec);
    }

    @AfterAll
    void closePoolAfterFailure() {
        if (this.isolation != null) {
            this.isolation.close();
        }
    }

    @Test
    @Order(0)
    @DisplayName("public isolation entry points reject null before starting a worker")
    @SuppressWarnings({"DataFlowIssue", "NullableProblems"})
    void rejectsNullPublicArguments() {
        final SourceMap sources = SourceMap.create(ConfScripts.LANGUAGE.sourceLimits());
        final SourceUnit script = sources.addRoot(
                SourceText.of("null.script", "let x = 1\n"), ResourceId.parse("mem:/null.script"));
        final Path path = Path.of("null.script");
        final StringBuilder output = new StringBuilder();
        final StringBuilder errors = new StringBuilder();

        assertAll(
                () -> assertThrows(NullPointerException.class, () -> ConfIsolation.open(null)),
                () -> assertThrows(NullPointerException.class, () -> this.isolation().submit(
                        null, bindings(), BUDGET, _ -> { }, sources, Cancellation.NONE)),
                () -> assertThrows(NullPointerException.class, () -> this.isolation().submit(
                        script, null, BUDGET, _ -> { }, sources, Cancellation.NONE)),
                () -> assertThrows(NullPointerException.class, () -> this.isolation().submit(
                        script, bindings(), null, _ -> { }, sources, Cancellation.NONE)),
                () -> assertThrows(NullPointerException.class, () -> this.isolation().submit(
                        script, bindings(), BUDGET, null, sources, Cancellation.NONE)),
                () -> assertThrows(NullPointerException.class, () -> this.isolation().submit(
                        script, bindings(), BUDGET, _ -> { }, null, Cancellation.NONE)),
                () -> assertThrows(NullPointerException.class, () -> this.isolation().submit(
                        script, bindings(), BUDGET, _ -> { }, sources, null)),
                () -> assertThrows(NullPointerException.class, () -> ConfIsolation.bindings(null)),
                () -> assertThrows(NullPointerException.class,
                        () -> this.isolation().check(null, path, output, errors)),
                () -> assertThrows(NullPointerException.class,
                        () -> this.isolation().check(path, null, output, errors)),
                () -> assertThrows(NullPointerException.class,
                        () -> this.isolation().check(path, path, null, errors)),
                () -> assertThrows(NullPointerException.class,
                        () -> this.isolation().check(path, path, output, null)),
                () -> assertThrows(NullPointerException.class, () -> ConfIsolation.main(null)),
                () -> assertEquals(0L, this.isolation().statistics().started()));
    }

    @Test
    @Order(1)
    @DisplayName("isolated results match in-process evaluation and start exactly one worker")
    void completesAndMatchesInProcessEvaluation() throws Exception {
        for (final String relative : List.of("ok/config.script", "ok/functions.script")) {
            final String text = corpus(relative);
            final Submitted submitted = this.submit(text, BUDGET);
            assertEquals(inProcess(text, BUDGET), completedValues(submitted.result()));
        }

        final Set<Long> workers = descendantPids().stream()
                .filter(pid -> !this.before.contains(pid))
                .collect(Collectors.toUnmodifiableSet());
        assertEquals(1, workers.size(), () -> "new descendant pids: " + workers);
        this.workerPid = workers.iterator().next();
        final Path directory = Objects.requireNonNull(this.wrapper.directory());
        assertAll(
                () -> assertEquals(1, this.wrapper.calls()),
                () -> assertTrue(Files.isDirectory(directory)),
                () -> assertEquals(1L, this.isolation().statistics().started()));
    }

    @Test
    @Order(2)
    @DisplayName("guest output is forwarded and print retains its argument")
    void forwardsPrintedOutput() throws Exception {
        final Submitted submitted = this.submit("let x = print(server.port)\n", BUDGET);

        assertEquals("8080\n", submitted.log());
        assertEquals(Map.of("x", 8080L), completedValues(submitted.result()));
    }

    @Test
    @Order(3)
    @DisplayName("worker guest failures render at the same host spans as in-process failures")
    void reportsGuestFailureAtHostSpans() throws Exception {
        for (final String text : List.of("let x = 1 + server.host\n", "let x = \n")) {
            final Submitted submitted = this.submit(text, BUDGET);
            assertInstanceOf(IsolationResult.GuestFailure.class, submitted.result());
            final String isolated = ConfScripts.LANGUAGE.render(
                    submitted.result().toDiagnostics(), submitted.sources());
            assertEquals(inProcessRendering(text, BUDGET), isolated);
        }
    }

    @Test
    @Order(4)
    @DisplayName("worker evaluation reports deterministic step, depth and cycle budgets")
    void reportsCooperativeBudgets() throws Exception {
        final Submitted steps = this.submit(
                "let fib(n) = if n < 2 then n else fib(n - 1) + fib(n - 2)\nlet x = fib(40)\n",
                BUDGET.withSteps(10_000));
        final Submitted depth = this.submit(
                "let f(n) = f(n + 1)\nlet x = f(0)\n", BUDGET);
        final Submitted cycle = this.submit("let a = a\n", BUDGET);
        final Submitted output = this.submit("let x = print(2)\n", BUDGET.withOutputChars(1));

        assertBudget(steps.result(), BudgetKind.STEPS, "AN0650");
        assertBudget(depth.result(), BudgetKind.CALL_DEPTH, "AN0651");
        assertBudget(cycle.result(), BudgetKind.CYCLE, "AN0658");
        assertBudget(output.result(), BudgetKind.OUTPUT, "AN0655");
    }

    @Test
    @Order(5)
    @DisplayName("the worker denies random capability access")
    void deniesRandomInTheWorker() throws Exception {
        final Submitted submitted = this.submit("let r = random(6)\n", BUDGET);

        assertInstanceOf(IsolationResult.GuestFailure.class, submitted.result());
        assertEquals(List.of("AN0659"), codes(submitted.result().toDiagnostics()));
    }

    @Test
    @Order(5)
    @DisplayName("cancelling a submitted computation produces a cancelled isolation result")
    void cancellationProducesCancelledOutcome() throws Exception {
        final SourceMap sources = SourceMap.create(ConfScripts.LANGUAGE.sourceLimits());
        final SourceUnit unit = sources.addRoot(SourceText.of("cancel.script", """
                let fib(n) = if n < 2 then n else fib(n - 1) + fib(n - 2)
                let talk(n) = if n < 1 then 0 else print(1000000000000000000) + talk(n - 1)
                let started = talk(500)
                let value = fib(45)
                """), ResourceId.parse("mem:/cancel.script"));
        // a worker sends its output in chunks, so this one is longer than a chunk and arrives while fib still runs
        final CompletableFuture<Void> running = new CompletableFuture<>();
        // a cancelled worker is retired, so this test must not use the shared pool, whose single worker is counted
        try (ConfIsolation own = ConfIsolation.open(ConfIsolation.spec().limits(LIMITS).build());
                CancellationSource cancellation = CancellationSource.create()) {
            final CompletableFuture<IsolationResult<JsonValue>> future = own.submit(
                    unit,
                    bindings(),
                    BUDGET.withSteps(100_000_000L).withCallDepth(10_000),
                    _ -> running.complete(null),
                    sources,
                    cancellation.token());
            CompletableFuture.anyOf(running, future).get(FUTURE_WAIT_SECONDS, TimeUnit.SECONDS);
            assertTrue(running.isDone(), () -> "the script ended without output: " + future.join());
            cancellation.cancel();

            final IsolationResult<JsonValue> result = future.get(FUTURE_WAIT_SECONDS, TimeUnit.SECONDS);

            assertInstanceOf(IsolationResult.Cancelled.class, result);
        }
    }

    @Test
    @Order(6)
    @DisplayName("foreign source maps are rejected locally and an empty script completes")
    void rejectsForeignSourceWithoutWorkerAndCompletesEmptyScript() throws Exception {
        final SourceMap expected = SourceMap.create(ConfScripts.LANGUAGE.sourceLimits());
        final SourceMap foreign = SourceMap.create(ConfScripts.LANGUAGE.sourceLimits());
        final SourceUnit unit = foreign.addRoot(
                SourceText.of("foreign.script", ""), ResourceId.parse("mem:/foreign.script"));
        final long started = this.isolation().statistics().started();

        assertThrows(IllegalArgumentException.class, () -> this.isolation().submit(
                unit, bindings(), BUDGET, _ -> { }, expected, Cancellation.NONE));
        assertEquals(started, this.isolation().statistics().started());
        assertTrue(completedValues(this.submit("", BUDGET).result()).isEmpty());
    }

    @Test
    @Order(7)
    @DisplayName("resolved configuration conversion keeps scalar leaves in order and skips a list")
    void convertsResolvedConfiguration() {
        final Layer source = Layer.of("test", 0);
        final ResolvedConfig resolved = LayeredConfig.builder()
                .set(source, ConfigPath.of("server", "port"), IntegerValue.of(8080L), null)
                .set(source, ConfigPath.of("server", "host"), StringValue.of("example.org"), null)
                .set(source, ConfigPath.of("debug"), BooleanValue.of(true), null)
                .set(source, ConfigPath.of("names"), ListValue.of(StringValue.of("ignored")), null)
                .build()
                .resolve()
                .configOrThrow();
        final Map<String, Object> converted = ConfScripts.bindings(ConfIsolation.bindings(resolved));

        assertIterableEquals(List.of("server.port", "server.host", "debug"), converted.keySet());
        assertEquals(Map.of(
                "server.port", 8080L,
                "server.host", "example.org",
                "debug", true), converted);
    }

    @Test
    @Order(7)
    @DisplayName("scalar paths that form the same dotted script name are rejected")
    void rejectsCollidingDottedBindings() {
        final Layer source = Layer.of("test", 0);
        final ResolvedConfig resolved = LayeredConfig.builder()
                .set(source, ConfigPath.of("a.b"), IntegerValue.of(1L), null)
                .set(source, ConfigPath.of("a", "b"), IntegerValue.of(2L), null)
                .build()
                .resolve()
                .configOrThrow();

        final IllegalArgumentException exception = assertThrows(
                IllegalArgumentException.class,
                () -> ConfIsolation.bindings(resolved));

        assertEquals("duplicate member name \"a.b\"", exception.getMessage());
    }

    @Test
    @Order(7)
    @DisplayName("command status classifies every settled isolation outcome without starting a worker")
    @SuppressWarnings({"DataFlowIssue", "NullableProblems"})
    void classifiesEverySettledOutcome() {
        final DiagnosticList empty = DiagnosticList.empty();

        assertAll(
                () -> assertEquals(0, ConfIsolation.exitStatus(
                        new IsolationResult.Completed<>(bindings(), empty), false)),
                () -> assertEquals(1, ConfIsolation.exitStatus(
                        new IsolationResult.Completed<>(bindings(), empty), true)),
                () -> assertEquals(1, ConfIsolation.exitStatus(
                        new IsolationResult.GuestFailure<JsonValue>(empty), false)),
                () -> assertEquals(1, ConfIsolation.exitStatus(
                        new IsolationResult.BudgetExceeded<JsonValue>(BudgetKind.ALLOCATION, empty), false)),
                () -> assertEquals(2, ConfIsolation.exitStatus(
                        new IsolationResult.LimitExceeded<JsonValue>(HardLimit.WALL_TIME, "limit"), false)),
                () -> assertEquals(2, ConfIsolation.exitStatus(new IsolationResult.Cancelled<JsonValue>(), false)),
                () -> assertEquals(2, ConfIsolation.exitStatus(new IsolationResult.WorkerFailed<JsonValue>(
                        WorkerFailure.EXITED, "worker exited", ""), false)),
                () -> assertThrows(NullPointerException.class, () -> ConfIsolation.exitStatus(null, false)));
    }

    @Test
    @Order(8)
    @DisplayName("the command route checks configuration and evaluates its script")
    void checksConfigurationAndScriptFiles() throws Exception {
        final Path root = Path.of("src/test/resources/examples/confscript-run");
        final Path config = root.resolve("app.conf");
        final Path script = root.resolve("derived.script");
        final StringBuilder out = new StringBuilder();
        final StringBuilder err = new StringBuilder();

        final int status = this.isolation().check(config, script, out, err);

        final String rendered = out.toString();
        assertAll(
                () -> assertEquals(0, status),
                () -> Golden.assertMatches(root.resolve("expected.out"), rendered),
                () -> assertTrue(rendered.endsWith("\n")),
                () -> assertEquals("", err.toString()));
    }

    @Test
    @Order(9)
    @DisplayName("configuration errors stop before another task can be submitted")
    void checkStopsAtConfigurationErrors(@TempDir @NotNull final Path directory) throws Exception {
        final Path config = Files.writeString(directory.resolve("app.conf"), """
                [server]
                hots = x
                """, StandardCharsets.UTF_8);
        final Path script = Files.writeString(
                directory.resolve("derived.script"), "let x = 1\n", StandardCharsets.UTF_8);
        final StringBuilder out = new StringBuilder();
        final StringBuilder err = new StringBuilder();
        final long started = this.isolation().statistics().started();

        final int status = this.isolation().check(config, script, out, err);

        assertAll(
                () -> assertEquals(1, status),
                () -> assertEquals("", out.toString()),
                () -> assertTrue(err.toString().contains("AN1040")),
                () -> assertEquals(started, this.isolation().statistics().started()));
    }

    @Test
    @Order(10)
    @DisplayName("command failures retain script diagnostics without advertising an unavailable explain command")
    void checkReportsGuestSyntaxAndLoadFailures(@TempDir @NotNull final Path directory) throws Exception {
        final Path config = Files.writeString(directory.resolve("app.conf"), """
                [server]
                host = example.org
                port = 8000
                """, StandardCharsets.UTF_8);
        final Path guest = Files.writeString(
                directory.resolve("guest.script"), "let x = random(3)\n", StandardCharsets.UTF_8);
        final Path syntax = Files.writeString(
                directory.resolve("syntax.script"), "let x = \n", StandardCharsets.UTF_8);
        final Path budget = Files.writeString(
                directory.resolve("budget.script"), "let f(n) = f(n + 1)\nlet x = f(0)\n", StandardCharsets.UTF_8);
        final StringBuilder guestOut = new StringBuilder();
        final StringBuilder guestErr = new StringBuilder();
        final StringBuilder syntaxOut = new StringBuilder();
        final StringBuilder syntaxErr = new StringBuilder();
        final StringBuilder budgetOut = new StringBuilder();
        final StringBuilder budgetErr = new StringBuilder();
        final StringBuilder missingOut = new StringBuilder();

        final int guestStatus = this.isolation().check(config, guest, guestOut, guestErr);
        final int syntaxStatus = this.isolation().check(config, syntax, syntaxOut, syntaxErr);
        final int budgetStatus = this.isolation().check(config, budget, budgetOut, budgetErr);
        final int missingStatus = this.isolation().check(
                config, directory.resolve("missing.script"), missingOut, new StringBuilder());

        assertAll(
                () -> assertEquals(1, guestStatus),
                () -> assertEquals("", guestOut.toString()),
                () -> assertTrue(guestErr.toString().contains("AN0659")),
                () -> assertFalse(guestErr.toString().contains("conf --explain"), guestErr::toString),
                () -> assertEquals(1, syntaxStatus),
                () -> assertEquals("", syntaxOut.toString()),
                () -> assertTrue(syntaxErr.toString().contains("AN0200")),
                () -> assertEquals(1, budgetStatus),
                () -> assertEquals("", budgetOut.toString()),
                () -> assertTrue(budgetErr.toString().contains("AN0651")),
                () -> assertEquals(1, missingStatus),
                () -> assertEquals("", missingOut.toString()));
    }

    @Test
    @Order(90)
    @DisplayName("one worker serves every task without recycling or failure")
    void oneWorkerServedEveryTask() {
        final PoolStatistics statistics = this.isolation().statistics();

        assertAll(
                () -> assertEquals(1L, statistics.started()),
                () -> assertEquals(0L, statistics.failed()),
                () -> assertEquals(0L, statistics.recycled()),
                () -> assertEquals(1, this.wrapper.calls()));
    }

    @Test
    @Order(100)
    @DisplayName("closing ends the worker, removes its directory and rejects later submissions")
    void closeEndsTheWorkerAndRemovesItsDirectory(@TempDir @NotNull final Path files) throws Exception {
        final ConfIsolation active = this.isolation();
        final Path workerDirectory = Objects.requireNonNull(this.wrapper.directory());
        assertTrue(this.workerPid > 0L, "worker pid was not recorded");

        active.close();
        final CountDownLatch pollDelay = new CountDownLatch(1);
        for (int attempt = 0; attempt < MAX_DEATH_POLLS && alive(this.workerPid); attempt++) {
            pollDelay.await(DEATH_POLL_MILLIS, TimeUnit.MILLISECONDS);
        }
        assertAll(
                () -> assertFalse(alive(this.workerPid), () -> "worker still alive: " + this.workerPid),
                () -> assertFalse(Files.exists(workerDirectory),
                        () -> "worker directory remains: " + workerDirectory),
                () -> assertEquals(0, active.statistics().workers()));

        active.close();
        final SourceMap sources = SourceMap.create(ConfScripts.LANGUAGE.sourceLimits());
        final SourceUnit unit = sources.addRoot(
                SourceText.of("closed.script", ""), ResourceId.parse("mem:/closed.script"));
        final CompletableFuture<IsolationResult<JsonValue>> rejected = active.submit(
                unit, bindings(), BUDGET, _ -> { }, sources, Cancellation.NONE);
        final ExecutionException exception = assertThrows(
                ExecutionException.class,
                () -> rejected.get(FUTURE_WAIT_SECONDS, TimeUnit.SECONDS));
        assertInstanceOf(PoolClosedException.class, exception.getCause());

        final Path config = Files.writeString(files.resolve("app.conf"), """
                [server]
                host = example.org
                port = 8000
                """, StandardCharsets.UTF_8);
        final Path script = Files.writeString(files.resolve("derived.script"), "let x = 1\n", StandardCharsets.UTF_8);
        final StringBuilder out = new StringBuilder();
        final StringBuilder err = new StringBuilder();
        final int status = active.check(config, script, out, err);

        assertAll(
                () -> assertEquals(2, status),
                () -> assertEquals("", out.toString()),
                () -> assertTrue(err.toString().startsWith("isolated evaluation was rejected: ")));
    }

    /**
     * Submits one in-memory script and waits with the class's explicit lifecycle bound.
     *
     * @param text complete script text
     * @param budget deterministic task budget
     * @return sources, settled result and output text
     * @throws Exception if the future fails or exceeds the bound
     */
    @NotNull
    private Submitted submit(@NotNull final String text, @NotNull final IsolationBudget budget) throws Exception {
        final SourceMap sources = SourceMap.create(ConfScripts.LANGUAGE.sourceLimits());
        final SourceUnit unit = sources.addRoot(
                SourceText.of("test.script", text), ResourceId.parse("mem:/test.script"));
        final StringBuffer log = new StringBuffer();
        final CompletableFuture<IsolationResult<JsonValue>> future = this.isolation().submit(
                unit, bindings(), budget, log::append, sources, Cancellation.NONE);
        final IsolationResult<JsonValue> result = future.get(FUTURE_WAIT_SECONDS, TimeUnit.SECONDS);
        return new Submitted(sources, result, log.toString());
    }

    /**
     * Evaluates one script in process with worker-equivalent bindings and limits.
     *
     * @param text complete script text
     * @param budget deterministic task budget
     * @return completed ordered values
     */
    @NotNull
    private static Map<String, Object> inProcess(@NotNull final String text,
            @NotNull final IsolationBudget budget) {
        final InProcess run = runInProcess(text, budget);
        if (!(run.result() instanceof final EvaluationResult.Completed<Map<String, Object>> completed)) {
            throw new AssertionError("in-process script did not complete: " + run.result());
        }
        return completed.value();
    }

    /**
     * Renders one in-process outcome for differential diagnostic comparison.
     *
     * @param text complete script text
     * @param budget deterministic task budget
     * @return complete rendered diagnostics
     */
    @NotNull
    private static String inProcessRendering(@NotNull final String text,
            @NotNull final IsolationBudget budget) {
        final InProcess run = runInProcess(text, budget);
        return ConfScripts.LANGUAGE.render(run.diagnostics(), run.sources());
    }

    /**
     * Compiles, runs and reports one script without process isolation.
     *
     * @param text complete script text
     * @param budget deterministic task budget
     * @return in-process observations
     */
    @NotNull
    private static InProcess runInProcess(@NotNull final String text,
            @NotNull final IsolationBudget budget) {
        final SourceMap sources = SourceMap.create(ConfScripts.LANGUAGE.sourceLimits());
        final SourceUnit unit = sources.addRoot(
                SourceText.of("test.script", text), ResourceId.parse("mem:/test.script"));
        final Diagnostics diagnostics = ConfScripts.LANGUAGE.newDiagnostics();
        final ConfScripts.Program program = ConfScripts.compile(
                unit, ConfScripts.bindings(bindings()), diagnostics, Cancellation.NONE);
        EvaluationResult<Map<String, Object>> result = null;
        if (program != null) {
            final ExecutionLimits limits = ExecutionLimits.RESTRICTIVE
                    .withMaxSteps(budget.steps())
                    .withMaxCallDepth(Math.min(budget.callDepth(), ExecutionLimits.MAX_CALL_DEPTH))
                    .withMaxAllocationUnits(budget.allocationUnits())
                    .withMaxOutputChars(budget.outputChars())
                    .withDeadline(null);
            final CapabilitySet capabilities = CapabilitySet.builder()
                    .grant(GuestOutput.class, GuestOutput.discarding())
                    .build();
            result = ConfScripts.run(program, limits, capabilities, Cancellation.NONE);
            ConfScripts.report(result, diagnostics);
        }
        return new InProcess(sources, result, diagnostics.finish());
    }

    /**
     * Decodes a successful worker object into ordered host values.
     *
     * @param result settled worker result
     * @return immutable ordered values
     */
    @NotNull
    private static Map<String, Object> completedValues(@NotNull final IsolationResult<JsonValue> result) {
        if (!(result instanceof final IsolationResult.Completed<JsonValue> completed)) {
            throw new AssertionError("isolated script did not complete: " + result);
        }
        if (!(completed.value() instanceof final JsonObject object)) {
            throw new AssertionError("isolated script returned non-object: " + completed.value());
        }
        return ConfScripts.bindings(object);
    }

    /**
     * Asserts one deterministic cooperative-budget result and exact diagnostic code.
     *
     * @param result settled worker result
     * @param kind expected exhausted budget
     * @param code expected diagnostic id
     */
    private static void assertBudget(@NotNull final IsolationResult<JsonValue> result,
            @NotNull final BudgetKind kind,
            @NotNull final String code) {
        final IsolationResult.BudgetExceeded<?> exceeded =
                assertInstanceOf(IsolationResult.BudgetExceeded.class, result);
        assertEquals(kind, exceeded.kind());
        assertEquals(List.of(code), codes(result.toDiagnostics()));
    }

    /**
     * Extracts diagnostic code ids in order.
     *
     * @param diagnostics finished diagnostics
     * @return immutable ordered ids
     */
    @NotNull
    private static List<String> codes(@NotNull final DiagnosticList diagnostics) {
        final List<String> result = new ArrayList<>();
        for (final Diagnostic diagnostic : diagnostics.all()) {
            result.add(diagnostic.code() == null ? "" : diagnostic.code().id());
        }
        return List.copyOf(result);
    }

    /**
     * Returns deterministic scalar task input in insertion order.
     *
     * @return ordered JSON object
     */
    @NotNull
    private static JsonObject bindings() {
        return JsonObject.builder()
                .put("server.host", "example.org")
                .put("server.port", 8080L)
                .put("debug", false)
                .build();
    }

    /**
     * Reads one committed computed-script corpus input.
     *
     * @param relative relative path below the corpus root
     * @return exact script text
     * @throws IOException if the file cannot be read
     */
    @NotNull
    private static String corpus(@NotNull final String relative) throws IOException {
        return Files.readString(
                Path.of("src/test/resources/examples/confscript").resolve(relative),
                StandardCharsets.UTF_8);
    }

    /**
     * Returns live descendant process ids owned by the current test JVM.
     *
     * @return immutable pid set
     */
    @NotNull
    @Unmodifiable
    private static Set<Long> descendantPids() {
        try (Stream<ProcessHandle> descendants = ProcessHandle.current().descendants()) {
            return descendants
                    .filter(ProcessHandle::isAlive)
                    .filter(process -> !isConsoleHost(process))
                    .map(ProcessHandle::pid)
                    .collect(Collectors.toUnmodifiableSet());
        }
    }

    /**
     * Reports whether a process is the console host that Windows starts next to every console program.
     *
     * @param process descendant process
     * @return whether the process belongs to Windows and is no worker
     */
    private static boolean isConsoleHost(@NotNull final ProcessHandle process) {
        return process.info().command()
                .map(command -> command.toLowerCase(Locale.ROOT).endsWith("\\conhost.exe"))
                .orElse(false);
    }

    /**
     * Reports whether one recorded process is still alive.
     *
     * @param pid operating-system process id
     * @return whether the process exists and is alive
     */
    private static boolean alive(final long pid) {
        return ProcessHandle.of(pid).map(ProcessHandle::isAlive).orElse(false);
    }

    /**
     * Returns the shared facade after the before-all lifecycle callback.
     *
     * @return open or closed facade owned by this test class
     */
    @NotNull
    private ConfIsolation isolation() {
        return Objects.requireNonNull(this.isolation, "isolation not initialized");
    }

    /**
     * Retains one host-side isolated task observation.
     *
     * @param sources source lineage used to decode diagnostics
     * @param result settled isolated result
     * @param log captured guest output
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record Submitted(@NotNull SourceMap sources,
            @NotNull IsolationResult<JsonValue> result,
            @NotNull String log) {
    }

    /**
     * Retains one in-process differential observation.
     *
     * @param sources source lineage
     * @param result optional evaluator result after successful compilation
     * @param diagnostics finished diagnostics
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record InProcess(@NotNull SourceMap sources,
            @Nullable EvaluationResult<Map<String, Object>> result,
            @NotNull DiagnosticList diagnostics) {
    }

    /**
     * Records the sole worker launch and its private argument-file directory.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class RecordingLaunchWrapper implements LaunchWrapper {

        /**
         * Number of worker launch commands observed.
         */
        @NotNull
        private final AtomicInteger calls = new AtomicInteger();

        /**
         * First worker-private directory inferred from its argument file.
         */
        @NotNull
        private final AtomicReference<Path> directory = new AtomicReference<>();

        /**
         * Creates an empty recorder.
         */
        private RecordingLaunchWrapper() {
        }

        /**
         * Records the argument-file parent and returns the exact launch command.
         *
         * @param command immutable Java executable and argument-file command
         * @return the same command instance
         */
        @NotNull
        @Override
        public List<String> wrap(@NotNull final List<String> command) {
            this.calls.incrementAndGet();
            final String argument = command.get(1);
            if (!argument.startsWith("@")) {
                throw new IllegalArgumentException("worker command has no argument file");
            }
            this.directory.compareAndSet(null, Objects.requireNonNull(
                    Path.of(argument.substring(1)).getParent()));
            return command;
        }

        /**
         * Returns the number of launch commands observed.
         *
         * @return non-negative launch count
         */
        private int calls() {
            return this.calls.get();
        }

        /**
         * Returns the first recorded worker-private directory.
         *
         * @return directory, or {@code null} before launch
         */
        @Nullable
        private Path directory() {
            return this.directory.get();
        }
    }
}
