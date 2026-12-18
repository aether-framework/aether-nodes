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

import org.jetbrains.annotations.Range;

/**
 * Identifies one deferred edge by its registration-order index.
 *
 * <p>{@link ScopeGraph.Builder#deferredEdge(ScopeId, Enum, DeferredTarget)} assigns zero-based identifiers in call
 * order. An identifier is meaningful only for that builder's {@link BuildResult}. It carries no owner identity.
 *
 * <h2>Thread safety</h2>
 * Deferred-edge identifiers are immutable and thread-safe.
 *
 * @param index the zero-based deferred-edge index
 * @author Erik Pförtner
 * @since 0.1.0
 * @see BuildResult#target(DeferredEdgeId)
 */
public record DeferredEdgeId(@Range(from = 0, to = Integer.MAX_VALUE) int index) {

    /**
     * Rejects a negative deferred-edge index.
     *
     * @throws IllegalArgumentException if {@code index} is negative
     */
    @SuppressWarnings("RequireJavadocComplete")
    public DeferredEdgeId {
        if (index < 0) {
            throw new IllegalArgumentException("deferred edge index must not be negative: " + index);
        }
    }
}
