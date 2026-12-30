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

package de.splatgames.aether.nodes.process.isolation.worker;

import de.splatgames.aether.nodes.control.BudgetDimension;
import de.splatgames.aether.nodes.control.BudgetExceededException;
import de.splatgames.aether.nodes.control.Cancellation;
import de.splatgames.aether.nodes.control.CancellationSource;
import de.splatgames.aether.nodes.control.CancelledException;
import de.splatgames.aether.nodes.diagnostic.Diagnostic;
import de.splatgames.aether.nodes.diagnostic.code.CodeRegistry;
import de.splatgames.aether.nodes.json.JsonArray;
import de.splatgames.aether.nodes.json.JsonNull;
import de.splatgames.aether.nodes.json.JsonObject;
import de.splatgames.aether.nodes.json.JsonValue;
import de.splatgames.aether.nodes.json.codec.JsonCodec;
import de.splatgames.aether.nodes.json.rpc.RpcError;
import de.splatgames.aether.nodes.json.rpc.RpcErrorCodes;
import de.splatgames.aether.nodes.json.rpc.RpcException;
import de.splatgames.aether.nodes.json.rpc.endpoint.EndpointTermination;
import de.splatgames.aether.nodes.json.rpc.endpoint.IncomingRequest;
import de.splatgames.aether.nodes.json.rpc.endpoint.JsonRpcEndpoint;
import de.splatgames.aether.nodes.json.rpc.endpoint.RpcWork;
import de.splatgames.aether.nodes.json.rpc.transport.MessageTransport;
import de.splatgames.aether.nodes.process.isolation.IsolationProtocol;
import de.splatgames.aether.nodes.process.isolation.internal.wire.IsolationWire;
import de.splatgames.aether.nodes.process.isolation.internal.worker.TaskEnd;
import de.splatgames.aether.nodes.process.isolation.internal.worker.TaskLoader;
import de.splatgames.aether.nodes.process.isolation.internal.worker.WorkerArguments;
import de.splatgames.aether.nodes.process.isolation.internal.worker.WorkerTaskContext;
import de.splatgames.aether.nodes.process.isolation.limit.BudgetKind;
import de.splatgames.aether.nodes.process.isolation.task.IsolatedTask;
import de.splatgames.aether.nodes.source.SourceLimitException;
import de.splatgames.aether.nodes.source.SourceMap;
import de.splatgames.aether.nodes.source.SourceUnit;
import de.splatgames.aether.nodes.source.text.SourceText;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.io.IOException;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;

