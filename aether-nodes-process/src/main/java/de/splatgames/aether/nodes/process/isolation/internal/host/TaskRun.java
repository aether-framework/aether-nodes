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

import de.splatgames.aether.nodes.control.Cancellation;
import de.splatgames.aether.nodes.diagnostic.Diagnostic;
import de.splatgames.aether.nodes.diagnostic.DiagnosticList;
import de.splatgames.aether.nodes.diagnostic.code.CodeRegistry;
import de.splatgames.aether.nodes.diagnostic.message.Arg;
import de.splatgames.aether.nodes.json.JsonValue;
import de.splatgames.aether.nodes.json.codec.JsonCodec;
import de.splatgames.aether.nodes.json.codec.JsonDecodeException;
import de.splatgames.aether.nodes.json.rpc.RpcError;
import de.splatgames.aether.nodes.json.rpc.RpcErrorCodes;
import de.splatgames.aether.nodes.json.rpc.RpcException;
import de.splatgames.aether.nodes.json.rpc.endpoint.OutgoingRequest;
import de.splatgames.aether.nodes.process.isolation.IsolationCodes;
import de.splatgames.aether.nodes.process.isolation.IsolationProtocol;
import de.splatgames.aether.nodes.process.isolation.IsolationResult;
import de.splatgames.aether.nodes.process.isolation.internal.wire.IsolationWire;
import de.splatgames.aether.nodes.process.isolation.limit.HardLimit;
import de.splatgames.aether.nodes.process.isolation.worker.WorkerFailure;
import de.splatgames.aether.nodes.source.SourceUnit;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.function.Consumer;

