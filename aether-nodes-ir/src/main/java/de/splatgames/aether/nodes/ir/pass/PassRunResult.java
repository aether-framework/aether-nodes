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

import de.splatgames.aether.nodes.pipeline.PhaseTiming;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.Debug;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

import java.util.List;
import java.util.Objects;

/**
 * Describes the terminal state and pass-body timings of one pipeline run.
 *
 * <table>
 *     <caption>Terminal states</caption>
 *     <tr><th>Outcome</th><th>completed</th><th>cancelled</th><th>failed pass</th><th>failure</th></tr>
 *     <tr><td>Every pass ran</td><td>true</td><td>false</td><td>null</td><td>null</td></tr>
 *     <tr><td>Cancelled</td><td>false</td><td>true</td><td>current pass</td><td>cancelled exception</td></tr>
 *     <tr><td>Pass failed or aborted</td><td>false</td><td>false</td><td>current pass</td><td>throwable</td></tr>
 *     <tr><td>Structural verifier stopped</td><td>false</td><td>false</td><td>current pass</td><td>null</td></tr>
 * </table>
 *
 * <p>Timings contain one {@link PhaseTiming} for every started pass in execution order, including a failed pass. Each
 * value has {@code units == 0}; elapsed nanoseconds cover the pass body only and may be zero. The result and its copied
 * list are immutable and thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see PassPipeline#run(Object, AnalysisCache, de.splatgames.aether.nodes.diagnostic.report.Diagnostics)
 */
@Debug.Renderer(text = "toString()")
public final class PassRunResult {

    /**
     * Whether every configured pass completed.
     */
    private final boolean completed;

    /**
     * Whether cancellation stopped the run.
     */
    private final boolean cancelled;

    /**
     * Pass active or about to start when the run stopped.
     */
    @Nullable
    private final String failedPass;

    /**
     * Throwable that stopped the run, absent for verifier rejection.
     */
    @Nullable
    private final Throwable failure;

    /**
     * Immutable started-pass timings in execution order.
     */
    @NotNull
    private final List<PhaseTiming> timings;

    /**
     * Creates an immutable terminal value for the pipeline.
     *
     * @param completed whether every pass completed
     * @param cancelled whether cancellation stopped the run
     * @param failedPass the failed or pending pass, or {@code null} on completion
     * @param failure the stopping throwable, or {@code null}
     * @param timings started-pass timings in execution order
     * @throws NullPointerException if {@code timings} or an element is {@code null}
     */
    PassRunResult(final boolean completed,
            final boolean cancelled,
            @Nullable final String failedPass,
            @Nullable final Throwable failure,
            @NotNull final List<PhaseTiming> timings) {
        this.completed = completed;
        this.cancelled = cancelled;
        this.failedPass = failedPass;
        this.failure = failure;
        this.timings = List.copyOf(Objects.requireNonNull(timings, "timings"));
    }

    /**
     * Tests whether every configured pass completed.
     *
     * @return {@code true} only after the final pass completed
     */
    @Contract(pure = true)
    public boolean completed() {
        return this.completed;
    }

    /**
     * Tests whether cooperative cancellation stopped the run.
     *
     * @return {@code true} only for a cancellation outcome
     */
    @Contract(pure = true)
    public boolean cancelled() {
        return this.cancelled;
    }

    /**
     * Returns the pass that failed, was rejected or was about to start at cancellation.
     *
     * @return the captured pass name, or {@code null} after completion
     */
    @Nullable
    @Contract(pure = true)
    public String failedPass() {
        return this.failedPass;
    }

    /**
     * Returns the throwable that stopped the run.
     *
     * @return the original throwable, or {@code null} after completion or verifier rejection
     */
    @Nullable
    @Contract(pure = true)
    public Throwable failure() {
        return this.failure;
    }

    /**
     * Returns immutable timings for started pass bodies in execution order.
     *
     * @return the immutable timing list
     */
    @NotNull
    @Unmodifiable
    @Contract(pure = true)
    public List<PhaseTiming> timings() {
        return this.timings;
    }

    /**
     * Returns a bounded terminal-state summary without throwable messages.
     *
     * @return the completion count or failed-pass and failure-class summary
     */
    @NotNull
    @Override
    public String toString() {
        if (this.completed) {
            return "PassRunResult[completed=true, passes=" + this.timings.size() + "]";
        }
        final String failureType = this.failure == null ? "null" : this.failure.getClass().getName();
        return "PassRunResult[completed=false, failedPass=" + this.failedPass
                + ", failure=" + failureType + "]";
    }
}