/**
 * Owns one protocol endpoint and serializes task loading and execution on a large-stack platform thread.
 *
 * <p>Worker state other than shutdown is confined to the evaluation executor. The endpoint dispatcher only decodes
 * parameters and schedules work, which avoids dispatcher-side state leaking when queued work is cancelled before start.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class WorkerServer {

    /**
     * Most stack frames printed for one exception of a task failure.
     *
     * @since 0.2.0
     */
    private static final int MAX_PRINTED_FRAMES = 64;

    /**
     * Most exceptions printed for one task failure, causes and suppressed ones included.
     *
     * @since 0.2.0
     */
    private static final int MAX_PRINTED_EXCEPTIONS = 16;

    /**
     * Transport owned by the endpoint after build and closed locally if build fails.
     */
    @NotNull
    private final MessageTransport transport;

    /**
     * Task loading strategy used by a standard worker.
     */
    @NotNull
    private final TaskLoader loader;

    /**
     * Optional custom protocol registration.
     */
    @Nullable
    private final WorkerMain custom;

    /**
     * Single large-stack evaluation executor.
     */
    @NotNull
    private final ThreadPoolExecutor evaluationExecutor;

    /**
     * Worker-wide shutdown cancellation source.
     */
    @NotNull
    private final CancellationSource shutdownSource = CancellationSource.create();

    /**
     * Endpoint assigned after handler registration and before start.
     */
    @Nullable
    private JsonRpcEndpoint endpoint;

    /**
     * Host-requested shutdown flag read on dispatcher and evaluation threads.
     */
    private volatile boolean shuttingDown;

    /**
     * Loaded task, confined to the evaluation thread.
     */
    @Nullable
    private IsolatedTask<Object, Object> task;

    /**
     * Initialization configuration, confined to the evaluation thread.
     */
    @NotNull
    private JsonValue config = JsonNull.INSTANCE;

    /**
     * Whether a virtual-machine failure made task execution unusable.
     */
    private boolean poisoned;

    /**
     * Creates a server and its not-yet-started evaluation executor.
     *
     * @param transport protocol transport
     * @param loader task loader
     * @param arguments parsed worker arguments
     * @param custom custom protocol main, or {@code null} for the standard protocol
     */
    private WorkerServer(@NotNull final MessageTransport transport,
            @NotNull final TaskLoader loader,
            @NotNull final WorkerArguments arguments,
            @Nullable final WorkerMain custom) {
        this.transport = transport;
        this.loader = loader;
        this.custom = custom;
        this.evaluationExecutor = new ThreadPoolExecutor(
                1,
                1,
                0,
                TimeUnit.MILLISECONDS,
                new LinkedBlockingQueue<>(),
                (final Runnable runnable) -> Thread.ofPlatform()
                        .name("aether-worker-eval")
                        .daemon(true)
                        .stackSize(arguments.evaluationStackBytes())
                        .unstarted(runnable));
    }

    /**
     * Runs one endpoint until peer closure or another termination reason.
     *
     * @param transport owned message transport
     * @param loader standard task loader
     * @param arguments parsed worker arguments
     * @param custom custom protocol main, or {@code null}
     * @return endpoint termination value
     * @throws NullPointerException if a required argument is {@code null}
     */
    @NotNull
    static EndpointTermination serve(@NotNull final MessageTransport transport,
            @NotNull final TaskLoader loader,
            @NotNull final WorkerArguments arguments,
            @Nullable final WorkerMain custom) {
        final WorkerServer server = new WorkerServer(
                Objects.requireNonNull(transport, "transport"),
                Objects.requireNonNull(loader, "loader"),
                Objects.requireNonNull(arguments, "arguments"),
                custom);
        return server.run();
    }

    /**
     * Builds, starts and joins the endpoint while guaranteeing bounded executor shutdown.
     *
     * @return endpoint termination value
     */
    @NotNull
    private EndpointTermination run() {
        try {
            final JsonRpcEndpoint.Builder builder = JsonRpcEndpoint.builder(this.transport)
                    .name("aether-worker")
                    .closeTimeout(Duration.ofMillis(100));
            builder.onRequest(IsolationProtocol.SHUTDOWN, this::shutdown);
            if (this.custom == null) {
                builder.onRequest(IsolationProtocol.INITIALIZE, this::initialize);
                builder.onRequest(IsolationProtocol.RUN, this::runTask);
            } else {
                this.custom.bindEvaluationExecutor(this.evaluationExecutor);
                this.custom.register(builder);
            }
            final JsonRpcEndpoint built = builder.build();
            this.endpoint = built;
            built.start();
            try {
                built.notify(IsolationProtocol.READY, IsolationWire.READY.encode(new IsolationWire.ReadyParams(
                        IsolationProtocol.PROTOCOL_VERSION,
                        ProcessHandle.current().pid(),
                        System.getProperty("java.version"))));
            } catch (final IllegalStateException ignored) {
                // Peer closure can terminate the endpoint immediately after start.
            }
            return built.termination().join();
        } finally {
            this.evaluationExecutor.shutdownNow();
            this.shutdownSource.close();
            if (this.endpoint == null) {
                try {
                    this.transport.close();
                } catch (final IOException ignored) {
                    // Registration failure remains authoritative.
                }
            }
            System.err.flush();
        }
    }

    /**
     * Marks the worker shutting down, cancels active task contexts and returns an empty result.
     *
     * @param request shutdown request
     * @return immediate empty-object work
     */
    @NotNull
    private RpcWork shutdown(@NotNull final IncomingRequest request) {
        this.shuttingDown = true;
        try {
            this.shutdownSource.cancel();
        } catch (final RuntimeException | Error ignored) {
            // Every listener was notified; shutdown acknowledgement must still be sent.
        }
        return RpcWork.result(JsonObject.empty());
    }

    /**
     * Decodes initialization on the dispatcher and schedules task loading on the evaluation thread.
     *
     * @param request initialization request
     * @return executor-backed asynchronous work
     */
    @NotNull
    private RpcWork initialize(@NotNull final IncomingRequest request) {
        final IsolationWire.InitializeParams params = request.params(IsolationWire.INITIALIZE);
        return RpcWork.async(
                cancellation -> this.initializeOnEvaluationThread(params),
                this.evaluationExecutor);
    }

    /**
     * Loads one task after checking the evaluation-thread-confined worker state.
     *
     * @param params decoded initialization parameters
     * @return empty capabilities object
     * @throws RpcException if worker state or task loading rejects initialization
     */
    @NotNull
    private JsonValue initializeOnEvaluationThread(@NotNull final IsolationWire.InitializeParams params) {
        if (this.shuttingDown) {
            throw new RpcException(RpcErrorCodes.INVALID_REQUEST, "worker is shutting down");
        }
        if (this.poisoned) {
            throw this.unusableWorker();
        }
        if (this.task != null) {
            throw new RpcException(RpcErrorCodes.INVALID_REQUEST, "worker is already initialized");
        }
        try {
            final IsolatedTask<?, ?> loaded = this.loader.load(params.task());
            this.storeTask(loaded);
            this.config = params.config();
            return JsonObject.builder().put("capabilities", JsonArray.empty()).build();
        } catch (final Throwable failure) {
            if (failure instanceof VirtualMachineError) {
                this.poisoned = true;
            }
            throw new RpcException(new RpcError(
                    IsolationProtocol.TASK_LOAD_FAILED,
                    "cannot load task \"" + params.task() + "\"",
                    failureData(failure)), failure);
        }
    }

    /**
     * Stores a wildcard task under the object bridge used only inside the worker boundary.
     *
     * @param loaded non-null loaded task
     * @throws NullPointerException if {@code loaded} is {@code null}
     */
    @SuppressWarnings("unchecked")
    private void storeTask(@NotNull final IsolatedTask<?, ?> loaded) {
        this.task = (IsolatedTask<Object, Object>) Objects.requireNonNull(loaded, "loaded");
    }

    /**
     * Decodes run parameters on the dispatcher and schedules evaluation on the dedicated executor.
     *
     * @param request task run request
     * @return executor-backed asynchronous work
     */
    @NotNull
    private RpcWork runTask(@NotNull final IncomingRequest request) {
        final IsolationWire.RunParams params = request.params(IsolationWire.RUN);
        return RpcWork.async(
                cancellation -> this.runOnEvaluationThread(params, cancellation),
                this.evaluationExecutor);
    }

    /**
     * Executes one task, finalizes its context and builds a bounded status result.
     *
     * @param params decoded run parameters
     * @param requestCancellation request and endpoint cancellation token
     * @return encoded status result
     * @throws RpcException if worker state, source limits or task execution rejects the run
     */
    @NotNull
    private JsonValue runOnEvaluationThread(@NotNull final IsolationWire.RunParams params,
            @NotNull final Cancellation requestCancellation) {
        if (this.shuttingDown) {
            throw new RpcException(RpcErrorCodes.INVALID_REQUEST, "worker is shutting down");
        }
        final IsolatedTask<Object, Object> currentTask = this.task;
        if (currentTask == null) {
            throw new RpcException(RpcErrorCodes.SERVER_NOT_INITIALIZED, "worker is not initialized");
        }
        if (this.poisoned) {
            throw this.unusableWorker();
        }
        final long started = System.nanoTime();
        final Cancellation cancellation;
        final Map<String, SourceUnit> sources;
        final WorkerTaskContext context;
        try {
            cancellation = Cancellation.anyOf(requestCancellation, this.shutdownSource.token());
            sources = buildSources(params.sources());
            final Duration deadline = effectiveDeadline(params.deadlineMillis());
            context = new WorkerTaskContext(
                    params.budget(),
                    deadline,
                    cancellation,
                    sources,
                    this.config,
                    this::sendLog);
        } catch (final Throwable failure) {
            throw this.preparationFailure(failure);
        }
        final RunOutcome outcome;
        try {
            outcome = this.execute(currentTask, params.input(), context, cancellation);
        } catch (final RuntimeException | Error failure) {
            finishAfterFailure(context, failure);
            throw failure;
        }
        try {
            context.finishRun();
        } catch (final Throwable failure) {
            throw this.taskBug(failure);
        }
        try {
            return this.encodeResult(outcome, context, sources, started);
        } catch (final RpcException failure) {
            throw failure;
        } catch (final Throwable failure) {
            throw this.taskBug(failure);
        }
    }

    /**
     * Converts a per-run setup failure without allowing it to reach the endpoint's generic error boundary.
     *
     * <p>Source-limit rejection makes the supplied run parameters invalid. Every other setup failure is treated as a
     * task bug so virtual-machine failures poison this worker before a protocol response is written.
     *
     * @param failure setup failure
     * @return structured invalid-parameters or task-bug exception
     */
    @NotNull
    private RpcException preparationFailure(@NotNull final Throwable failure) {
        if (failure instanceof SourceLimitException) {
            return new RpcException(RpcErrorCodes.INVALID_PARAMS, "source limit exceeded");
        }
        return this.taskBug(failure);
    }

    /**
     * Finishes a failed run without replacing its authoritative execution failure.
     *
     * @param context context to finish
     * @param executionFailure failure that will escape after finalization
     */
    private static void finishAfterFailure(@NotNull final WorkerTaskContext context,
            @NotNull final Throwable executionFailure) {
        try {
            context.finishRun();
        } catch (final Throwable finishFailure) {
            executionFailure.addSuppressed(finishFailure);
        }
    }

    /**
     * Runs codecs as task-bug boundaries and classifies only task-body outcomes.
     *
     * @param task loaded task
     * @param input raw input JSON
     * @param context per-run context
     * @param cancellation combined cancellation token
     * @return classified successful protocol outcome
     */
    @NotNull
    private RunOutcome execute(@NotNull final IsolatedTask<Object, Object> task,
            @NotNull final JsonValue input,
            @NotNull final WorkerTaskContext context,
            @NotNull final Cancellation cancellation) {
        final Object decoded;
        try {
            final JsonCodec<Object> inputCodec = Objects.requireNonNull(
                    task.inputCodec(), "IsolatedTask.inputCodec returned null");
            decoded = Objects.requireNonNull(
                    inputCodec.decode(input), "IsolatedTask.inputCodec.decode returned null");
        } catch (final Throwable failure) {
            throw this.taskBug(failure);
        }
        final Object value;
        try {
            value = task.run(decoded, context);
        } catch (final Throwable failure) {
            return this.classifyFailure(failure, context, cancellation);
        }
        if (context.outcomeFlag() != null) {
            return outcomeFromContext(context);
        }
        final Object checked;
        try {
            checked = Objects.requireNonNull(value, "IsolatedTask.run returned null");
        } catch (final Throwable failure) {
            throw this.taskBug(failure);
        }
        try {
            final JsonCodec<Object> outputCodec = Objects.requireNonNull(
                    task.outputCodec(), "IsolatedTask.outputCodec returned null");
            final JsonValue encoded = Objects.requireNonNull(
                    outputCodec.encode(checked), "IsolatedTask.outputCodec.encode returned null");
            return new RunOutcome(IsolationWire.RunStatus.COMPLETED, encoded, null);
        } catch (final Throwable failure) {
            throw this.taskBug(failure);
        }
    }

    /**
     * Classifies one thrown task failure in protocol precedence order.
     *
     * @param failure thrown value
     * @param context per-run context
     * @param cancellation combined cancellation token
     * @return guest or budget outcome when the throwable represents one
     */
    @NotNull
    private RunOutcome classifyFailure(@NotNull final Throwable failure,
            @NotNull final WorkerTaskContext context,
            @NotNull final Cancellation cancellation) {
        if (failure instanceof VirtualMachineError) {
            throw this.taskBug(failure);
        }
        if (failure instanceof TaskEnd || context.outcomeFlag() != null) {
            if (context.outcomeFlag() == null) {
                throw this.taskBug(failure);
            }
            return outcomeFromContext(context);
        }
        if (failure instanceof final BudgetExceededException exceeded) {
            return budgetOutcome(exceeded.dimension());
        }
        if (failure instanceof final CancelledException cancelled) {
            if (cancellation.isCancelled()) {
                throw cancelled;
            }
            throw this.taskBug(failure);
        }
        throw this.taskBug(failure);
    }

    /**
     * Converts a recorded context marker to a run outcome.
     *
     * @param context context carrying a non-null marker
     * @return guest-failure or budget-exceeded outcome
     */
    @NotNull
    private static RunOutcome outcomeFromContext(@NotNull final WorkerTaskContext context) {
        final IsolationWire.RunStatus status = Objects.requireNonNull(context.outcomeFlag(), "outcomeFlag");
        return new RunOutcome(status, null, context.outcomeKind());
    }

    /**
     * Maps a core budget dimension to a protocol status and optional kind.
     *
     * @param dimension exhausted core dimension
     * @return protocol run outcome
     */
    @NotNull
    private static RunOutcome budgetOutcome(@NotNull final BudgetDimension dimension) {
        return switch (dimension) {
            case STEPS -> new RunOutcome(IsolationWire.RunStatus.BUDGET_EXCEEDED, null, BudgetKind.STEPS);
            case DEPTH -> new RunOutcome(IsolationWire.RunStatus.BUDGET_EXCEEDED, null, BudgetKind.CALL_DEPTH);
            case SIZE -> new RunOutcome(IsolationWire.RunStatus.BUDGET_EXCEEDED, null, BudgetKind.ALLOCATION);
            case TIME -> new RunOutcome(IsolationWire.RunStatus.DEADLINE_EXCEEDED, null, null);
        };
    }

    /**
     * Encodes bounded diagnostics and statistics after the context has finished.
     *
     * @param outcome classified run outcome
     * @param context finished task context
     * @param sources ordered worker source mapping
     * @param started task start timestamp
     * @return encoded result object
     */
    @NotNull
    private JsonValue encodeResult(@NotNull final RunOutcome outcome,
            @NotNull final WorkerTaskContext context,
            @NotNull final Map<String, SourceUnit> sources,
            final long started) {
        final List<Diagnostic> all = context.diagnostics().finish().all();
        final int count = Math.min(all.size(), IsolationProtocol.MAX_DIAGNOSTICS);
        final JsonCodec<Diagnostic> codec = IsolationProtocol.diagnosticCodec(sources, CodeRegistry.empty());
        final List<JsonValue> diagnostics = new ArrayList<>(count);
        for (int index = 0; index < count; index++) {
            diagnostics.add(codec.encode(all.get(index)));
        }
        final long elapsed = Math.max(0, System.nanoTime() - started);
        final Runtime runtime = Runtime.getRuntime();
        final long heapUsed = Math.max(0, runtime.totalMemory() - runtime.freeMemory());
        final IsolationWire.TaskStats stats = new IsolationWire.TaskStats(
                elapsed,
                heapUsed,
                context.logDropped(),
                all.size() - count);
        return IsolationWire.RUN_RESULT.encode(new IsolationWire.RunResult(
                outcome.status(),
                outcome.value(),
                outcome.kind(),
                diagnostics,
                stats));
    }

    /**
     * Registers sources in host order in one fresh source map.
     *
     * @param wireSources decoded source records
     * @return ordered source-key mapping
     */
    @NotNull
    private static Map<String, SourceUnit> buildSources(@NotNull final List<IsolationWire.WireSource> wireSources) {
        final SourceMap map = SourceMap.create();
        final Map<String, SourceUnit> sources = new LinkedHashMap<>();
        for (final IsolationWire.WireSource source : wireSources) {
            sources.put(source.key(), map.addRoot(SourceText.of(source.name(), source.text())));
        }
        return sources;
    }

    /**
     * Computes the cooperative task deadline after reserving the host margin.
     *
     * @param deadlineMillis positive host allowance in milliseconds
     * @return positive effective duration
     */
    @NotNull
    private static Duration effectiveDeadline(final long deadlineMillis) {
        final long margin = IsolationProtocol.DEADLINE_MARGIN.toMillis();
        return Duration.ofMillis(deadlineMillis <= margin ? 1 : deadlineMillis - margin);
    }

    /**
     * Sends one log chunk as an endpoint notification.
     *
     * @param text non-empty bounded log text
     * @throws IllegalStateException if the endpoint has already terminated
     */
    private void sendLog(@NotNull final String text) {
        final JsonRpcEndpoint current = Objects.requireNonNull(this.endpoint, "endpoint");
        current.notify(IsolationProtocol.LOG, JsonObject.builder().put("text", text).build());
    }

    /**
     * Converts a task throwable to a protocol error and marks virtual-machine failures as poisonous.
     *
     * @param failure task failure
     * @return exception to throw to the endpoint boundary
     */
    @NotNull
    private RpcException taskBug(@NotNull final Throwable failure) {
        if (failure instanceof VirtualMachineError) {
            this.poisoned = true;
        }
        printTaskFailure(failure);
        final String type = failure.getClass().getName();
        return new RpcException(new RpcError(
                IsolationProtocol.TASK_BUG,
                "task failed: " + type,
                failureData(failure)), failure);
    }

    /**
     * Creates the stable poisoned-worker task error.
     *
     * @return protocol exception carrying an illegal-state failure shape
     */
    @NotNull
    private RpcException unusableWorker() {
        final IllegalStateException failure = new IllegalStateException(
                "worker is unusable after a VirtualMachineError");
        return new RpcException(new RpcError(
                IsolationProtocol.TASK_BUG,
                "task failed: " + IllegalStateException.class.getName(),
                failureData(failure)), failure);
    }

    /**
     * Builds bounded throwable type and optional message data.
     *
     * @param failure throwable to describe
     * @return structured protocol data
     */
    @NotNull
    private static JsonValue failureData(@NotNull final Throwable failure) {
        return IsolationWire.TASK_FAILURE.encode(new IsolationWire.TaskFailure(
                failure.getClass().getName(),
                boundedFailureMessage(failure)));
    }

    /**
     * Reads and bounds a throwable message without trusting an override to succeed.
     *
     * @param failure throwable to inspect
     * @return bounded message, or {@code null}
     */
    @Nullable
    private static String boundedFailureMessage(@NotNull final Throwable failure) {
        final String message;
        try {
            message = failure.getMessage();
        } catch (final Throwable ignored) {
            return null;
        }
        if (message == null || message.length() <= IsolationProtocol.MAX_MESSAGE_CHARS) {
            return message;
        }
        int end = IsolationProtocol.MAX_MESSAGE_CHARS;
        if (Character.isHighSurrogate(message.charAt(end - 1))
                && Character.isLowSurrogate(message.charAt(end))) {
            end--;
        }
        return message.substring(0, end);
    }

    /**
     * Prints a task failure to stderr by exception classes and stack frames only, while keeping error reporting from
     * replacing the protocol error.
     *
     * <p>The error stream of the worker is the host's stream, and a task may hold values that must not reach it, so no
     * exception message is printed. The class of each cause follows as {@code caused by} and of each suppressed
     * exception as {@code suppressed}, bounded and safe against cycles. The language server writes its own log the same
     * way in {@code de.splatgames.aether.nodes.lsp.internal.FailureLog}; the two modules cannot share the code. The
     * protocol error keeps the bounded message, because the host decides what it shows.
     *
     * @param failure task throwable
     */
    private static void printTaskFailure(@NotNull final Throwable failure) {
        try {
            final StringBuilder text = new StringBuilder("task failed: ").append(failure.getClass().getName())
                    .append('\n');
            final Set<Throwable> seen = Collections.newSetFromMap(new IdentityHashMap<>());
            seen.add(failure);
            appendFrames(text, failure, "");
            appendRelated(text, failure, "", seen, new int[] {MAX_PRINTED_EXCEPTIONS - 1});
            System.err.print(text);
            System.err.flush();
        } catch (final Throwable ignored) {
            // The protocol error remains authoritative even for a hostile Throwable override.
        }
    }

    /**
     * Appends the suppressed exceptions and the cause of one printed exception, depth first.
     *
     * @param text failure text under construction
     * @param failure exception whose relatives are appended
     * @param indent indentation of the exception
     * @param seen exceptions already appended
     * @param budget remaining number of exceptions that may be appended
     * @since 0.2.0
     */
    private static void appendRelated(@NotNull final StringBuilder text,
                                      @NotNull final Throwable failure,
                                      @NotNull final String indent,
                                      @NotNull final Set<Throwable> seen,
                                      @NotNull final int[] budget) {
        for (final Throwable suppressed : failure.getSuppressed()) {
            appendException(text, suppressed, indent + "\t", "suppressed ", seen, budget);
        }
        final Throwable cause = failure.getCause();
        if (cause != null) {
            appendException(text, cause, indent, "caused by ", seen, budget);
        }
    }

    /**
     * Appends one related exception and its relatives unless it was appended before or the budget is spent.
     *
     * @param text failure text under construction
     * @param failure related exception
     * @param indent indentation of the exception
     * @param prefix {@code caused by } or {@code suppressed }
     * @param seen exceptions already appended
     * @param budget remaining number of exceptions that may be appended
     * @since 0.2.0
     */
    private static void appendException(@NotNull final StringBuilder text,
                                        @NotNull final Throwable failure,
                                        @NotNull final String indent,
                                        @NotNull final String prefix,
                                        @NotNull final Set<Throwable> seen,
                                        @NotNull final int[] budget) {
        if (!seen.add(failure)) {
            text.append(indent).append(prefix).append(failure.getClass().getName()).append(" (repeated)\n");
            return;
        }
        if (budget[0] <= 0) {
            text.append(indent).append("... further exceptions omitted\n");
            return;
        }
        budget[0]--;
        text.append(indent).append(prefix).append(failure.getClass().getName()).append('\n');
        appendFrames(text, failure, indent);
        appendRelated(text, failure, indent, seen, budget);
    }

    /**
     * Appends the stack frames of one exception, at most {@link #MAX_PRINTED_FRAMES} of them.
     *
     * @param text failure text under construction
     * @param failure exception whose frames are appended
     * @param indent indentation of the exception
     * @since 0.2.0
     */
    private static void appendFrames(@NotNull final StringBuilder text,
                                     @NotNull final Throwable failure,
                                     @NotNull final String indent) {
        final StackTraceElement[] frames = failure.getStackTrace();
        final int shown = Math.min(frames.length, MAX_PRINTED_FRAMES);
        for (int index = 0; index < shown; index++) {
            text.append(indent).append("\tat ").append(frames[index]).append('\n');
        }
        if (frames.length > shown) {
            text.append(indent).append("\t... ").append(frames.length - shown).append(" more frames\n");
        }
    }

    /**
     * Carries a status and its two mutually exclusive optional members between evaluation and encoding.
     *
     * @param status protocol result status
     * @param value completed task value, or {@code null}
     * @param kind exceeded cooperative limit, or {@code null}
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record RunOutcome(@NotNull IsolationWire.RunStatus status,
            @Nullable JsonValue value,
            @Nullable BudgetKind kind) {

        /**
         * Enforces the same status-member relationship as the public wire result.
         *
         * @throws NullPointerException if {@code status} is {@code null}
         * @throws IllegalArgumentException if value or kind presence conflicts with {@code status}
         */
        @SuppressWarnings("RequireJavadocComplete")
        private RunOutcome {
            Objects.requireNonNull(status, "status");
            if ((status == IsolationWire.RunStatus.COMPLETED) != (value != null)) {
                throw new IllegalArgumentException("completed outcome requires exactly one value");
            }
            if ((status == IsolationWire.RunStatus.BUDGET_EXCEEDED) != (kind != null)) {
                throw new IllegalArgumentException("budget outcome requires exactly one kind");
            }
        }
    }
}
