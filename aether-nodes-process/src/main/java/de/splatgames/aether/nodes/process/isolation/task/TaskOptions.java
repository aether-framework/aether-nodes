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

package de.splatgames.aether.nodes.process.isolation.task;

import de.splatgames.aether.nodes.diagnostic.code.CodeRegistry;
import de.splatgames.aether.nodes.json.JsonNull;
import de.splatgames.aether.nodes.json.JsonValue;
import de.splatgames.aether.nodes.process.isolation.IsolationProtocol;
import de.splatgames.aether.nodes.process.isolation.limit.IsolationBudget;
import de.splatgames.aether.nodes.process.isolation.limit.IsolationLimits;
import de.splatgames.aether.nodes.source.SourceMap;
import de.splatgames.aether.nodes.source.SourceUnit;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

import java.time.Duration;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;
import java.util.function.Consumer;

/**
 * Configures one isolated task run independently of worker-process limits.
 *
 * <p>Source keys preserve insertion order and every configured unit belongs to one source map. A Java-null deadline or
 * cooperative budget inherits the corresponding {@link IsolationLimits} value. Log callbacks run in protocol order on
 * the host endpoint dispatcher, receive at most {@link IsolationProtocol#MAX_LOG_CHARS} UTF-16 units, and must not
 * block for long. Runtime exceptions from the callback are swallowed. Instances are immutable and thread-safe when
 * their log callback is thread-safe; instances compare by identity because callbacks do.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class TaskOptions {

    /**
     * Shared sink used when log output is discarded.
     */
    @NotNull
    private static final Consumer<String> DISCARD_LOG = ignored -> { };

    /**
     * Shared default options.
     */
    @NotNull
    private static final TaskOptions DEFAULTS = new TaskOptions(
            null,
            null,
            Map.of(),
            JsonNull.INSTANCE,
            DISCARD_LOG,
            CodeRegistry.empty());

    /**
     * Optional wall-clock deadline override.
     */
    @Nullable
    private final Duration deadline;

    /**
     * Optional cooperative budget override.
     */
    @Nullable
    private final IsolationBudget budget;

    /**
     * Ordered source key-to-unit mapping.
     */
    @NotNull
    private final Map<String, SourceUnit> sources;

    /**
     * Worker initialization configuration.
     */
    @NotNull
    private final JsonValue config;

    /**
     * Host log sink.
     */
    @NotNull
    private final Consumer<? super String> log;

    /**
     * Diagnostic code identity registry.
     */
    @NotNull
    private final CodeRegistry codes;

    /**
     * Stores one completely validated immutable options value.
     *
     * @param deadline optional deadline
     * @param budget optional cooperative budget
     * @param sources ordered source mapping
     * @param config worker initialization configuration
     * @param log host log sink
     * @param codes diagnostic code registry
     */
    private TaskOptions(@Nullable final Duration deadline,
            @Nullable final IsolationBudget budget,
            @NotNull final Map<String, SourceUnit> sources,
            @NotNull final JsonValue config,
            @NotNull final Consumer<? super String> log,
            @NotNull final CodeRegistry codes) {
        this.deadline = deadline;
        this.budget = budget;
        this.sources = Collections.unmodifiableMap(new LinkedHashMap<>(sources));
        this.config = config;
        this.log = log;
        this.codes = codes;
    }

    /**
     * Returns the shared default options.
     *
     * @return inherited deadline and budget, no sources, JSON-null configuration, discarded logs, and an empty registry
     */
    @NotNull
    @Contract(pure = true)
    public static TaskOptions defaults() {
        return DEFAULTS;
    }

    /**
     * Returns the optional wall-clock deadline override.
     *
     * @return positive override, or {@code null} to inherit {@link IsolationLimits#wallTime()}
     */
    @Nullable
    public Duration deadline() {
        return this.deadline;
    }

    /**
     * Returns a copy with a positive wall-clock deadline override.
     *
     * @param deadline positive run deadline
     * @return new options value
     * @throws NullPointerException if {@code deadline} is {@code null}
     * @throws IllegalArgumentException if it is zero, negative, or not representable in nanoseconds
     */
    @NotNull
    @Contract(value = "_ -> new", pure = true)
    public TaskOptions withDeadline(@NotNull final Duration deadline) {
        Objects.requireNonNull(deadline, "deadline");
        if (!deadline.isPositive()) {
            throw new IllegalArgumentException("deadline must be positive, but was " + deadline);
        }
        try {
            final long ignored = deadline.toNanos();
            if (ignored < 1) {
                throw new IllegalArgumentException("deadline must be positive, but was " + deadline);
            }
        } catch (final ArithmeticException exception) {
            throw new IllegalArgumentException(
                    "deadline must be representable in nanoseconds, but was " + deadline, exception);
        }
        return this.copy(deadline, this.budget, this.sources, this.config, this.log, this.codes);
    }

    /**
     * Returns the optional cooperative budget override.
     *
     * @return budget override, or {@code null} to inherit {@link IsolationLimits#budget()}
     */
    @Nullable
    public IsolationBudget budget() {
        return this.budget;
    }

    /**
     * Returns a copy with a cooperative budget override.
     *
     * @param budget deterministic cooperative limits
     * @return new options value
     * @throws NullPointerException if {@code budget} is {@code null}
     */
    @NotNull
    @Contract(value = "_ -> new", pure = true)
    public TaskOptions withBudget(@NotNull final IsolationBudget budget) {
        return this.copy(
                this.deadline,
                Objects.requireNonNull(budget, "budget"),
                this.sources,
                this.config,
                this.log,
                this.codes);
    }

    /**
     * Returns sources in their deterministic wire order.
     *
     * @return unmodifiable source key-to-unit mapping
     */
    @NotNull
    @Unmodifiable
    public Map<String, SourceUnit> sources() {
        return this.sources;
    }

    /**
     * Returns a copy with one source appended to the deterministic wire order.
     *
     * @param key non-empty worker-visible source key
     * @param unit source unit to send verbatim
     * @return new options value
     * @throws NullPointerException if an argument is {@code null}
     * @throws IllegalArgumentException if {@code key} is empty or duplicated, or the unit belongs to another source map
     */
    @NotNull
    @Contract(value = "_, _ -> new", pure = true)
    public TaskOptions withSource(@NotNull final String key, @NotNull final SourceUnit unit) {
        Objects.requireNonNull(key, "key");
        Objects.requireNonNull(unit, "unit");
        if (key.isEmpty()) {
            throw new IllegalArgumentException("source key must not be empty");
        }
        if (this.sources.containsKey(key)) {
            throw new IllegalArgumentException("duplicate source key " + key);
        }
        if (!this.sources.isEmpty()) {
            final SourceMap map = this.sources.values().iterator().next().map();
            if (unit.map() != map) {
                throw new IllegalArgumentException("all source units must belong to one source map");
            }
        }
        final LinkedHashMap<String, SourceUnit> copied = new LinkedHashMap<>(this.sources);
        copied.put(key, unit);
        return this.copy(this.deadline, this.budget, copied, this.config, this.log, this.codes);
    }

    /**
     * Returns the immutable worker initialization configuration.
     *
     * @return JSON value sent with {@code aether/initialize}
     */
    @NotNull
    public JsonValue config() {
        return this.config;
    }

    /**
     * Returns a copy with worker initialization configuration.
     *
     * @param config immutable JSON value
     * @return new options value
     * @throws NullPointerException if {@code config} is {@code null}
     */
    @NotNull
    @Contract(value = "_ -> new", pure = true)
    public TaskOptions withConfig(@NotNull final JsonValue config) {
        return this.copy(
                this.deadline,
                this.budget,
                this.sources,
                Objects.requireNonNull(config, "config"),
                this.log,
                this.codes);
    }

    /**
     * Returns the host log sink.
     *
     * @return non-null sink invoked in worker notification order
     */
    @NotNull
    public Consumer<? super String> log() {
        return this.log;
    }

    /**
     * Returns a copy with a host log sink.
     *
     * @param log sink invoked on the endpoint dispatcher
     * @return new options value
     * @throws NullPointerException if {@code log} is {@code null}
     */
    @NotNull
    @Contract(value = "_ -> new", pure = true)
    public TaskOptions withLog(@NotNull final Consumer<? super String> log) {
        return this.copy(
                this.deadline,
                this.budget,
                this.sources,
                this.config,
                Objects.requireNonNull(log, "log"),
                this.codes);
    }

    /**
     * Returns the diagnostic code identity registry used for worker diagnostics.
     *
     * @return immutable registry
     */
    @NotNull
    public CodeRegistry codes() {
        return this.codes;
    }

    /**
     * Returns a copy with a diagnostic code identity registry.
     *
     * @param codes registry used while decoding worker diagnostics
     * @return new options value
     * @throws NullPointerException if {@code codes} is {@code null}
     */
    @NotNull
    @Contract(value = "_ -> new", pure = true)
    public TaskOptions withCodes(@NotNull final CodeRegistry codes) {
        return this.copy(
                this.deadline,
                this.budget,
                this.sources,
                this.config,
                this.log,
                Objects.requireNonNull(codes, "codes"));
    }

    /**
     * Renders bounded scalar values and source keys without source texts or callback details.
     *
     * @return bounded options summary
     */
    @NotNull
    @Override
    public String toString() {
        return "TaskOptions[deadline=" + (this.deadline == null ? "inherited" : this.deadline)
                + ", budget=" + (this.budget == null ? "inherited" : "configured")
                + ", sources=" + sourceKeys(this.sources)
                + ", config=" + (this.config == JsonNull.INSTANCE ? "null" : "configured")
                + ", log=" + (this.log == DISCARD_LOG ? "discard" : "configured")
                + ", codes=" + this.codes.codes().size() + ']';
    }

    /**
     * Creates one immutable copy.
     *
     * @param deadline optional deadline
     * @param budget optional budget
     * @param sources source mapping
     * @param config initialization configuration
     * @param log log sink
     * @param codes diagnostic registry
     * @return new options value
     */
    @NotNull
    private TaskOptions copy(@Nullable final Duration deadline,
            @Nullable final IsolationBudget budget,
            @NotNull final Map<String, SourceUnit> sources,
            @NotNull final JsonValue config,
            @NotNull final Consumer<? super String> log,
            @NotNull final CodeRegistry codes) {
        return new TaskOptions(deadline, budget, sources, config, log, codes);
    }

    /**
     * Renders at most the first four source keys.
     *
     * @param sources source mapping
     * @return bounded key summary
     */
    @NotNull
    private static String sourceKeys(@NotNull final Map<String, SourceUnit> sources) {
        final StringBuilder builder = new StringBuilder("[");
        int shown = 0;
        for (final String key : sources.keySet()) {
            if (shown == 4) {
                builder.append(", and ").append(sources.size() - shown).append(" more");
                break;
            }
            if (shown > 0) {
                builder.append(", ");
            }
            builder.append(boundedKey(key));
            shown++;
        }
        return builder.append(']').toString();
    }

    /**
     * Bounds one source key without splitting a surrogate pair.
     *
     * @param key source key
     * @return key or its first 64 UTF-16 units and an ellipsis
     */
    @NotNull
    private static String boundedKey(@NotNull final String key) {
        if (key.length() <= 64) {
            return key;
        }
        int end = 64;
        if (Character.isHighSurrogate(key.charAt(end - 1))) {
            end--;
        }
        return key.substring(0, end) + "...";
    }
}
