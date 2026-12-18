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
import org.jetbrains.annotations.Range;

import java.io.Serial;

/**
 * Reports an output-character charge that would exceed the evaluation's configured bound.
 *
 * <p>The rejected charge is not counted and guest output should not be published for it. Instances are immutable,
 * stackless and thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see ExecutionContext#output(long)
 */
public final class OutputLimitExceeded extends EvaluationAbort {

    /**
     * Preserves the serialized scalar form across releases.
     */
    @Serial
    private static final long serialVersionUID = 1L;

    /**
     * Inclusive configured output-character maximum.
     */
    private final long limit;

    /**
     * Rejected output-character charge.
     */
    private final long requested;

    /**
     * Creates an output-limit abort.
     *
     * @param limit the configured inclusive maximum
     * @param requested the rejected character charge
     * @param trace the guest stack at the rejected charge
     * @throws NullPointerException if {@code trace} is {@code null}
     */
    OutputLimitExceeded(final long limit, final long requested, @NotNull final GuestStackTrace trace) {
        super(trace);
        this.limit = limit;
        this.requested = requested;
    }

    /**
     * Returns the inclusive output-character maximum.
     *
     * @return the configured limit
     */
    @Contract(pure = true)
    public @Range(from = 0, to = Long.MAX_VALUE) long limit() {
        return this.limit;
    }

    /**
     * Returns the rejected character charge.
     *
     * @return the non-negative requested count
     */
    @Contract(pure = true)
    public @Range(from = 0, to = Long.MAX_VALUE) long requested() {
        return this.requested;
    }

    /**
     * Returns the output classification.
     *
     * @return {@link AbortKind#OUTPUT}
     */
    @NotNull
    @Override
    public AbortKind kind() {
        return AbortKind.OUTPUT;
    }

    /**
     * Returns the output-limit diagnostic declaration.
     *
     * @return {@link RuntimeCodes#OUTPUT_LIMIT_EXCEEDED}
     */
    @NotNull
    @Override
    RuntimeCodes code() {
        return RuntimeCodes.OUTPUT_LIMIT_EXCEEDED;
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
}
