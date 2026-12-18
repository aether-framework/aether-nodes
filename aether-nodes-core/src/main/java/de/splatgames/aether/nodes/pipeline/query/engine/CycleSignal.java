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

package de.splatgames.aether.nodes.pipeline.query.engine;

import de.splatgames.aether.nodes.pipeline.query.QueryCycle;
import de.splatgames.aether.nodes.pipeline.query.QueryException;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.NotNull;

import java.io.Serial;
import java.util.Objects;

/**
 * Carries fallback-cycle unwinding to the frame that owns recovery.
 *
 * <p>The signal is separate from the public query-exception hierarchy so provider code that catches a
 * {@link QueryException} cannot intercept fallback recovery. Identity selects one detected cycle when concurrent
 * fan-out produces more than one candidate. The signal is stackless and does not retain suppressed failures.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@ApiStatus.Internal
public final class CycleSignal extends RuntimeException {

    /**
     * Serialization identity for the internal stackless signal.
     */
    @Serial
    private static final long serialVersionUID = 1L;

    /**
     * Fallback head that computes and publishes the cycle values.
     */
    @NotNull
    public final transient CycleFrame head;

    /**
     * Detected cycle supplied to each selected fallback callback.
     */
    @NotNull
    public final transient QueryCycle cycle;

    /**
     * Creates a stackless signal for one detected fallback cycle.
     *
     * @param head the fallback head that recovers the cycle
     * @param cycle the immutable detected cycle
     * @throws NullPointerException if an argument is {@code null}
     */
    public CycleSignal(@NotNull final CycleFrame head, @NotNull final QueryCycle cycle) {
        super("a query cycle is being resolved by its fallback head", null, false, false);
        this.head = Objects.requireNonNull(head, "head");
        this.cycle = Objects.requireNonNull(cycle, "cycle");
    }
}
