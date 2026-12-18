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

package de.splatgames.aether.nodes.runtime;

import de.splatgames.aether.nodes.diagnostic.Diagnostic;
import de.splatgames.aether.nodes.diagnostic.message.Arg;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Range;

import java.io.Serial;

/**
 * Reports that an accepted step charge would exceed an evaluation or linked budget step pool.
 *
 * <p>The rejected charge is not counted. A shared-budget abort identifies the linked budget's configured maximum and
 * carries a diagnostic note explaining that other phases may have consumed the pool. Instances are immutable,
 * stackless and thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see ExecutionContext#step()
 */
public final class StepLimitExceeded extends EvaluationAbort {

    /**
     * Preserves the serialized scalar form across releases.
     */
    @Serial
    private static final long serialVersionUID = 1L;

    /**
     * Inclusive configured step maximum.
     */
    private final long limit;

    /**
     * Whether the exhausted pool belongs to a linked budget.
     */
    private final boolean sharedBudget;

    /**
     * Creates a step-limit abort.
     *
     * @param limit the exhausted pool's configured maximum
     * @param sharedBudget whether the pool is shared with other phases
     * @param trace the guest stack at the rejected charge
     * @throws NullPointerException if {@code trace} is {@code null}
     */
    StepLimitExceeded(final long limit, final boolean sharedBudget, @NotNull final GuestStackTrace trace) {
        super(trace);
        this.limit = limit;
        this.sharedBudget = sharedBudget;
    }

    /**
     * Returns the exhausted pool's inclusive maximum.
     *
     * @return the execution limit or linked budget maximum
     */
    @Contract(pure = true)
    public @Range(from = 0, to = Long.MAX_VALUE) long limit() {
        return this.limit;
    }

    /**
     * Reports whether the exhausted pool belongs to a linked budget.
     *
     * @return {@code true} when other phases share the pool
     */
    @Contract(pure = true)
    public boolean sharedBudget() {
        return this.sharedBudget;
    }

    /**
     * Returns the step classification.
     *
     * @return {@link AbortKind#STEPS}
     */
    @NotNull
    @Override
    public AbortKind kind() {
        return AbortKind.STEPS;
    }

    /**
     * Returns the step-limit diagnostic declaration.
     *
     * @return {@link RuntimeCodes#STEP_LIMIT_EXCEEDED}
     */
    @NotNull
    @Override
    RuntimeCodes code() {
        return RuntimeCodes.STEP_LIMIT_EXCEEDED;
    }

    /**
     * Binds the configured maximum.
     *
     * @return a fresh one-element argument array
     */
    @NotNull
    @Override
    Arg[] arguments() {
        return new Arg[]{Arg.number("limit", this.limit)};
    }

    /**
     * Notes when other phases share the exhausted pool.
     *
     * @param builder the diagnostic builder
     */
    @Override
    @SuppressWarnings("CheckReturnValue")
    void addDetails(@NotNull final Diagnostic.Builder builder) {
        if (this.sharedBudget) {
            builder.note("the limit is shared with other phases");
        }
    }
}
