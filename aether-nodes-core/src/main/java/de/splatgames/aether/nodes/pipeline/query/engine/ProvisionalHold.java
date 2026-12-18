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

import de.splatgames.aether.nodes.pipeline.query.QueryFrame;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.Objects;

/**
 * Retains one participant result until its fixpoint loop converges or advances.
 *
 * <p>The referenced loop is an unmerged root when the hold is installed. A matching iteration stamp permits insider
 * reads; an older stamp makes the slot eligible for one atomic take-over and re-execution. Listener data accompanies
 * the engine payload so successful execution is reported only if that exact provisional result is finalized. Instances
 * are immutable and thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@ApiStatus.Internal
public final class ProvisionalHold implements Hold {

    /**
     * Root loop that owns the provisional result.
     */
    @NotNull
    public final FixpointLoop loop;

    /**
     * Loop iteration that computed the payload, or {@link FixpointLoop#STALE}.
     */
    public final int iteration;

    /**
     * Engine-defined payload published unchanged on convergence.
     *
     * <p>The batch evaluator stores its published memo, while an incremental engine stores the unfinished memo that it
     * completes on convergence. The loop never inspects the value.
     */
    @NotNull
    public final Object memo;

    /**
     * Captured listener description, or {@code null} when tracing was disabled.
     */
    @Nullable
    public final QueryFrame description;

    /**
     * Provider duration associated with {@link #description}, or zero without tracing.
     */
    public final long nanos;

    /**
     * Creates one immutable provisional payload.
     *
     * @param loop the unmerged root loop retaining the value
     * @param iteration the producing iteration, or {@link FixpointLoop#STALE}
     * @param memo the engine-defined participant result
     * @param description the captured listener description, or {@code null}
     * @param nanos the measured provider duration, or zero
     * @throws NullPointerException if {@code loop} or {@code memo} is {@code null}
     * @throws IllegalStateException if {@code loop} is already merged
     */
    public ProvisionalHold(@NotNull final FixpointLoop loop,
                           final int iteration,
                           @NotNull final Object memo,
                           @Nullable final QueryFrame description,
                           final long nanos) {
        this.loop = Objects.requireNonNull(loop, "loop");
        if (loop.merged()) {
            throw new IllegalStateException("a provisional hold must reference an unmerged loop");
        }
        this.iteration = iteration;
        this.memo = Objects.requireNonNull(memo, "memo");
        this.description = description;
        this.nanos = nanos;
    }

    /**
     * Reports whether the payload belongs to the loop's active iteration.
     *
     * @return {@code true} when the iteration stamp equals the loop iteration
     */
    public boolean current() {
        return this.iteration != FixpointLoop.STALE && this.iteration == this.loop.iteration();
    }

    /**
     * Returns a bounded stamp-only description that does not render user values.
     *
     * @return the provisional iteration stamp
     */
    @NotNull
    @Override
    public String toString() {
        return "ProvisionalHold[iteration=" + this.iteration + "]";
    }
}
