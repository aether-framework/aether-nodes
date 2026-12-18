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

import de.splatgames.aether.nodes.control.Budget;
import de.splatgames.aether.nodes.control.Cancellation;
import de.splatgames.aether.nodes.diagnostic.report.Diagnostics;
import de.splatgames.aether.nodes.json.JsonValue;
import de.splatgames.aether.nodes.process.isolation.IsolationProtocol;
import de.splatgames.aether.nodes.process.isolation.limit.BudgetKind;
import de.splatgames.aether.nodes.process.isolation.limit.IsolationBudget;
import de.splatgames.aether.nodes.source.SourceUnit;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Unmodifiable;

import java.time.Duration;
import java.util.List;

/**
 * Exposes the complete per-run environment of an isolated task.
 *
 * <h2>Reporting guest failure</h2>
 * <!-- @formatter:off -->
 * {@snippet lang=java id=guestFailure :
 * final int end = Math.min(length, context.source("main").length());
 * context.diagnostics().emit(Diagnostic.error(
 *         context.source("main").span(0, end), "invalid input"));
 * return context.fail();
 * }
 * <!-- @formatter:on -->
 *
 * <h2>Lifetime and threading</h2>
 * A context is valid while the {@link IsolatedTask#run(Object, TaskContext)} invocation that received it is active.
 * It is confined to the evaluation thread except that {@link #cancellation()} may be polled and {@link #log()} may be
 * appended from other threads. After the invocation ends, budget, diagnostics and source accessors still return the
 * same objects,
 * but diagnostics are finished and reject emission, and log appends throw {@link IllegalStateException}.
 *
 * <h2>Limits and cancellation</h2>
 * {@link #budget()} maps steps, call depth and allocation units from {@link #isolationBudget()} and starts its
 * timeout at
 * the beginning of the run. Its label is {@code isolated task}. The cooperative deadline is the host allowance minus
 * {@link IsolationProtocol#DEADLINE_MARGIN}, clamped to at least one millisecond. Output units have no core budget
 * dimension; task runtimes enforce them from {@link #isolationBudget()}. Cancellation combines the current request,
 * worker shutdown and endpoint termination.
 *
 * <h2>Diagnostics, sources and output</h2>
 * Every run has a fresh unlimited, exact-deduplicating diagnostic collector and source map. Sources and keys preserve
 * host order. Logging forwards at most {@link IsolationProtocol#MAX_LOG_CHARS} UTF-16 units; excess text is dropped and
 * counted without failing the task. {@link #fail()} and {@link #exceeded(BudgetKind)} record a first-wins outcome and
 * never return, allowing their generic results to appear directly in a task return statement.
 *
 * <p>Diagnostics sent to the host must use source units returned by {@link #source(String)} or units derived in the
 * same source-map lineage. A {@link de.splatgames.aether.nodes.source.Span} contains only a lineage-local source id,
 * so a span from an unrelated map with the same index cannot be distinguished at the worker boundary.
 *
 * <p>Application code does not provide context implementations.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see IsolatedTask
 */
@ApiStatus.NonExtendable
public interface TaskContext {

    /**
     * Returns the per-run core budget with the label {@code isolated task}.
     *
     * @return the same budget instance on every call
     */
    @NotNull
    Budget budget();

    /**
     * Returns the exact deterministic limits sent by the host.
     *
     * @return the immutable isolation budget
     */
    @NotNull
    IsolationBudget isolationBudget();

    /**
     * Returns the cooperative deadline duration measured from task start.
     *
     * @return the host allowance minus the protocol margin, clamped to at least one millisecond
     */
    @NotNull
    Duration deadline();

    /**
     * Returns the combined request and worker-shutdown token.
     *
     * @return the same thread-safe cancellation token on every call
     */
    @NotNull
    Cancellation cancellation();

    /**
     * Returns the per-run diagnostic collector.
     *
     * @return the same collector on every call
     */
    @NotNull
    Diagnostics diagnostics();

    /**
     * Returns a source registered under an exact host key.
     *
     * @param key non-null exact source key
     * @return the per-run source unit
     * @throws NullPointerException if {@code key} is {@code null}
     * @throws IllegalArgumentException if no source has the supplied key
     */
    @NotNull
    SourceUnit source(@NotNull final String key);

    /**
     * Returns source keys in the order supplied by the host.
     *
     * @return an unmodifiable ordered list
     */
    @NotNull
    @Unmodifiable
    List<String> sourceKeys();

    /**
     * Returns the task configuration selected during worker initialization.
     *
     * @return immutable JSON configuration, or JSON null when none was supplied
     */
    @NotNull
    JsonValue config();

    /**
     * Returns the bounded thread-safe per-run log destination.
     *
     * @return the same appendable on every call
     */
    @NotNull
    Appendable log();

    /**
     * Records guest failure and transfers control out of the current task call.
     *
     * <p>The first call to an outcome method wins even if task code catches the internal transfer and later returns.
     *
     * @param <O> contextual task return type
     * @return never returns normally
     */
    @SuppressWarnings("TypeParameterUnusedInFormals")
    @NotNull
    @Contract("-> fail")
    <O> O fail();

    /**
     * Records deterministic budget exhaustion and transfers control out of the current task call.
     *
     * <p>The first call to an outcome method wins even if task code catches the internal transfer and later returns.
     *
     * @param <O> contextual task return type
     * @param kind exhausted cooperative limit
     * @return never returns normally
     * @throws NullPointerException if {@code kind} is {@code null}
     */
    @SuppressWarnings("TypeParameterUnusedInFormals")
    @NotNull
    @Contract("_ -> fail")
    <O> O exceeded(@NotNull final BudgetKind kind);
}
