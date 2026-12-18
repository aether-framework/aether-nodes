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

package de.splatgames.aether.nodes.ir.pass;

import de.splatgames.aether.nodes.control.Cancellation;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.NotNull;

/**
 * Exposes dependency-tracked analysis reads during one computation.
 *
 * <p>A context belongs to one unit and one active call to {@link Analysis#compute(AnalysisContext, Object)}. Reading
 * another analysis records a dependency used by transitive invalidation. The requested unit must have the same stable
 * id as the active unit; cross-unit dependencies require a different caching model and are rejected.
 *
 * <p>Every method rejects use after the computation returns, including an incorrectly retained reference accessed
 * from another thread afterwards. Implementations must not retain a context or use it from another thread.
 *
 * @param <U> unit type
 * @author Erik Pförtner
 * @since 0.1.0
 * @see AnalysisCache
 */
@ApiStatus.NonExtendable
public interface AnalysisContext<U> {

    /**
     * Reads or computes another analysis for the current unit and records the dependency.
     *
     * <p>Cycle detection uses analysis identity. Re-entering an equal but non-identical analysis cannot be recognized
     * as a cycle because it is a different cache key.
     *
     * @param <R> result type
     * @param analysis the analysis instance to read
     * @param unit the current unit or another object with the same stable unit id
     * @return the cached or newly computed result
     * @throws NullPointerException if {@code analysis} or {@code unit} is {@code null}
     * @throws IllegalArgumentException if the unit id differs from the active unit id
     * @throws IllegalStateException if the context is no longer valid or an analysis cycle is detected
     */
    @NotNull
    <R> R get(@NotNull final Analysis<U, R> analysis, @NotNull final U unit);

    /**
     * Returns the cancellation token inherited by nested computations.
     *
     * @return the token supplied to the enclosing cache read
     * @throws IllegalStateException if the context is no longer valid
     */
    @NotNull
    Cancellation cancellation();
}
