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

import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.NotNull;

import java.util.Objects;

/**
 * Hands a fallback participant's completed dependency prefix to the cycle head.
 *
 * <p>The dependency array is already an exact owned copy from the participant frame and is never mutated after
 * construction. Its runtime component type is the engine's slot type. Global frame position orders callbacks
 * independently of the threads on which participants unwound. Instances are immutable and thread-safe when the engine
 * observes the array ownership contract.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@ApiStatus.Internal
public final class FallbackHold implements Hold {

    /**
     * Exact detected-cycle signal selected for potential recovery.
     */
    @NotNull
    public final CycleSignal signal;

    /**
     * Participant's exact owned dependency array in its engine-specific slot type.
     */
    @NotNull
    public final Object[] deps;

    /**
     * Root-to-leaf participant position used for deterministic callback order.
     */
    public final int position;

    /**
     * Creates one immutable fallback hand-over payload.
     *
     * @param signal the exact signal whose head may recover the participant
     * @param deps the participant's exact owned dependency array
     * @param position the participant's non-negative global frame position
     * @throws NullPointerException if a reference argument is {@code null}
     * @throws IllegalArgumentException if {@code position} is negative
     */
    public FallbackHold(@NotNull final CycleSignal signal, @NotNull final Object[] deps, final int position) {
        if (position < 0) {
            throw new IllegalArgumentException("position must not be negative: " + position);
        }
        this.signal = Objects.requireNonNull(signal, "signal");
        this.deps = Objects.requireNonNull(deps, "deps");
        this.position = position;
    }

    /**
     * Returns a bounded position-only description that does not render user values.
     *
     * @return the participant position
     */
    @NotNull
    @Override
    public String toString() {
        return "FallbackHold[position=" + this.position + "]";
    }
}
