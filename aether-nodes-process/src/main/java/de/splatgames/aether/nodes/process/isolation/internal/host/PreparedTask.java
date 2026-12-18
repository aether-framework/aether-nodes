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

import de.splatgames.aether.nodes.json.Json;
import de.splatgames.aether.nodes.json.JsonArray;
import de.splatgames.aether.nodes.json.JsonLimits;
import de.splatgames.aether.nodes.json.JsonObject;
import de.splatgames.aether.nodes.json.JsonValue;
import de.splatgames.aether.nodes.json.codec.JsonCodec;
import de.splatgames.aether.nodes.process.isolation.IsolationResult;
import de.splatgames.aether.nodes.process.isolation.internal.wire.IsolationWire;
import de.splatgames.aether.nodes.process.isolation.internal.worker.TaskLoader;
import de.splatgames.aether.nodes.process.isolation.limit.HardLimit;
import de.splatgames.aether.nodes.process.isolation.limit.IsolationBudget;
import de.splatgames.aether.nodes.process.isolation.task.IsolatedTask;
import de.splatgames.aether.nodes.process.isolation.task.TaskOptions;
import de.splatgames.aether.nodes.process.isolation.worker.WorkerFailure;
import de.splatgames.aether.nodes.process.isolation.worker.WorkerSpec;
import de.splatgames.aether.nodes.source.SourceMap;
import de.splatgames.aether.nodes.source.SourceUnit;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.time.Duration;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * Holds caller-thread encoding and protocol preflight shared by fresh and pooled workers.
 *
 * <p>Preparation performs no class-path lookup and launches no process. Input-codec exceptions remain caller failures,
 * while frame-size and parser-depth rejection is retained as an isolation result value.
 *
 * @param <O> decoded output type
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class PreparedTask<O> {

    /**
     * Conservative envelope allowance for the encoded JSON-RPC request around protocol parameters.
     */
    private static final int RPC_ENVELOPE_ALLOWANCE = 256;

    /**
     * Maximum open-container depth accepted by the standard worker endpoint.
     */
    private static final int WORKER_JSON_MAX_DEPTH = JsonLimits.defaults().maxDepth();

    /**
     * Registry key or task binary name.
     */
    @NotNull
    private final String taskKey;

    /**
     * Exact immutable initialization configuration.
     */
    @NotNull
    private final JsonValue config;

    /**
     * Exact deterministic configuration text used for pooled-worker binding.
     */
    @NotNull
    private final String configText;

    /**
     * Fully encoded run parameters.
     */
    @NotNull
    private final IsolationWire.RunParams params;

    /**
     * Effective per-run deadline.
     */
    @NotNull
    private final Duration deadline;

    /**
     * Host output decoder.
     */
    @NotNull
    private final JsonCodec<O> outputCodec;

    /**
     * Original task options supplying sources, codes and log sink.
     */
    @NotNull
    private final TaskOptions options;

    /**
     * Caller-thread preflight failure, or {@code null} when launch may proceed.
     */
    @Nullable
    private final IsolationResult<O> preflightFailure;

    /**
     * Captures one complete prepared task.
     *
     * @param taskKey task selector
     * @param config immutable task configuration
     * @param configText exact serialized configuration
     * @param params encoded run parameters
     * @param deadline effective run deadline
     * @param outputCodec host output decoder
     * @param options task options
     * @param preflightFailure optional preflight result
     */
    private PreparedTask(@NotNull final String taskKey,
            @NotNull final JsonValue config,
            @NotNull final String configText,
            @NotNull final IsolationWire.RunParams params,
            @NotNull final Duration deadline,
            @NotNull final JsonCodec<O> outputCodec,
            @NotNull final TaskOptions options,
            @Nullable final IsolationResult<O> preflightFailure) {
        this.taskKey = taskKey;
        this.config = config;
        this.configText = configText;
        this.params = params;
        this.deadline = deadline;
        this.outputCodec = outputCodec;
        this.options = options;
        this.preflightFailure = preflightFailure;
    }

    /**
     * Validates that every selected source belongs to the caller's source map.
     *
     * @param selected selected option sources
     * @param sources caller source map
     * @throws NullPointerException if an argument is {@code null}
     * @throws IllegalArgumentException if a selected unit belongs to another map
     */
    public static void validateSources(@NotNull final Map<String, SourceUnit> selected,
            @NotNull final SourceMap sources) {
        Objects.requireNonNull(selected, "selected");
        Objects.requireNonNull(sources, "sources");
        for (final Map.Entry<String, SourceUnit> entry : selected.entrySet()) {
            if (entry.getValue().map() != sources) {
                throw new IllegalArgumentException(
                        "source " + entry.getKey() + " does not belong to the supplied source map");
            }
        }
    }

    /**
     * Instantiates a class once and captures its non-null host codecs.
     *
     * @param <I> task input type
     * @param <T> task output type
     * @param taskClass task class
     * @return typed codec pair
     * @throws NullPointerException if {@code taskClass} is {@code null}
     * @throws IllegalArgumentException if loading, construction, or codec access fails
     */
    @NotNull
    @SuppressWarnings("unchecked")
    public static <I, T> HostCodecs<I, T> hostCodecs(@NotNull final Class<? extends IsolatedTask<I, T>> taskClass) {
        Objects.requireNonNull(taskClass, "taskClass");
        final ClassLoader ownLoader = taskClass.getClassLoader();
        final ClassLoader loader = ownLoader == null ? ClassLoader.getSystemClassLoader() : ownLoader;
        try {
            final IsolatedTask<I, T> task = (IsolatedTask<I, T>) TaskLoader.reflective(loader)
                    .load(taskClass.getName());
            return new HostCodecs<>(
                    Objects.requireNonNull(task.inputCodec(), "input codec"),
                    Objects.requireNonNull(task.outputCodec(), "output codec"));
        } catch (final Throwable failure) {
            throw new IllegalArgumentException(
                    "task class " + taskClass.getName() + " cannot be used in the host: "
                            + failureDetail(failure),
                    failure);
        }
    }

    /**
     * Encodes and bounds one task before any class-path lookup or process launch.
     *
     * @param <I> input type
     * @param <T> output type
     * @param spec worker specification
     * @param taskKey non-empty task selector
     * @param inputCodec host input encoder
     * @param outputCodec host output decoder
     * @param input task input
     * @param options task options
     * @return immutable prepared task
     * @throws NullPointerException if an argument or encoded input is {@code null}
     * @throws IllegalArgumentException if {@code taskKey} is empty
     * @throws RuntimeException if input encoding fails
     */
    @NotNull
    public static <I, T> PreparedTask<T> prepare(@NotNull final WorkerSpec spec,
            @NotNull final String taskKey,
            @NotNull final JsonCodec<I> inputCodec,
            @NotNull final JsonCodec<T> outputCodec,
            @NotNull final I input,
            @NotNull final TaskOptions options) {
        Objects.requireNonNull(spec, "spec");
        Objects.requireNonNull(taskKey, "taskKey");
        Objects.requireNonNull(inputCodec, "inputCodec");
        Objects.requireNonNull(outputCodec, "outputCodec");
        Objects.requireNonNull(input, "input");
        Objects.requireNonNull(options, "options");
        if (taskKey.isEmpty()) {
            throw new IllegalArgumentException("taskKey must not be empty");
        }
        final JsonValue encodedInput = Objects.requireNonNull(
                inputCodec.encode(input), "input codec returned null");
        final Duration deadline = options.deadline() == null
                ? spec.limits().wallTime()
                : options.deadline();
        final IsolationBudget budget = options.budget() == null
                ? spec.limits().budget()
                : options.budget();
        final IsolationWire.RunParams params = new IsolationWire.RunParams(
                encodedInput,
                Objects.requireNonNull(budget, "budget"),
                ceilMillis(Objects.requireNonNull(deadline, "deadline")),
                wireSources(options.sources()));
        final JsonValue config = options.config();
        final JsonValue initialize = IsolationWire.INITIALIZE.encode(
                new IsolationWire.InitializeParams(taskKey, config));
        final IsolationResult<T> failure = requestSizeFailure(
                params, initialize, spec.limits().maxFrameBytes());
        return new PreparedTask<>(
                taskKey,
                config,
                Json.write(config),
                params,
                deadline,
                outputCodec,
                options,
                failure);
    }

    /**
     * Returns the task selector sent during worker initialization.
     *
     * @return non-empty registry key or task binary name
     */
    @NotNull
    public String taskKey() {
        return this.taskKey;
    }

    /**
     * Returns the immutable task configuration sent during initialization.
     *
     * @return task configuration
     */
    @NotNull
    public JsonValue config() {
        return this.config;
    }

    /**
     * Returns the exact deterministic configuration serialization used for pool binding.
     *
     * @return exact JSON configuration text
     */
    @NotNull
    public String configText() {
        return this.configText;
    }

    /**
     * Returns the fully encoded run parameters.
     *
     * @return immutable wire parameters
     */
    @NotNull
    public IsolationWire.RunParams params() {
        return this.params;
    }

    /**
     * Returns the effective run deadline selected from options or worker limits.
     *
     * @return positive deadline
     */
    @NotNull
    public Duration deadline() {
        return this.deadline;
    }

    /**
     * Returns the host output decoder.
     *
     * @return configured decoder
     */
    @NotNull
    public JsonCodec<O> outputCodec() {
        return this.outputCodec;
    }

    /**
     * Returns options supplying source ownership, code registry and log sink.
     *
     * @return original immutable task options
     */
    @NotNull
    public TaskOptions options() {
        return this.options;
    }

    /**
     * Returns a caller-thread frame or nesting rejection.
     *
     * @return preflight result, or {@code null} when launch may proceed
     */
    @Nullable
    public IsolationResult<O> preflightFailure() {
        return this.preflightFailure;
    }

    /**
     * Selects graceful protocol shutdown for outcomes that did not require an immediate host kill.
     *
     * @param result settled result
     * @return whether to request graceful shutdown
     * @throws NullPointerException if {@code result} is {@code null}
     */
    public static boolean graceful(@NotNull final IsolationResult<?> result) {
        Objects.requireNonNull(result, "result");
        if (result instanceof IsolationResult.LimitExceeded<?> exceeded) {
            return exceeded.limit() != HardLimit.FRAME_SIZE;
        }
        if (result instanceof IsolationResult.WorkerFailed<?> failed) {
            return failed.failure() != WorkerFailure.PROTOCOL_VIOLATION
                    && failed.failure() != WorkerFailure.UNRESPONSIVE;
        }
        return true;
    }

    /**
     * Replaces provisional worker-failure stderr after teardown.
     *
     * @param <T> output type
     * @param result pre-teardown result
     * @param stderrTail final bounded stderr tail
     * @return unchanged non-worker result or copied worker failure
     * @throws NullPointerException if an argument is {@code null}
     */
    @NotNull
    public static <T> IsolationResult<T> finalStderr(@NotNull final IsolationResult<T> result,
            @NotNull final String stderrTail) {
        Objects.requireNonNull(result, "result");
        Objects.requireNonNull(stderrTail, "stderrTail");
        if (result instanceof IsolationResult.WorkerFailed<?> failed) {
            return new IsolationResult.WorkerFailed<>(failed.failure(), failed.detail(), stderrTail);
        }
        return result;
    }

    /**
     * Converts selected host sources to deterministic wire records.
     *
     * @param selected selected source mapping
     * @return immutable wire source list
     */
    @NotNull
    private static List<IsolationWire.WireSource> wireSources(@NotNull final Map<String, SourceUnit> selected) {
        final List<IsolationWire.WireSource> wire = new ArrayList<>(selected.size());
        for (final Map.Entry<String, SourceUnit> entry : selected.entrySet()) {
            final SourceUnit unit = entry.getValue();
            wire.add(new IsolationWire.WireSource(
                    entry.getKey(), unit.name(), unit.text().asString()));
        }
        return List.copyOf(wire);
    }

    /**
     * Rejects requests that exceed the worker frame or JSON nesting limits before launch.
     *
     * @param <T> output type retained by a failure
     * @param params run parameters
     * @param initialize encoded initialization parameters
     * @param maxFrameBytes configured frame limit
     * @return frame-size result, or {@code null} when both requests fit the worker parser
     */
    @Nullable
    private static <T> IsolationResult<T> requestSizeFailure(@NotNull final IsolationWire.RunParams params,
            @NotNull final JsonValue initialize,
            final int maxFrameBytes) {
        final long initializeBytes = Json.writeUtf8(initialize).length + (long) RPC_ENVELOPE_ALLOWANCE;
        if (initializeBytes > maxFrameBytes) {
            return new IsolationResult.LimitExceeded<>(
                    HardLimit.FRAME_SIZE,
                    "the initialize request needs " + initializeBytes
                            + " bytes; the frame limit is " + maxFrameBytes + " bytes");
        }
        final JsonValue run = IsolationWire.RUN.encode(params);
        final long runBytes = Json.writeUtf8(run).length + (long) RPC_ENVELOPE_ALLOWANCE;
        if (runBytes > maxFrameBytes) {
            return new IsolationResult.LimitExceeded<>(
                    HardLimit.FRAME_SIZE,
                    "the run request needs " + runBytes
                            + " bytes; the frame limit is " + maxFrameBytes + " bytes");
        }
        if (exceedsWorkerJsonDepth(initialize)) {
            return nestingFailure("initialize");
        }
        if (exceedsWorkerJsonDepth(run)) {
            return nestingFailure("run");
        }
        return null;
    }

    /**
     * Detects JSON nesting that the standard worker would reject before it can correlate the request.
     *
     * @param parameters encoded object-valued request parameters
     * @return {@code true} when the enclosing request exceeds the worker parser's nesting bound
     */
    private static boolean exceedsWorkerJsonDepth(@NotNull final JsonValue parameters) {
        final ArrayDeque<JsonDepth> pending = new ArrayDeque<>();
        pending.addLast(new JsonDepth(parameters, 2));
        while (!pending.isEmpty()) {
            final JsonDepth current = pending.removeLast();
            final JsonValue value = current.value();
            if (value instanceof JsonArray array) {
                if (current.depth() > WORKER_JSON_MAX_DEPTH) {
                    return true;
                }
                for (final JsonValue element : array.elements()) {
                    pending.addLast(new JsonDepth(element, current.depth() + 1));
                }
            } else if (value instanceof JsonObject object) {
                if (current.depth() > WORKER_JSON_MAX_DEPTH) {
                    return true;
                }
                for (final JsonValue element : object.members().values()) {
                    pending.addLast(new JsonDepth(element, current.depth() + 1));
                }
            }
        }
        return false;
    }

    /**
     * Creates one deterministic nested-request limit result.
     *
     * @param <T> output type retained by the result
     * @param request request method role
     * @return frame-size limit result explaining the worker parser bound
     */
    @NotNull
    private static <T> IsolationResult<T> nestingFailure(@NotNull final String request) {
        return new IsolationResult.LimitExceeded<>(
                HardLimit.FRAME_SIZE,
                "the " + request + " request exceeds the worker JSON nesting limit of " + WORKER_JSON_MAX_DEPTH);
    }

    /**
     * Converts a positive nanosecond duration to at least one ceiling millisecond.
     *
     * @param duration positive nanosecond-representable duration
     * @return positive ceiling milliseconds
     */
    private static long ceilMillis(@NotNull final Duration duration) {
        final long nanos = duration.toNanos();
        return Math.max(1L, nanos / 1_000_000L + (nanos % 1_000_000L == 0 ? 0L : 1L));
    }

    /**
     * Renders a useful failure detail.
     *
     * @param failure failure to render
     * @return message or throwable binary class name
     */
    @NotNull
    private static String failureDetail(@NotNull final Throwable failure) {
        final String message = failure.getMessage();
        return message == null || message.isBlank() ? failure.getClass().getName() : message;
    }

    /**
     * Holds host-side task codecs after one validated reflective construction.
     *
     * @param <I> task input type
     * @param <T> task output type
     * @param input host input encoder
     * @param output host output decoder
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public record HostCodecs<I, T>(@NotNull JsonCodec<I> input, @NotNull JsonCodec<T> output) {

        /**
         * Rejects missing codecs.
         *
         * @throws NullPointerException if a codec is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        public HostCodecs {
            Objects.requireNonNull(input, "input");
            Objects.requireNonNull(output, "output");
        }
    }

    /**
     * Carries one JSON value and its enclosing open-container depth during an iterative walk.
     *
     * @param value JSON value to inspect
     * @param depth number of enclosing and self open containers
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record JsonDepth(@NotNull JsonValue value, int depth) {

        /**
         * Rejects a Java-null value and a non-positive container depth.
         *
         * @throws NullPointerException if {@code value} is {@code null}
         * @throws IllegalArgumentException if {@code depth} is not positive
         */
        @SuppressWarnings("RequireJavadocComplete")
        private JsonDepth {
            Objects.requireNonNull(value, "value");
            if (depth < 1) {
                throw new IllegalArgumentException("depth must be positive");
            }
        }
    }
}
