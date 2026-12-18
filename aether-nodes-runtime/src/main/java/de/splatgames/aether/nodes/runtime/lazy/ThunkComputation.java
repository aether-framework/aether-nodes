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

package de.splatgames.aether.nodes.runtime.lazy;

import de.splatgames.aether.nodes.runtime.ExecutionContext;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/**
 * Computes a lazy value under the execution context supplied by {@link Thunk}.
 *
 * <p>A computation runs at most once to normal completion. It can run again after an evaluation abort or a virtual
 * machine resource failure because those outcomes return the thunk to its pending state. Implementations charge guest
 * work, allocation and output through the supplied context and do not retain or substitute another context.
 *
 * <h2>Thread safety</h2>
 * A computation is invoked on the thread forcing its thread-confined thunk. Implementations need no synchronization
 * unless they access independently shared state.
 *
 * @param <V> the computed value type
 * @author Erik Pförtner
 * @since 0.1.0
 * @see Thunk
 */
@FunctionalInterface
@ApiStatus.OverrideOnly
public interface ThunkComputation<V> {

    /**
     * Computes the value, possibly returning {@code null}.
     *
     * @param context the execution context used for every guest charge
     * @return the computed value, or {@code null} as a valid value
     */
    @Nullable
    V compute(@NotNull final ExecutionContext context);
}
