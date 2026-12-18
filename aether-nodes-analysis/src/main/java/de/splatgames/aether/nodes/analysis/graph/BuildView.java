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

package de.splatgames.aether.nodes.analysis.graph;

import de.splatgames.aether.nodes.analysis.Name;
import de.splatgames.aether.nodes.analysis.Namespace;
import de.splatgames.aether.nodes.analysis.Resolution;
import de.splatgames.aether.nodes.analysis.Symbol;
import de.splatgames.aether.nodes.analysis.internal.SymbolContracts;
import de.splatgames.aether.nodes.control.Cancellation;
import de.splatgames.aether.nodes.source.hygiene.Hygiene;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Unmodifiable;

import java.util.List;
import java.util.Objects;

/**
 * Implements one expiring fixpoint-pass snapshot over a frozen graph store.
 *
 * <p>Invalidation occurs in a {@code finally} block around every pass, including callback failure. The valid flag is
 * confined to the building thread and therefore needs no synchronization.
 *
 * @param <S> the declaration symbol type
 * @param <L> the edge-label enum
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class BuildView<S extends Symbol, L extends Enum<L>> implements ScopeGraphView<S, L> {

    /**
     * Pass-start graph snapshot.
     */
    @NotNull
    private final GraphStore<S, L> store;

    /**
     * Exact graph label enum.
     */
    @NotNull
    private final Class<L> labels;

    /**
     * Graph-wide hygiene policy.
     */
    @NotNull
    private final Hygiene hygiene;

    /**
     * Per-machine-run step limit.
     */
    private final long maxResolutionSteps;

    /**
     * Build cancellation token.
     */
    @NotNull
    private final Cancellation cancellation;

    /**
     * Whether the owning pass is still invoking callbacks.
     */
    private boolean valid;

    /**
     * Creates a valid pass-local view.
     *
     * @param store the pass-start graph snapshot
     * @param labels the graph label enum
     * @param hygiene the graph hygiene policy
     * @param maxResolutionSteps the positive machine-step limit
     * @param cancellation the build token
     */
    BuildView(@NotNull final GraphStore<S, L> store,
            @NotNull final Class<L> labels,
            @NotNull final Hygiene hygiene,
            final long maxResolutionSteps,
            @NotNull final Cancellation cancellation) {
        this.store = store;
        this.labels = labels;
        this.hygiene = hygiene;
        this.maxResolutionSteps = maxResolutionSteps;
        this.cancellation = cancellation;
        this.valid = true;
    }

    /**
     * Resolves an exact key without retaining the snapshot in suggestions.
     *
     * @param from the lookup's start scope
     * @param name the exact name
     * @param namespace the namespace
     * @param syntaxContext the reference syntax context
     * @param policy the path and shadowing policy
     * @return the resolution with eager empty suggestions on a miss
     * @throws NullPointerException if a reference argument is {@code null}
     * @throws IllegalArgumentException if {@code from} is unknown or {@code policy} uses another label enum
     * @throws IllegalStateException if the view expired or hygiene maps the root context away from the root
     * @throws de.splatgames.aether.nodes.control.BudgetExceededException if the resolution-step limit is exceeded
     * @throws de.splatgames.aether.nodes.control.CancelledException if the build cancellation is requested
     */
    @NotNull
    @Override
    public Resolution<S> resolve(@NotNull final ScopeId from,
            @NotNull final Name name,
            @NotNull final Namespace namespace,
            final int syntaxContext,
            @NotNull final ResolutionPolicy<L> policy) {
        this.requireValid();
        Objects.requireNonNull(from, "from");
        Objects.requireNonNull(name, "name");
        Objects.requireNonNull(namespace, "namespace");
        Objects.requireNonNull(policy, "policy");
        final int scope = this.requireScope(from);
        this.requirePolicy(policy);
        final int context = SymbolContracts.normalizeContext(this.hygiene, syntaxContext, namespace);
        final ResolutionMachine.SearchResult<S, L> result = ResolutionMachine.search(
                this.store, scope, name, namespace, context, policy, null,
                this.cancellation, this.maxResolutionSteps, false);
        if (result.hits().isEmpty()) {
            final ResolutionMachine.Denied<S> denied = result.denied();
            return denied == null
                    ? new Resolution.NotFound<>(name, List.of())
                    : new Resolution.Inaccessible<>(denied.symbol(), denied.reason());
        }
        return ScopeGraph.toWinnerResolution(this.store, namespace, result.hits());
    }

    /**
     * Returns one edge group's pass-start targets.
     *
     * @param from the source scope
     * @param label the label
     * @return cached identifiers in insertion order
     * @throws NullPointerException if an argument is {@code null}
     * @throws IllegalArgumentException if {@code from} is unknown or {@code label} belongs to another enum
     * @throws IllegalStateException if the view expired
     */
    @NotNull
    @Unmodifiable
    @Override
    public List<ScopeId> targets(@NotNull final ScopeId from, @NotNull final L label) {
        this.requireValid();
        Objects.requireNonNull(from, "from");
        Objects.requireNonNull(label, "label");
        final int scope = this.requireScope(from);
        this.requireLabel(label);
        return this.store.targets(scope, label.ordinal());
    }

    /**
     * Returns the snapshot's scope count while the pass remains active.
     *
     * @return the scope count
     */
    @Override
    public int scopeCount() {
        this.requireValid();
        return this.store.scopeCount();
    }

    /**
     * Marks the view expired after its owning pass or stability check.
     */
    void invalidate() {
        this.valid = false;
    }

    /**
     * Rejects every operation after the pass ends.
     *
     * @throws IllegalStateException if invalidated
     */
    private void requireValid() {
        if (!this.valid) {
            throw new IllegalStateException("scope graph view is no longer valid");
        }
    }

    /**
     * Validates a scope id against the snapshot.
     *
     * @param scope the scope id
     * @return the validated index
     * @throws IllegalArgumentException if {@code scope} is outside the snapshot
     */
    private int requireScope(@NotNull final ScopeId scope) {
        final int index = scope.index();
        if (index >= this.store.scopeCount()) {
            throw new IllegalArgumentException(
                    "unknown scope " + index + "; the graph has " + this.store.scopeCount() + " scopes");
        }
        return index;
    }

    /**
     * Validates a policy's label enum.
     *
     * @param policy the policy
     * @throws IllegalArgumentException if {@code policy} uses another label enum
     */
    private void requirePolicy(@NotNull final ResolutionPolicy<L> policy) {
        if (policy.labels() != this.labels) {
            throw new IllegalArgumentException(
                    "policy uses " + policy.labels().getName() + ", expected " + this.labels.getName());
        }
    }

    /**
     * Validates an edge label's declaring enum.
     *
     * @param label the edge label
     * @throws IllegalArgumentException if {@code label} belongs to another enum
     */
    private void requireLabel(@NotNull final L label) {
        if (label.getDeclaringClass() != this.labels) {
            throw new IllegalArgumentException(
                    "label " + label.name() + " belongs to " + label.getDeclaringClass().getName()
                            + ", expected " + this.labels.getName());
        }
    }
}