/**
 * Executes one initialized standard worker task and projects its bounded wire result to the public result algebra.
 *
 * <p>The response races cancellation, deadline, process exit, and the supervisor's first protocol problem through the
 * shared wait loop. Worker diagnostics retain wire order; invalid or excess entries and log truncation append host
 * warnings afterwards. A reader-to-dispatcher log barrier ensures every log notification observed before the response
 * has reached the configured sink before this operation returns.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class TaskRun {

    /**
     * Bounded wait for reader-observed logs to finish ordered dispatch.
     */
    @NotNull
    private static final Duration LOG_BARRIER = Duration.ofSeconds(1);

    /**
     * Prevents construction of the static operation container.
     */
    private TaskRun() {
    }

    /**
     * Runs one already initialized task through its supervisor.
     *
     * @param <O> decoded output type
     * @param supervisor running standard-mode supervisor
     * @param params encoded run parameters
     * @param outputCodec host output decoder
     * @param sources host source keys used by diagnostic decoding
     * @param codes diagnostic code identity registry
     * @param log host log sink
     * @param deadline positive host deadline
     * @param cancellation host cancellation token
     * @return settled public result before final stderr replacement by the facade
     * @throws NullPointerException if an argument is {@code null}
     */
    @NotNull
    public static <O> IsolationResult<O> run(@NotNull final WorkerSupervisor supervisor,
            @NotNull final IsolationWire.RunParams params,
            @NotNull final JsonCodec<O> outputCodec,
            @NotNull final Map<String, SourceUnit> sources,
            @NotNull final CodeRegistry codes,
            @NotNull final Consumer<? super String> log,
            @NotNull final Duration deadline,
            @NotNull final Cancellation cancellation) {
        return runWithStats(
                supervisor,
                params,
                outputCodec,
                sources,
                codes,
                log,
                deadline,
                cancellation).result();
    }

    /**
     * Runs one initialized task and retains decoded worker statistics when a run result was received.
     *
     * @param <O> decoded output type
     * @param supervisor running standard-mode supervisor
     * @param params encoded run parameters
     * @param outputCodec host output decoder
     * @param sources host source keys used by diagnostic decoding
     * @param codes diagnostic code identity registry
     * @param log host log sink
     * @param deadline positive host deadline
     * @param cancellation host cancellation token
     * @return settled public result and optional worker statistics
     * @throws NullPointerException if an argument is {@code null}
     */
    @NotNull
    public static <O> Outcome<O> runWithStats(@NotNull final WorkerSupervisor supervisor,
            @NotNull final IsolationWire.RunParams params,
            @NotNull final JsonCodec<O> outputCodec,
            @NotNull final Map<String, SourceUnit> sources,
            @NotNull final CodeRegistry codes,
            @NotNull final Consumer<? super String> log,
            @NotNull final Duration deadline,
            @NotNull final Cancellation cancellation) {
        Objects.requireNonNull(supervisor, "supervisor");
        Objects.requireNonNull(params, "params");
        Objects.requireNonNull(outputCodec, "outputCodec");
        Objects.requireNonNull(sources, "sources");
        Objects.requireNonNull(codes, "codes");
        Objects.requireNonNull(log, "log");
        Objects.requireNonNull(deadline, "deadline");
        Objects.requireNonNull(cancellation, "cancellation");
        final HostLog hostLog = new HostLog(log, IsolationProtocol.MAX_LOG_CHARS);
        supervisor.installLog(hostLog);
        try {
            final long deadlineNanos = supervisor.deadlineAfter(deadline);
            final OutgoingRequest call;
            try {
                call = supervisor.request(IsolationProtocol.RUN, IsolationWire.RUN.encode(params));
            } catch (final IllegalStateException failure) {
                return new Outcome<>(supervisor.classifyRequestAfterClosure(failure).toResult(), null);
            }
            final WorkerSupervisor.WaitOutcome outcome = supervisor.await(
                    call.result(), deadlineNanos, cancellation);
            return switch (outcome) {
                case WorkerSupervisor.Desired desired -> completed(
                        desired.value(), params.deadlineMillis(), outputCodec, sources, codes, hostLog, supervisor);
                case WorkerSupervisor.RequestFailure failure -> new Outcome<>(failedRequest(failure.cause()), null);
                case WorkerSupervisor.WaitCancelled _ -> {
                    call.cancel();
                    yield new Outcome<>(new IsolationResult.Cancelled<>(), null);
                }
                case WorkerSupervisor.WaitDeadline _ -> {
                    call.cancel();
                    yield new Outcome<>(new IsolationResult.LimitExceeded<>(
                            HardLimit.WALL_TIME,
                            "the task did not finish within " + WorkerSupervisor.formatDuration(deadline)), null);
                }
                case WorkerSupervisor.WaitProblem observed ->
                        new Outcome<>(supervisor.classify(observed.event()).toResult(), null);
            };
        } finally {
            hostLog.close();
            supervisor.removeLog(hostLog);
        }
    }

    /**
     * Decodes one successful request value and appends host warnings after worker diagnostics.
     *
     * @param <O> decoded output type
     * @param value raw request result
     * @param deadlineMillis cooperative request deadline in milliseconds
     * @param outputCodec host output decoder
     * @param sources host source keys
     * @param codes diagnostic registry
     * @param hostLog bounded host log
     * @param supervisor active supervisor
     * @return projected public result
     */
    @NotNull
    private static <O> Outcome<O> completed(@NotNull final Object value,
            final long deadlineMillis,
            @NotNull final JsonCodec<O> outputCodec,
            @NotNull final Map<String, SourceUnit> sources,
            @NotNull final CodeRegistry codes,
            @NotNull final HostLog hostLog,
            @NotNull final WorkerSupervisor supervisor) {
        if (!(value instanceof JsonValue json)) {
            return new Outcome<>(workerFailure(
                    WorkerFailure.PROTOCOL_VIOLATION,
                    "the run response was not a JSON value"), null);
        }
        final IsolationWire.RunResult result;
        try {
            result = IsolationWire.RUN_RESULT.decode(json);
        } catch (final JsonDecodeException failure) {
            return new Outcome<>(workerFailure(
                    WorkerFailure.PROTOCOL_VIOLATION, decodeDetail(failure)), null);
        } catch (final RuntimeException failure) {
            return new Outcome<>(workerFailure(
                    WorkerFailure.PROTOCOL_VIOLATION,
                    "the run result could not be decoded: " + failureDetail(failure)), null);
        }
        supervisor.awaitLogsHandled(supervisor.logsReceived(), LOG_BARRIER);
        final DiagnosticList diagnostics = diagnostics(result, sources, codes, hostLog);
        final IsolationResult<O> projected = switch (result.status()) {
            case COMPLETED -> decodeOutput(result, outputCodec, diagnostics);
            case GUEST_FAILURE -> new IsolationResult.GuestFailure<>(diagnostics);
            case BUDGET_EXCEEDED -> new IsolationResult.BudgetExceeded<>(
                    Objects.requireNonNull(result.kind(), "budget kind"), diagnostics);
            case DEADLINE_EXCEEDED -> new IsolationResult.LimitExceeded<>(
                    HardLimit.WALL_TIME,
                    "the task stopped at its cooperative deadline of " + deadlineMillis + " ms");
        };
        return new Outcome<>(projected, result.stats());
    }

    /**
     * Decodes the completed value while containing a host codec mismatch as a task-boundary failure.
     *
     * @param <O> decoded output type
     * @param result completed wire result
     * @param outputCodec host output decoder
     * @param diagnostics decoded diagnostics
     * @return completed or task-bug result
     */
    @NotNull
    private static <O> IsolationResult<O> decodeOutput(@NotNull final IsolationWire.RunResult result,
            @NotNull final JsonCodec<O> outputCodec,
            @NotNull final DiagnosticList diagnostics) {
        try {
            final O output = Objects.requireNonNull(
                    outputCodec.decode(Objects.requireNonNull(result.value(), "completed value")),
                    "output codec returned null");
            return new IsolationResult.Completed<>(output, diagnostics);
        } catch (final RuntimeException failure) {
            return workerFailure(
                    WorkerFailure.TASK_BUG,
                    "the output codec rejected the worker's value: " + failureDetail(failure));
        }
    }

    /**
     * Decodes bounded diagnostics and appends invalid-content and log-truncation warnings.
     *
     * <p>The worker's own diagnostic cap count is informational protocol statistics, not invalid host input, and does
     * not produce an invalid-content warning.
     *
     * @param result wire result
     * @param sources host source keys
     * @param codes diagnostic registry
     * @param hostLog bounded host log
     * @return deterministic diagnostic list
     */
    @NotNull
    private static DiagnosticList diagnostics(@NotNull final IsolationWire.RunResult result,
            @NotNull final Map<String, SourceUnit> sources,
            @NotNull final CodeRegistry codes,
            @NotNull final HostLog hostLog) {
        final JsonCodec<Diagnostic> codec = IsolationProtocol.diagnosticCodec(sources, codes);
        final List<Diagnostic> decoded = new ArrayList<>();
        long rejected = 0L;
        final List<JsonValue> wire = result.diagnostics();
        final int admitted = Math.min(wire.size(), IsolationProtocol.MAX_DIAGNOSTICS);
        rejected = addSaturated(rejected, wire.size() - admitted);
        for (int index = 0; index < admitted; index++) {
            try {
                decoded.add(codec.decode(wire.get(index)));
            } catch (final JsonDecodeException ignored) {
                rejected = addSaturated(rejected, 1L);
            }
        }
        if (rejected > 0) {
            decoded.add(Diagnostic.builder(
                            IsolationCodes.INVALID_DIAGNOSTICS_DROPPED,
                            IsolationCodes.INVALID_DIAGNOSTICS_DROPPED.template().bind(
                                    Arg.count("count", rejected, "diagnostic", "diagnostics")))
                    .build());
        }
        final long logDropped = addSaturated(result.stats().logDropped(), hostLog.dropped());
        if (logDropped > 0) {
            decoded.add(Diagnostic.builder(
                            IsolationCodes.LOG_TRUNCATED,
                            IsolationCodes.LOG_TRUNCATED.template().bind(
                                    Arg.number("limit", IsolationProtocol.MAX_LOG_CHARS)))
                    .build());
        }
        return decoded.isEmpty() ? DiagnosticList.empty() : DiagnosticList.of(decoded);
    }

    /**
     * Maps one failed run response to a protocol, task-boundary, or supplied-source limit result.
     *
     * @param <O> output type retained by the result
     * @param failure request result failure
     * @return classified worker-failure or source-size limit result
     */
    @NotNull
    private static <O> IsolationResult<O> failedRequest(@NotNull final Throwable failure) {
        if (failure instanceof RpcException rpc) {
            final RpcError error = rpc.error();
            if (error.code() == IsolationProtocol.TASK_BUG) {
                return workerFailure(WorkerFailure.TASK_BUG, taskFailureDetail(error));
            }
            if (error.code() == RpcErrorCodes.REQUEST_CANCELLED) {
                return workerFailure(
                        WorkerFailure.PROTOCOL_VIOLATION,
                        "the worker cancelled a run the host did not cancel");
            }
            if (error.code() == RpcErrorCodes.INVALID_PARAMS && error.message().equals("source limit exceeded")) {
                return new IsolationResult.LimitExceeded<>(
                        HardLimit.SOURCE_SIZE,
                        "the worker rejected the supplied sources because a source limit was exceeded");
            }
            return workerFailure(
                    WorkerFailure.PROTOCOL_VIOLATION,
                    "unexpected error " + error.code() + ": " + error.message());
        }
        return workerFailure(
                WorkerFailure.PROTOCOL_VIOLATION,
                "the worker run request failed: " + failureDetail(failure));
    }

    /**
     * Decodes structured task-bug data, falling back to the protocol error message.
     *
     * @param error task-bug error
     * @return stable task failure detail
     */
    @NotNull
    private static String taskFailureDetail(@NotNull final RpcError error) {
        final JsonValue data = error.data();
        if (data == null) {
            return error.message();
        }
        try {
            final IsolationWire.TaskFailure failure = IsolationWire.TASK_FAILURE.decode(data);
            return failure.message() == null
                    ? failure.type()
                    : failure.type() + ": " + failure.message();
        } catch (final RuntimeException ignored) {
            return error.message();
        }
    }

    /**
     * Renders a JSON pointer before a decode reason.
     *
     * @param failure decode failure
     * @return stable pointer and reason
     */
    @NotNull
    private static String decodeDetail(@NotNull final JsonDecodeException failure) {
        return failure.path() + ": " + failure.reason();
    }

    /**
     * Creates a worker-failure result with provisional empty stderr.
     *
     * @param <O> output type retained by the result
     * @param failure worker failure kind
     * @param detail deterministic detail
     * @return worker-failure result
     */
    @NotNull
    private static <O> IsolationResult<O> workerFailure(@NotNull final WorkerFailure failure,
            @NotNull final String detail) {
        return new IsolationResult.WorkerFailed<>(failure, detail, "");
    }

    /**
     * Adds two non-negative values with saturation.
     *
     * @param left first value
     * @param right second value
     * @return saturated sum
     */
    private static long addSaturated(final long left, final long right) {
        return Long.MAX_VALUE - left < right ? Long.MAX_VALUE : left + right;
    }

    /**
     * Carries one projected result and worker statistics decoded from the same response.
     *
     * @param <O> output type
     * @param result settled public result
     * @param stats worker statistics, or {@code null} when no run result was decoded
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public record Outcome<O>(@NotNull IsolationResult<O> result, @Nullable IsolationWire.TaskStats stats) {

        /**
         * Rejects a missing result.
         *
         * @throws NullPointerException if {@code result} is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        public Outcome {
            Objects.requireNonNull(result, "result");
        }
    }

    /**
     * Renders a useful throwable message.
     *
     * @param failure failure to render
     * @return message or throwable binary class name
     */
    @NotNull
    private static String failureDetail(@NotNull final Throwable failure) {
        final String message = failure.getMessage();
        return message == null || message.isBlank() ? failure.getClass().getName() : message;
    }
}
