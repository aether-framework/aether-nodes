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

package de.splatgames.aether.nodes.process.isolation.internal.wire;

import de.splatgames.aether.nodes.json.JsonNull;
import de.splatgames.aether.nodes.json.JsonObject;
import de.splatgames.aether.nodes.json.JsonValue;
import de.splatgames.aether.nodes.json.codec.JsonCodec;
import de.splatgames.aether.nodes.json.codec.JsonCodecs;
import de.splatgames.aether.nodes.json.codec.JsonDecodeException;
import de.splatgames.aether.nodes.json.codec.JsonFields;
import de.splatgames.aether.nodes.process.isolation.limit.BudgetKind;
import de.splatgames.aether.nodes.process.isolation.limit.IsolationBudget;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;

/**
 * Encodes the immutable message records shared by the worker and host protocol engines.
 *
 * <p>Every object encoder writes members in protocol order. Decoders require known mandatory members, ignore unknown
 * members and report shape or range failures with a relative JSON pointer. Values and codecs are immutable and
 * thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class IsolationWire {

    /**
     * Codec for the worker-ready notification parameters.
     */
    @NotNull
    public static final JsonCodec<ReadyParams> READY = codec(IsolationWire::encodeReady, IsolationWire::decodeReady);

    /**
     * Codec for task initialization request parameters.
     */
    @NotNull
    public static final JsonCodec<InitializeParams> INITIALIZE = codec(
            IsolationWire::encodeInitialize, IsolationWire::decodeInitialize);

    /**
     * Codec for one host-supplied source record.
     */
    @NotNull
    static final JsonCodec<WireSource> WIRE_SOURCE = codec(
            IsolationWire::encodeSource, IsolationWire::decodeSource);

    /**
     * Codec for deterministic task budget values.
     */
    @NotNull
    static final JsonCodec<IsolationBudget> BUDGET = codec(
            IsolationWire::encodeBudget, IsolationWire::decodeBudget);

    /**
     * Codec for task run request parameters.
     */
    @NotNull
    public static final JsonCodec<RunParams> RUN = codec(IsolationWire::encodeRun, IsolationWire::decodeRun);

    /**
     * Codec for per-run worker statistics.
     */
    @NotNull
    static final JsonCodec<TaskStats> TASK_STATS = codec(
            IsolationWire::encodeStats, IsolationWire::decodeStats);

    /**
     * Codec for successful task run protocol results.
     */
    @NotNull
    public static final JsonCodec<RunResult> RUN_RESULT = codec(
            IsolationWire::encodeResult, IsolationWire::decodeResult);

    /**
     * Codec for structured task load and implementation error data.
     */
    @NotNull
    public static final JsonCodec<TaskFailure> TASK_FAILURE = codec(
            IsolationWire::encodeFailure, IsolationWire::decodeFailure);

    /**
     * List codec retained for source-array composition.
     */
    @NotNull
    private static final JsonCodec<List<WireSource>> SOURCES = JsonCodecs.listOf(WIRE_SOURCE);

    /**
     * List codec retained for diagnostic JSON values.
     */
    @NotNull
    private static final JsonCodec<List<JsonValue>> DIAGNOSTICS = JsonCodecs.listOf(JsonCodecs.RAW);

    /**
     * Prevents construction of the wire-codec namespace.
     */
    private IsolationWire() {
    }

    /**
     * Returns the protocol spelling of a cooperative budget kind.
     *
     * @param kind the budget kind
     * @return its exact version-one spelling
     * @throws NullPointerException if {@code kind} is {@code null}
     */
    @NotNull
    public static String wireName(@NotNull final BudgetKind kind) {
        Objects.requireNonNull(kind, "kind");
        return switch (kind) {
            case STEPS -> "steps";
            case CALL_DEPTH -> "callDepth";
            case ALLOCATION -> "allocation";
            case OUTPUT -> "output";
            case CYCLE -> "cycle";
        };
    }

    /**
     * Decodes one exact cooperative budget-kind spelling.
     *
     * @param name the wire spelling
     * @return the corresponding budget kind
     * @throws NullPointerException if {@code name} is {@code null}
     * @throws JsonDecodeException if the spelling is unknown
     */
    @NotNull
    public static BudgetKind budgetKind(@NotNull final String name) {
        Objects.requireNonNull(name, "name");
        return switch (name) {
            case "steps" -> BudgetKind.STEPS;
            case "callDepth" -> BudgetKind.CALL_DEPTH;
            case "allocation" -> BudgetKind.ALLOCATION;
            case "output" -> BudgetKind.OUTPUT;
            case "cycle" -> BudgetKind.CYCLE;
            default -> throw new JsonDecodeException("unknown budget kind " + name);
        };
    }

    /**
     * Creates a reusable immutable codec from separate stateless operations.
     *
     * @param <T> the Java value type
     * @param encoder the encoding operation
     * @param decoder the decoding operation
     * @return a new codec
     */
    @NotNull
    private static <T> JsonCodec<T> codec(@NotNull final Encoder<T> encoder,
            @NotNull final Decoder<T> decoder) {
        return new WireCodec<>(encoder, decoder);
    }

    /**
     * Encodes worker-ready notification parameters in protocol order.
     *
     * @param value the ready parameters
     * @return the JSON object
     */
    @NotNull
    private static JsonValue encodeReady(@NotNull final ReadyParams value) {
        return JsonObject.builder()
                .put("protocol", value.protocol())
                .put("pid", value.pid())
                .put("javaVersion", value.javaVersion())
                .build();
    }

    /**
     * Decodes worker-ready notification parameters.
     *
     * @param json the candidate JSON value
     * @return decoded parameters
     */
    @NotNull
    private static ReadyParams decodeReady(@NotNull final JsonValue json) {
        final JsonObject object = JsonFields.requireObject(json);
        return new ReadyParams(
                JsonFields.require(object, "protocol", JsonCodecs.INT),
                JsonFields.require(object, "pid", JsonCodecs.LONG),
                JsonFields.require(object, "javaVersion", JsonCodecs.STRING));
    }

    /**
     * Encodes task initialization parameters, omitting a default JSON-null configuration.
     *
     * @param value the initialization parameters
     * @return the JSON object
     */
    @NotNull
    private static JsonValue encodeInitialize(@NotNull final InitializeParams value) {
        final JsonObject.Builder builder = JsonObject.builder().put("task", value.task());
        if (value.config() != JsonNull.INSTANCE) {
            builder.put("config", value.config());
        }
        return builder.build();
    }

    /**
     * Decodes task initialization parameters and supplies JSON null for an absent configuration.
     *
     * @param json the candidate JSON value
     * @return decoded parameters
     */
    @NotNull
    private static InitializeParams decodeInitialize(@NotNull final JsonValue json) {
        final JsonObject object = JsonFields.requireObject(json);
        return new InitializeParams(
                JsonFields.require(object, "task", JsonCodecs.STRING),
                JsonFields.findOr(object, "config", JsonCodecs.RAW, JsonNull.INSTANCE));
    }

    /**
     * Encodes one host source in protocol order.
     *
     * @param value the source record
     * @return the JSON object
     */
    @NotNull
    private static JsonValue encodeSource(@NotNull final WireSource value) {
        return JsonObject.builder()
                .put("key", value.key())
                .put("name", value.name())
                .put("text", value.text())
                .build();
    }

    /**
     * Decodes and validates one host source.
     *
     * @param json the candidate JSON value
     * @return decoded source record
     * @throws JsonDecodeException if its source key is empty
     */
    @NotNull
    private static WireSource decodeSource(@NotNull final JsonValue json) {
        final JsonObject object = JsonFields.requireObject(json);
        final String key = JsonFields.require(object, "key", JsonCodecs.STRING);
        if (key.isEmpty()) {
            throw new JsonDecodeException("source key must not be empty").within("key");
        }
        return new WireSource(
                key,
                JsonFields.require(object, "name", JsonCodecs.STRING),
                JsonFields.require(object, "text", JsonCodecs.STRING));
    }

    /**
     * Encodes all deterministic budget dimensions in protocol order.
     *
     * @param value the budget
     * @return the JSON object
     */
    @NotNull
    private static JsonValue encodeBudget(@NotNull final IsolationBudget value) {
        return JsonObject.builder()
                .put("steps", value.steps())
                .put("callDepth", value.callDepth())
                .put("allocationUnits", value.allocationUnits())
                .put("outputChars", value.outputChars())
                .build();
    }

    /**
     * Decodes all required deterministic budget dimensions.
     *
     * @param json the candidate JSON value
     * @return decoded budget
     */
    @NotNull
    private static IsolationBudget decodeBudget(@NotNull final JsonValue json) {
        final JsonObject object = JsonFields.requireObject(json);
        return new IsolationBudget(
                positiveLong(object, "steps"),
                positiveInt(object, "callDepth"),
                positiveLong(object, "allocationUnits"),
                nonNegativeLong(object, "outputChars"));
    }

    /**
     * Encodes one run request in protocol order.
     *
     * @param value the run parameters
     * @return the JSON object
     */
    @NotNull
    private static JsonValue encodeRun(@NotNull final RunParams value) {
        return JsonObject.builder()
                .put("input", value.input())
                .put("budget", value.budget(), BUDGET)
                .put("deadlineMillis", value.deadlineMillis())
                .put("sources", value.sources(), SOURCES)
                .build();
    }

    /**
     * Decodes one run request and rejects duplicate source keys at the second occurrence.
     *
     * @param json the candidate JSON value
     * @return decoded run parameters
     */
    @NotNull
    private static RunParams decodeRun(@NotNull final JsonValue json) {
        final JsonObject object = JsonFields.requireObject(json);
        final JsonValue input = JsonFields.require(object, "input", JsonCodecs.RAW);
        final IsolationBudget budget = JsonFields.require(object, "budget", BUDGET);
        final long deadlineMillis = positiveLong(object, "deadlineMillis");
        final List<WireSource> sources = JsonFields.require(object, "sources", SOURCES);
        final Set<String> keys = new HashSet<>();
        for (int index = 0; index < sources.size(); index++) {
            if (!keys.add(sources.get(index).key())) {
                throw new JsonDecodeException("duplicate source key " + sources.get(index).key())
                        .within(Integer.toString(index))
                        .within("sources");
            }
        }
        return new RunParams(input, budget, deadlineMillis, sources);
    }

    /**
     * Encodes run statistics in protocol order.
     *
     * @param value the statistics
     * @return the JSON object
     */
    @NotNull
    private static JsonValue encodeStats(@NotNull final TaskStats value) {
        return JsonObject.builder()
                .put("elapsedNanos", value.elapsedNanos())
                .put("heapUsedAfter", value.heapUsedAfter())
                .put("logDropped", value.logDropped())
                .put("diagnosticsDropped", value.diagnosticsDropped())
                .build();
    }

    /**
     * Decodes non-negative run statistics.
     *
     * @param json the candidate JSON value
     * @return decoded statistics
     */
    @NotNull
    private static TaskStats decodeStats(@NotNull final JsonValue json) {
        final JsonObject object = JsonFields.requireObject(json);
        return new TaskStats(
                nonNegativeLong(object, "elapsedNanos"),
                nonNegativeLong(object, "heapUsedAfter"),
                nonNegativeLong(object, "logDropped"),
                nonNegativeInt(object, "diagnosticsDropped"));
    }

    /**
     * Encodes one status result with only the members valid for that status.
     *
     * @param value the run result
     * @return the JSON object
     */
    @NotNull
    private static JsonValue encodeResult(@NotNull final RunResult value) {
        final JsonObject.Builder builder = JsonObject.builder().put("status", value.status().wireName());
        if (value.value() != null) {
            builder.put("value", value.value());
        }
        if (value.kind() != null) {
            builder.put("kind", wireName(value.kind()));
        }
        return builder
                .put("diagnostics", value.diagnostics(), DIAGNOSTICS)
                .put("stats", value.stats(), TASK_STATS)
                .build();
    }

    /**
     * Decodes one status result and validates status-dependent members at their exact pointers.
     *
     * @param json the candidate JSON value
     * @return decoded run result
     */
    @NotNull
    private static RunResult decodeResult(@NotNull final JsonValue json) {
        final JsonObject object = JsonFields.requireObject(json);
        final String statusName = JsonFields.require(object, "status", JsonCodecs.STRING);
        final RunStatus status;
        try {
            status = RunStatus.fromWire(statusName);
        } catch (final JsonDecodeException failure) {
            throw failure.within("status");
        }
        final JsonValue value = JsonFields.find(object, "value", JsonCodecs.RAW);
        final String kindName = JsonFields.find(object, "kind", JsonCodecs.STRING);
        final BudgetKind kind;
        if (kindName == null) {
            kind = null;
        } else {
            try {
                kind = budgetKind(kindName);
            } catch (final JsonDecodeException failure) {
                throw failure.within("kind");
            }
        }
        validateResultMembers(status, value, kind);
        return new RunResult(
                status,
                value,
                kind,
                JsonFields.require(object, "diagnostics", DIAGNOSTICS),
                JsonFields.require(object, "stats", TASK_STATS));
    }

    /**
     * Enforces the value and kind presence rules for one decoded result.
     *
     * @param status the decoded status
     * @param value the optional value member
     * @param kind the optional budget-kind member
     * @throws JsonDecodeException if a required member is absent or an inapplicable member is present
     */
    private static void validateResultMembers(@NotNull final RunStatus status,
            @Nullable final JsonValue value,
            @Nullable final BudgetKind kind) {
        if (status == RunStatus.COMPLETED && value == null) {
            throw new JsonDecodeException("completed result requires value").within("value");
        }
        if (status != RunStatus.COMPLETED && value != null) {
            throw new JsonDecodeException("value is valid only for completed status").within("value");
        }
        if (status == RunStatus.BUDGET_EXCEEDED && kind == null) {
            throw new JsonDecodeException("budgetExceeded result requires kind").within("kind");
        }
        if (status != RunStatus.BUDGET_EXCEEDED && kind != null) {
            throw new JsonDecodeException("kind is valid only for budgetExceeded status").within("kind");
        }
    }

    /**
     * Encodes structured task failure data in protocol order.
     *
     * @param value the failure data
     * @return the JSON object
     */
    @NotNull
    private static JsonValue encodeFailure(@NotNull final TaskFailure value) {
        return JsonObject.builder()
                .put("type", value.type())
                .putIfNotNull("message", value.message(), JsonCodecs.STRING)
                .build();
    }

    /**
     * Decodes structured task failure data.
     *
     * @param json the candidate JSON value
     * @return decoded failure data
     */
    @NotNull
    private static TaskFailure decodeFailure(@NotNull final JsonValue json) {
        final JsonObject object = JsonFields.requireObject(json);
        return new TaskFailure(
                JsonFields.require(object, "type", JsonCodecs.STRING),
                JsonFields.find(object, "message", JsonCodecs.STRING));
    }

    /**
     * Decodes a required positive long object member.
     *
     * @param object the source object
     * @param name the member name
     * @return the positive value
     * @throws JsonDecodeException if the member is absent, non-integral, out of range or non-positive
     */
    private static long positiveLong(@NotNull final JsonObject object, @NotNull final String name) {
        final long value = JsonFields.require(object, name, JsonCodecs.LONG);
        if (value < 1) {
            throw new JsonDecodeException("expected a positive integer").within(name);
        }
        return value;
    }

    /**
     * Decodes a required non-negative long object member.
     *
     * @param object the source object
     * @param name the member name
     * @return the non-negative value
     * @throws JsonDecodeException if the member is absent, non-integral, out of range or negative
     */
    private static long nonNegativeLong(@NotNull final JsonObject object, @NotNull final String name) {
        final long value = JsonFields.require(object, name, JsonCodecs.LONG);
        if (value < 0) {
            throw new JsonDecodeException("expected a non-negative integer").within(name);
        }
        return value;
    }

    /**
     * Decodes a required positive signed-int object member.
     *
     * @param object the source object
     * @param name the member name
     * @return the positive value
     * @throws JsonDecodeException if the member is absent, non-integral, out of range or non-positive
     */
    private static int positiveInt(@NotNull final JsonObject object, @NotNull final String name) {
        final int value = JsonFields.require(object, name, JsonCodecs.INT);
        if (value < 1) {
            throw new JsonDecodeException("expected a positive integer").within(name);
        }
        return value;
    }

    /**
     * Decodes a required non-negative signed-int object member.
     *
     * @param object the source object
     * @param name the member name
     * @return the non-negative value
     * @throws JsonDecodeException if the member is absent, non-integral, out of range or negative
     */
    private static int nonNegativeInt(@NotNull final JsonObject object, @NotNull final String name) {
        final int value = JsonFields.require(object, name, JsonCodecs.INT);
        if (value < 0) {
            throw new JsonDecodeException("expected a non-negative integer").within(name);
        }
        return value;
    }

    /**
     * Supplies a Java-to-JSON operation to the generic wire codec.
     *
     * @param <T> the Java value type
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @FunctionalInterface
    private interface Encoder<T> {

        /**
         * Encodes one non-null Java value.
         *
         * @param value the Java value
         * @return the JSON representation
         */
        @NotNull
        JsonValue encode(@NotNull final T value);
    }

    /**
     * Supplies a JSON-to-Java operation to the generic wire codec.
     *
     * @param <T> the Java value type
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @FunctionalInterface
    private interface Decoder<T> {

        /**
         * Decodes one non-null JSON value.
         *
         * @param json the JSON value
         * @return the decoded Java value
         */
        @NotNull
        T decode(@NotNull final JsonValue json);
    }

    /**
     * Adapts stateless encoding and decoding operations to the public codec contract.
     *
     * @param <T> the Java value type
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class WireCodec<T> implements JsonCodec<T> {

        /**
         * Encoding operation.
         */
        @NotNull
        private final Encoder<T> encoder;

        /**
         * Decoding operation.
         */
        @NotNull
        private final Decoder<T> decoder;

        /**
         * Retains two stateless operations.
         *
         * @param encoder the encoding operation
         * @param decoder the decoding operation
         * @throws NullPointerException if an operation is {@code null}
         */
        private WireCodec(@NotNull final Encoder<T> encoder, @NotNull final Decoder<T> decoder) {
            this.encoder = Objects.requireNonNull(encoder, "encoder");
            this.decoder = Objects.requireNonNull(decoder, "decoder");
        }

        /**
         * Encodes through the retained operation.
         *
         * @param value the Java value
         * @return the JSON representation
         * @throws NullPointerException if {@code value} is {@code null}
         */
        @NotNull
        @Override
        public JsonValue encode(@NotNull final T value) {
            return this.encoder.encode(Objects.requireNonNull(value, "value"));
        }

        /**
         * Decodes through the retained operation.
         *
         * @param json the JSON value
         * @return the decoded Java value
         * @throws NullPointerException if {@code json} is {@code null}
         * @throws JsonDecodeException if the JSON shape or value is invalid
         */
        @NotNull
        @Override
        public T decode(@NotNull final JsonValue json) {
            return this.decoder.decode(Objects.requireNonNull(json, "json"));
        }
    }

    /**
     * Carries the first worker notification.
     *
     * @param protocol wire protocol version
     * @param pid worker process id
     * @param javaVersion worker Java version string
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public record ReadyParams(int protocol, long pid, @NotNull String javaVersion) {

        /**
         * Rejects a missing Java version string.
         *
         * @throws NullPointerException if {@code javaVersion} is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        public ReadyParams {
            Objects.requireNonNull(javaVersion, "javaVersion");
        }
    }

    /**
     * Carries one worker task selection and its shared configuration.
     *
     * @param task registry key or binary class name
     * @param config immutable task configuration, or JSON null when absent
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public record InitializeParams(@NotNull String task, @NotNull JsonValue config) {

        /**
         * Rejects missing task and configuration values.
         *
         * @throws NullPointerException if a component is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        public InitializeParams {
            Objects.requireNonNull(task, "task");
            Objects.requireNonNull(config, "config");
        }
    }

    /**
     * Carries one host source text into a task run.
     *
     * @param key non-empty host key used by diagnostics
     * @param name source display name
     * @param text exact UTF-16 source text
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public record WireSource(@NotNull String key, @NotNull String name, @NotNull String text) {

        /**
         * Rejects missing components and an empty source key.
         *
         * @throws NullPointerException if a component is {@code null}
         * @throws IllegalArgumentException if {@code key} is empty
         */
        @SuppressWarnings("RequireJavadocComplete")
        public WireSource {
            Objects.requireNonNull(key, "key");
            Objects.requireNonNull(name, "name");
            Objects.requireNonNull(text, "text");
            if (key.isEmpty()) {
                throw new IllegalArgumentException("source key must not be empty");
            }
        }
    }

    /**
     * Carries one task run request after strict decoding.
     *
     * @param input immutable task input JSON
     * @param budget deterministic cooperative limits
     * @param deadlineMillis positive host wall-clock allowance in milliseconds
     * @param sources source records in host order with unique keys
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public record RunParams(@NotNull JsonValue input,
            @NotNull IsolationBudget budget,
            long deadlineMillis,
            @NotNull @Unmodifiable List<WireSource> sources) {

        /**
         * Copies sources and validates the positive deadline and unique non-empty keys.
         *
         * @throws NullPointerException if a reference component or source element is {@code null}
         * @throws IllegalArgumentException if the deadline is non-positive or a source key is duplicated
         */
        @SuppressWarnings("RequireJavadocComplete")
        public RunParams {
            Objects.requireNonNull(input, "input");
            Objects.requireNonNull(budget, "budget");
            Objects.requireNonNull(sources, "sources");
            if (deadlineMillis < 1) {
                throw new IllegalArgumentException("deadlineMillis must be at least 1, but was " + deadlineMillis);
            }
            final List<WireSource> copied = new ArrayList<>(sources.size());
            final Set<String> keys = new HashSet<>();
            for (int index = 0; index < sources.size(); index++) {
                final WireSource source = Objects.requireNonNull(sources.get(index), "sources[" + index + "]");
                if (!keys.add(source.key())) {
                    throw new IllegalArgumentException("duplicate source key " + source.key());
                }
                copied.add(source);
            }
            sources = List.copyOf(copied);
        }
    }

    /**
     * Carries bounded observations made after one task run.
     *
     * @param elapsedNanos non-negative elapsed nanoseconds
     * @param heapUsedAfter non-negative observed heap use in bytes
     * @param logDropped number of dropped UTF-16 log units
     * @param diagnosticsDropped number of diagnostics omitted from the result
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public record TaskStats(long elapsedNanos, long heapUsedAfter, long logDropped, int diagnosticsDropped) {

        /**
         * Rejects negative counters.
         *
         * @throws IllegalArgumentException if any component is negative
         */
        @SuppressWarnings("RequireJavadocComplete")
        public TaskStats {
            if (elapsedNanos < 0 || heapUsedAfter < 0 || logDropped < 0 || diagnosticsDropped < 0) {
                throw new IllegalArgumentException("task statistics must not be negative");
            }
        }
    }

    /**
     * Enumerates the four successful run-result categories.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public enum RunStatus {

        /**
         * Task returned and its output codec succeeded.
         */
        COMPLETED("completed"),

        /**
         * Task deliberately reported a guest failure.
         */
        GUEST_FAILURE("guestFailure"),

        /**
         * Task deliberately or cooperatively exceeded a deterministic budget.
         */
        BUDGET_EXCEEDED("budgetExceeded"),

        /**
         * Task's cooperative deadline budget expired.
         */
        DEADLINE_EXCEEDED("deadlineExceeded");

        /**
         * Exact version-one spelling.
         */
        @NotNull
        private final String wireName;

        /**
         * Retains one exact wire spelling.
         *
         * @param wireName the spelling
         */
        RunStatus(@NotNull final String wireName) {
            this.wireName = wireName;
        }

        /**
         * Returns the exact version-one spelling.
         *
         * @return the status spelling
         */
        @NotNull
        public String wireName() {
            return this.wireName;
        }

        /**
         * Decodes an exact version-one spelling.
         *
         * @param name the candidate spelling
         * @return the matching status
         * @throws JsonDecodeException if the spelling is unknown
         */
        @NotNull
        static RunStatus fromWire(@NotNull final String name) {
            for (final RunStatus status : values()) {
                if (status.wireName.equals(name)) {
                    return status;
                }
            }
            throw new JsonDecodeException("unknown run status " + name);
        }
    }

    /**
     * Carries one successful protocol result for a task run.
     *
     * @param status result category
     * @param value task output, present only for {@link RunStatus#COMPLETED}
     * @param kind cooperative limit kind, present only for {@link RunStatus#BUDGET_EXCEEDED}
     * @param diagnostics encoded diagnostics in report order
     * @param stats observations included with every status
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public record RunResult(@NotNull RunStatus status,
            @Nullable JsonValue value,
            @Nullable BudgetKind kind,
            @NotNull @Unmodifiable List<JsonValue> diagnostics,
            @NotNull TaskStats stats) {

        /**
         * Copies diagnostics and enforces status-dependent value and kind presence.
         *
         * @throws NullPointerException if a required reference or diagnostic element is {@code null}
         * @throws IllegalArgumentException if value or kind presence conflicts with {@code status}
         */
        @SuppressWarnings("RequireJavadocComplete")
        public RunResult {
            Objects.requireNonNull(status, "status");
            Objects.requireNonNull(diagnostics, "diagnostics");
            Objects.requireNonNull(stats, "stats");
            if ((status == RunStatus.COMPLETED) != (value != null)) {
                throw new IllegalArgumentException("value must be present exactly for completed status");
            }
            if ((status == RunStatus.BUDGET_EXCEEDED) != (kind != null)) {
                throw new IllegalArgumentException("kind must be present exactly for budgetExceeded status");
            }
            diagnostics = List.copyOf(diagnostics);
        }
    }

    /**
     * Carries stable throwable details in a task load or implementation error.
     *
     * @param type throwable binary class name
     * @param message bounded throwable message, or {@code null}
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public record TaskFailure(@NotNull String type, @Nullable String message) {

        /**
         * Rejects a missing throwable type.
         *
         * @throws NullPointerException if {@code type} is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        public TaskFailure {
            Objects.requireNonNull(type, "type");
        }
    }
}
