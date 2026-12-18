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

package de.splatgames.aether.nodes.pipeline.query;

import de.splatgames.aether.nodes.diagnostic.report.Diagnostics;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.NotNull;

/**
 * Computes a memoized value for one fallback-capable participant in a dependency cycle.
 *
 * <p>After the complete cycle unwinds, the selected head invokes one callback for itself and then one for each other
 * fallback-capable participant in cycle order. Every invocation runs on the head's thread. Values are published only
 * after every selected callback returns a non-null value; a throwable or {@code null} result fails recovery and leaves
 * no fallback participant memoized.
 *
 * <p>Each invocation receives a fresh open collector. Diagnostics emitted through it are the fallback memo's only
 * accumulated values; partial provider diagnostics from before cycle detection are discarded. A callback normally
 * reports the cycle only when {@link QueryCycle#isCanonicalMember(QueryDef, Object)} identifies its participant, so one
 * logical cycle contributes one diagnostic.
 *
 * <h2>Thread safety</h2>
 * Implementations must be pure with respect to the query result and safely access captured state. Distinct root tasks
 * may invoke the same callback concurrently, and failed or non-final fixpoint recovery may invoke it more than once.
 *
 * @param <K> the participant key type
 * @param <V> the fallback value type
 * @author Erik Pförtner
 * @since 0.1.0
 * @see CycleStrategy.Fallback
 */
@FunctionalInterface
@ApiStatus.OverrideOnly
public interface CycleFallback<K, V> {

    /**
     * Computes one non-null fallback value for a cycle participant.
     *
     * @param cycle the immutable detected cycle
     * @param key the participant key
     * @param diagnostics the fresh collector whose reports belong to the fallback memo
     * @return the non-null fallback value
     */
    @NotNull
    V fallback(@NotNull final QueryCycle cycle, @NotNull final K key, @NotNull final Diagnostics diagnostics);
}
