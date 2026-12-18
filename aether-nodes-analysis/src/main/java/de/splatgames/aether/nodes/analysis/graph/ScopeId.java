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
 * Identifies one scope by its dense creation-order index.
 *
 * <p>{@link ScopeGraph.Builder#newScope(String)} assigns zero-based identifiers in creation order. An identifier is
 * valid only for that builder and the graph it produces. It carries no owner identity, so an identifier from another
 * graph whose index is in range addresses the scope at that index without being detected as foreign.
 *
 * <h2>Thread safety</h2>
 * Scope identifiers are immutable and thread-safe.
 *
 * @param index the zero-based scope index
 * @author Erik Pförtner
 * @since 0.1.0
 * @see ScopeGraph.Builder#newScope(String)
 */
public record ScopeId(@Range(from = 0, to = Integer.MAX_VALUE) int index) {

    /**
     * Rejects a negative scope index.
     *
     * @throws IllegalArgumentException if {@code index} is negative
     */
    @SuppressWarnings("RequireJavadocComplete")
    public ScopeId {
        if (index < 0) {
            throw new IllegalArgumentException("scope index must not be negative: " + index);
        }
    }
}
