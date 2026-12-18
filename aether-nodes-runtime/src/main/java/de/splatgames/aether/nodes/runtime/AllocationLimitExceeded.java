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
import java.util.Objects;

/**
 * Reports a rejected language allocation charge or an exceeded measured heap guard.
 *
 * <p>A language-defined charge is rejected before allocation accounting changes. A heap-byte abort is created by an
 * evaluator that can measure the evaluating thread. Instances are immutable, stackless and thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see ExecutionContext#allocate(long)
 */
public final class AllocationLimitExceeded extends EvaluationAbort {

    /**
     * Preserves the serialized scalar form across releases.
     */
    @Serial
    private static final long serialVersionUID = 1L;

    /**
     * Inclusive configured allocation maximum.
     */
    private final long limit;

    /**
     * Rejected explicit charge or measured value.
     */
    private final long requested;

    /**
     * Unit in which the limit and request are expressed.
     */
    @NotNull
    private final AllocationUnit unit;

    /**
     * Creates an allocation abort.
     *
     * @param limit the configured maximum
     * @param requested the rejected explicit charge or measured value
     * @param unit the unit used by both values
     * @param trace the guest stack at failure
     * @throws NullPointerException if {@code unit} or {@code trace} is {@code null}
     */
    AllocationLimitExceeded(final long limit,
            final long requested,
            @NotNull final AllocationUnit unit,
            @NotNull final GuestStackTrace trace) {
        super(trace);
        this.limit = limit;
        this.requested = requested;
        this.unit = Objects.requireNonNull(unit, "unit");
    }

    /**
     * Returns the inclusive configured maximum.
     *
     * @return the allocation-unit or byte limit
     */
    @Contract(pure = true)
    public @Range(from = 0, to = Long.MAX_VALUE) long limit() {
        return this.limit;
    }

    /**
     * Returns the rejected explicit charge or measured value.
     *
     * @return the non-negative rejected value
     */
    @Contract(pure = true)
    public @Range(from = 0, to = Long.MAX_VALUE) long requested() {
        return this.requested;
    }

    /**
     * Returns the unit in which the values are expressed.
     *
     * @return the language-defined or heap-byte unit
     */
    @NotNull
    @Contract(pure = true)
    public AllocationUnit unit() {
        return this.unit;
    }

    /**
     * Returns the allocation classification.
     *
     * @return {@link AbortKind#ALLOCATION}
     */
    @NotNull
    @Override
    public AbortKind kind() {
        return AbortKind.ALLOCATION;
    }

    /**
     * Selects the language-unit or heap-byte diagnostic declaration.
     *
     * @return {@code AN0653} for units or {@code AN0654} for heap bytes
     */
    @NotNull
    @Override
    RuntimeCodes code() {
        return this.unit == AllocationUnit.UNITS
                ? RuntimeCodes.ALLOCATION_LIMIT_EXCEEDED : RuntimeCodes.HEAP_GUARD_EXCEEDED;
    }

    /**
     * Binds arguments required by the selected allocation diagnostic.
     *
     * @return a fresh argument array
     */
    @NotNull
    @Override
    Arg[] arguments() {
        if (this.unit == AllocationUnit.UNITS) {
            return new Arg[]{Arg.number("limit", this.limit), Arg.number("requested", this.requested)};
        }
        return new Arg[]{Arg.number("limit", this.limit)};
    }
}
