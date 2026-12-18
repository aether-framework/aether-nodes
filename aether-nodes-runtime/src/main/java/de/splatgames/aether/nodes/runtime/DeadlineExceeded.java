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
import java.time.Duration;
import java.util.Objects;

/**
 * Reports that a periodic execution check observed the effective elapsed-time deadline.
 *
 * <p>The effective deadline is the earlier of the execution limit and a linked budget's remaining time. It may be zero
 * when that budget was already out of time as the context was built. Instances are immutable, stackless and
 * thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see ExecutionLimits#deadline()
 */
public final class DeadlineExceeded extends EvaluationAbort {

    /**
     * Preserves the serialized scalar form across releases.
     */
    @Serial
    private static final long serialVersionUID = 1L;

    /**
     * Effective elapsed-time deadline.
     */
    @NotNull
    private final Duration deadline;

    /**
     * Creates a deadline abort.
     *
     * @param deadline the non-negative effective deadline
     * @param trace the guest stack when expiry was observed
     * @throws NullPointerException if {@code deadline} or {@code trace} is {@code null}
     */
    DeadlineExceeded(@NotNull final Duration deadline, @NotNull final GuestStackTrace trace) {
        super(trace);
        this.deadline = Objects.requireNonNull(deadline, "deadline");
    }

    /**
     * Returns the effective elapsed-time deadline.
     *
     * @return the non-negative duration selected at context construction
     */
    @NotNull
    @Contract(pure = true)
    public Duration deadline() {
        return this.deadline;
    }

    /**
     * Returns the deadline classification.
     *
     * @return {@link AbortKind#DEADLINE}
     */
    @NotNull
    @Override
    public AbortKind kind() {
        return AbortKind.DEADLINE;
    }

    /**
     * Returns the deadline diagnostic declaration.
     *
     * @return {@link RuntimeCodes#DEADLINE_EXCEEDED}
     */
    @NotNull
    @Override
    RuntimeCodes code() {
        return RuntimeCodes.DEADLINE_EXCEEDED;
    }

    /**
     * Binds the effective deadline in truncated milliseconds.
     *
     * @return a fresh one-element argument array
     */
    @NotNull
    @Override
    Arg[] arguments() {
        return new Arg[]{Arg.number("limit", this.deadline.toMillis())};
    }
}
