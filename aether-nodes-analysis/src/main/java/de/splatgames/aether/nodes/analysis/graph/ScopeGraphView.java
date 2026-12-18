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
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Range;
import org.jetbrains.annotations.Unmodifiable;

import java.util.List;

/**
 * Exposes the read-only pass snapshot used to compute deferred edge targets.
 *
 * <h2>Lifecycle</h2>
 * A view is valid only during one fixpoint pass. Its snapshot contains all declarations, all static edges and deferred
 * edges resolved in earlier passes. Calls after the pass ends fail with
 * {@code IllegalStateException("scope graph view is no longer valid")}. A view is confined to the building thread.
 *
 * <h2>Resolution</h2>
 * Resolution has the same path-policy, hygiene, step-limit and cancellation semantics as the graph being built. Missing
 * results contain an eager empty suggestion list so no result retains the pass snapshot. Visibility filtering is not
 * available while targets are computed.
 *
 * @param <S> the declaration symbol type
 * @param <L> the edge-label enum
 * @author Erik Pförtner
 * @since 0.1.0
 * @see DeferredTarget
 */
@ApiStatus.NonExtendable
public interface ScopeGraphView<S extends Symbol, L extends Enum<L>> {

    /**
     * Resolves a name against the current pass snapshot.
     *
     * @param from the lookup's start scope
     * @param name the exact name to find
     * @param namespace the namespace to search
     * @param syntaxContext the reference's syntax context; ignored when hygiene is disabled
     * @param policy the well-formedness and shadowing policy
     * @return the frozen resolution result with eager empty suggestions on a miss
     * @throws NullPointerException if a reference argument is {@code null}
     * @throws IllegalArgumentException if {@code from} is unknown or {@code policy} uses another label enum
     * @throws IllegalStateException if the view expired or hygiene maps the root context away from the root
     * @throws de.splatgames.aether.nodes.control.BudgetExceededException if the configured resolution-step limit is
     *         exceeded
     * @throws de.splatgames.aether.nodes.control.CancelledException if the build's cancellation token is cancelled
     */
    @NotNull
    Resolution<S> resolve(@NotNull final ScopeId from,
            @NotNull final Name name,
            @NotNull final Namespace namespace,
            final int syntaxContext,
            @NotNull final ResolutionPolicy<L> policy);

    /**
     * Returns targets of one labelled edge group in insertion order.
     *
     * @param from the source scope
     * @param label the edge label
     * @return an unmodifiable list containing cached scope identifiers; duplicates are retained
     * @throws NullPointerException if an argument is {@code null}
     * @throws IllegalArgumentException if {@code from} is unknown or {@code label} belongs to another enum
     * @throws IllegalStateException if the view expired
     */
    @NotNull
    @Unmodifiable
    List<ScopeId> targets(@NotNull final ScopeId from, @NotNull final L label);

    /**
     * Returns the number of scopes visible in the pass snapshot.
     *
     * @return the builder's current scope count
     * @throws IllegalStateException if the view expired
     */
    @Range(from = 0, to = Integer.MAX_VALUE)
    int scopeCount();
}
