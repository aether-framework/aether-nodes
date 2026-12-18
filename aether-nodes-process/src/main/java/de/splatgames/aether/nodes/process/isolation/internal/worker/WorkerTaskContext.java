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

package de.splatgames.aether.nodes.process.isolation.internal.worker;

import de.splatgames.aether.nodes.control.Budget;
import de.splatgames.aether.nodes.control.BudgetLimits;
import de.splatgames.aether.nodes.control.Cancellation;
import de.splatgames.aether.nodes.diagnostic.report.DiagnosticPolicy;
import de.splatgames.aether.nodes.diagnostic.report.Diagnostics;
import de.splatgames.aether.nodes.json.JsonValue;
import de.splatgames.aether.nodes.process.isolation.internal.wire.IsolationWire;
import de.splatgames.aether.nodes.process.isolation.limit.BudgetKind;
import de.splatgames.aether.nodes.process.isolation.limit.IsolationBudget;
import de.splatgames.aether.nodes.process.isolation.task.TaskContext;
import de.splatgames.aether.nodes.source.SourceUnit;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

import java.time.Duration;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * Implements one evaluation-thread-confined task context and its first-wins outcome marker.
 *
 * <p>The cancellation token and log are safe for concurrent task-owned threads. All other mutable state belongs to the
 * worker evaluation thread.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class WorkerTaskContext implements TaskContext {

    /**
     * Exact deterministic limits sent by the host.
     */
    @NotNull
    private final IsolationBudget isolationBudget;

    /**
     * Effective cooperative deadline after the host margin.
     */
    @NotNull
    private final Duration deadline;

    /**
     * Combined request and worker-shutdown cancellation.
     */
    @NotNull
    private final Cancellation cancellation;

    /**
     * Core budget starting at context construction.
     */
    @NotNull
    private final Budget budget;

    /**
     * Per-run diagnostics collector.
     */
    @NotNull
    private final Diagnostics diagnostics;

    /**
     * Ordered host source-key mapping.
     */
    @NotNull
    private final Map<String, SourceUnit> sources;

    /**
     * Stable source key order.
     */
    @NotNull
    private final List<String> sourceKeys;

    /**
     * Initialization-time task configuration.
     */
    @NotNull
    private final JsonValue config;

    /**
     * Bounded per-run log.
     */
    @NotNull
    private final TaskLog log;

    /**
     * First recorded result status, or {@code null}.
     */
    @Nullable
    private IsolationWire.RunStatus outcome;

    /**
     * Cooperative limit kind paired with a budget-exceeded outcome.
     */
    @Nullable
    private BudgetKind outcomeKind;

    /**
     * Whether task execution and collector emission have ended.
     */
    private boolean finished;

    /**
     * Creates all per-run context values and starts the core budget deadline.
     *
     * @param isolationBudget exact host limits
     * @param deadline effective positive cooperative deadline
     * @param cancellation combined cancellation token
     * @param sources ordered host source-key mapping
     * @param config initialization-time JSON configuration
     * @param sender bounded log sender
     * @throws NullPointerException if an argument, source key or source value is {@code null}
     */
    public WorkerTaskContext(@NotNull final IsolationBudget isolationBudget,
            @NotNull final Duration deadline,
            @NotNull final Cancellation cancellation,
            @NotNull final Map<String, SourceUnit> sources,
            @NotNull final JsonValue config,
            @NotNull final TaskLog.Sender sender) {
        this.isolationBudget = Objects.requireNonNull(isolationBudget, "isolationBudget");
        this.deadline = Objects.requireNonNull(deadline, "deadline");
        this.cancellation = Objects.requireNonNull(cancellation, "cancellation");
        Objects.requireNonNull(sources, "sources");
        final LinkedHashMap<String, SourceUnit> copy = new LinkedHashMap<>();
        for (final Map.Entry<String, SourceUnit> entry : sources.entrySet()) {
            copy.put(
                    Objects.requireNonNull(entry.getKey(), "sources contains null key"),
                    Objects.requireNonNull(entry.getValue(), "sources contains null value"));
        }
        this.sources = Collections.unmodifiableMap(copy);
        this.sourceKeys = List.copyOf(copy.keySet());
        this.config = Objects.requireNonNull(config, "config");
        this.log = new TaskLog(sender);
        final BudgetLimits limits = new BudgetLimits(
                isolationBudget.steps(),
                isolationBudget.callDepth(),
                isolationBudget.allocationUnits(),
                deadline);
        this.budget = Budget.builder()
                .limits(limits)
                .cancellation(cancellation)
                .label("isolated task")
                .build();
        this.diagnostics = Diagnostics.create(DiagnosticPolicy.DEFAULT);
    }

    /**
     * Returns the per-run core budget.
     *
     * @return stable budget instance
     */
    @NotNull
    @Override
    public Budget budget() {
        return this.budget;
    }

    /**
     * Returns exact host-supplied deterministic limits.
     *
     * @return stable isolation budget
     */
    @NotNull
    @Override
    public IsolationBudget isolationBudget() {
        return this.isolationBudget;
    }

    /**
     * Returns the effective cooperative deadline duration.
     *
     * @return stable positive duration
     */
    @NotNull
    @Override
    public Duration deadline() {
        return this.deadline;
    }

    /**
     * Returns the combined thread-safe cancellation token.
     *
     * @return stable token
     */
    @NotNull
    @Override
    public Cancellation cancellation() {
        return this.cancellation;
    }

    /**
     * Returns the per-run collector before or after finish.
     *
     * @return stable collector
     */
    @NotNull
    @Override
    public Diagnostics diagnostics() {
        return this.diagnostics;
    }

    /**
     * Finds one exact host source key.
     *
     * @param key exact key
     * @return registered source unit
     * @throws NullPointerException if {@code key} is {@code null}
     * @throws IllegalArgumentException if no source uses the key
     */
    @NotNull
    @Override
    public SourceUnit source(@NotNull final String key) {
        Objects.requireNonNull(key, "key");
        final SourceUnit source = this.sources.get(key);
        if (source == null) {
            throw new IllegalArgumentException("no source with key \"" + key + "\"");
        }
        return source;
    }

    /**
     * Returns source keys in host order.
     *
     * @return stable unmodifiable list
     */
    @NotNull
    @Unmodifiable
    @Override
    public List<String> sourceKeys() {
        return this.sourceKeys;
    }

    /**
     * Returns initialization-time task configuration.
     *
     * @return stable JSON value
     */
    @NotNull
    @Override
    public JsonValue config() {
        return this.config;
    }

    /**
     * Returns the bounded per-run log.
     *
     * @return stable thread-safe appendable
     */
    @NotNull
    @Override
    public Appendable log() {
        return this.log;
    }

    /**
     * Records guest failure if no earlier outcome exists and transfers control.
     *
     * @param <O> contextual task return type
     * @return never returns normally
     */
    @SuppressWarnings("TypeParameterUnusedInFormals")
    @NotNull
    @Override
    public <O> O fail() {
        if (this.outcome == null) {
            this.outcome = IsolationWire.RunStatus.GUEST_FAILURE;
        }
        throw TaskEnd.instance();
    }

    /**
     * Records deterministic budget exhaustion if no earlier outcome exists and transfers control.
     *
     * @param <O> contextual task return type
     * @param kind exhausted cooperative limit
     * @return never returns normally
     * @throws NullPointerException if {@code kind} is {@code null}
     */
    @SuppressWarnings("TypeParameterUnusedInFormals")
    @NotNull
    @Override
    public <O> O exceeded(@NotNull final BudgetKind kind) {
        Objects.requireNonNull(kind, "kind");
        if (this.outcome == null) {
            this.outcome = IsolationWire.RunStatus.BUDGET_EXCEEDED;
            this.outcomeKind = kind;
        }
        throw TaskEnd.instance();
    }

    /**
     * Flushes and closes logging, then finishes diagnostics exactly once.
     */
    public void finishRun() {
        if (this.finished) {
            return;
        }
        this.finished = true;
        this.log.finish();
        this.diagnostics.finish();
    }

    /**
     * Returns the first recorded outcome status.
     *
     * @return guest or budget status, or {@code null} when none was recorded
     */
    @Nullable
    public IsolationWire.RunStatus outcomeFlag() {
        return this.outcome;
    }

    /**
     * Returns the kind associated with a budget-exceeded outcome.
     *
     * @return recorded kind, or {@code null}
     */
    @Nullable
    public BudgetKind outcomeKind() {
        return this.outcomeKind;
    }

    /**
     * Returns the number of log units dropped by limits or send failures.
     *
     * @return non-negative dropped-unit count
     */
    public long logDropped() {
        return this.log.dropped();
    }
}
