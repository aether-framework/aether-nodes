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

import de.splatgames.aether.nodes.analysis.Symbol;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/**
 * Computes the target of an edge whose destination depends on name resolution.
 *
 * <h2>Contract</h2>
 * The callback returns the target scope or {@code null} when it cannot yet be resolved. It is evaluated at most once
 * per fixpoint pass while pending and once more during the stability check after it resolves. Results are deterministic
 * for the supplied view. A target outside the view's scope range makes the build fail with
 * {@link IllegalStateException}; any other exception propagates unchanged and consumes the builder.
 *
 * <p>The view represents the graph at the start of the current pass. It may not be retained: every operation fails
 * after the pass ends. Calling the builder while a callback runs also fails with {@code IllegalStateException}.
 *
 * <h2>Thread safety</h2>
 * The callback runs only on the building thread and need not be thread-safe.
 *
 * @param <S> the declaration symbol type
 * @param <L> the edge-label enum
 * @author Erik Pförtner
 * @since 0.1.0
 * @see ScopeGraph.Builder#deferredEdge(ScopeId, Enum, DeferredTarget)
 */
@FunctionalInterface
public interface DeferredTarget<S extends Symbol, L extends Enum<L>> {

    /**
     * Resolves the target against one pass snapshot.
     *
     * @param view the pass-local read-only graph view
     * @return the target scope, or {@code null} when unresolved in this pass
     */
    @Nullable
    @ApiStatus.OverrideOnly
    ScopeId resolve(@NotNull final ScopeGraphView<S, L> view);
}
