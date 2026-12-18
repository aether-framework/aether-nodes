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

import de.splatgames.aether.nodes.diagnostic.message.Arg;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;

import java.io.Serial;

/**
 * Reports that a periodic execution check observed cancellation or thread interruption.
 *
 * <p>Own cancellation takes precedence over linked cancellation, which takes precedence over interruption. Observing
 * interruption does not clear the evaluating thread's flag. Instances are immutable, stackless and thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see ExecutionContext#cancel()
 */
public final class EvaluationCancelled extends EvaluationAbort {

    /**
     * Preserves the serialized scalar form across releases.
     */
    @Serial
    private static final long serialVersionUID = 1L;

    /**
     * Whether the evaluating thread's interrupt flag caused cancellation.
     */
    private final boolean interrupted;

    /**
     * Whether a configured or budget-linked cancellation token caused cancellation.
     */
    private final boolean linkedCancellation;

    /**
     * Creates a cancellation abort.
     *
     * @param interrupted whether the thread interrupt flag was observed
     * @param linkedCancellation whether an effective cancellation token was observed
     * @param trace the guest stack when cancellation was observed
     * @throws NullPointerException if {@code trace} is {@code null}
     */
    EvaluationCancelled(final boolean interrupted,
            final boolean linkedCancellation,
            @NotNull final GuestStackTrace trace) {
        super(trace);
        this.interrupted = interrupted;
        this.linkedCancellation = linkedCancellation;
    }

    /**
     * Reports whether interruption caused the abort.
     *
     * @return {@code true} when the evaluating thread's interrupt flag was observed
     */
    @Contract(pure = true)
    public boolean interrupted() {
        return this.interrupted;
    }

    /**
     * Reports whether an effective cancellation token caused the abort.
     *
     * @return {@code true} for builder or budget-linked cancellation
     */
    @Contract(pure = true)
    public boolean linkedCancellation() {
        return this.linkedCancellation;
    }

    /**
     * Returns the cancellation classification.
     *
     * @return {@link AbortKind#CANCELLED}
     */
    @NotNull
    @Override
    public AbortKind kind() {
        return AbortKind.CANCELLED;
    }

    /**
     * Returns the cancellation diagnostic declaration.
     *
     * @return {@link RuntimeCodes#EVALUATION_CANCELLED}
     */
    @NotNull
    @Override
    RuntimeCodes code() {
        return RuntimeCodes.EVALUATION_CANCELLED;
    }

    /**
     * Returns the empty argument set for the fixed cancellation message.
     *
     * @return a fresh empty array
     */
    @NotNull
    @Override
    Arg[] arguments() {
        return new Arg[0];
    }
}
