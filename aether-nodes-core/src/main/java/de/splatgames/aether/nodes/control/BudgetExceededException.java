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

package de.splatgames.aether.nodes.control;

import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Range;

import java.io.Serial;
import java.util.Objects;

/**
 * Aborts cooperative work after one resource dimension reaches its configured limit.
 *
 * <p>A {@link Budget} creates one stackless instance for its first exhaustion and rethrows that same instance from
 * every later charging or checking operation. The recorded limit uses steps for {@link BudgetDimension#STEPS}, nesting
 * levels
 * for {@link BudgetDimension#DEPTH}, language-defined units for {@link BudgetDimension#SIZE}, and milliseconds for
 * {@link BudgetDimension#TIME}. Code enforcing a limit outside {@code Budget} may construct an instance directly.
 *
 * <h2>Thread safety</h2>
 * Instances are immutable and thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see Budget#exhaust(BudgetDimension)
 */
public final class BudgetExceededException extends ControlException {

    /**
     * Serialization version for the budget exception representation.
     */
    @Serial
    private static final long serialVersionUID = 1L;

    /**
     * Resource dimension that was exhausted first.
     */
    private final BudgetDimension dimension;

    /**
     * Configured limit in the unit associated with {@link #dimension}.
     */
    private final long limit;

    /**
     * Optional operation label appended to the exception message.
     */
    @Nullable
    private final String label;

    /**
     * Creates a stackless budget-exhaustion signal.
     *
     * <p>An empty non-null label is accepted and contributes the literal suffix {@code " in "}.
     *
     * @param dimension the exhausted resource dimension
     * @param limit the non-negative configured limit in the dimension's unit
     * @param label the operation label, or {@code null} for no label
     * @throws NullPointerException if {@code dimension} is {@code null}
     * @throws IllegalArgumentException if {@code limit} is negative
     */
    public BudgetExceededException(@NotNull final BudgetDimension dimension,
                                   @Range(from = 0, to = Long.MAX_VALUE) final long limit,
                                   @Nullable final String label) {
        Objects.requireNonNull(dimension, "dimension");
        if (limit < 0L) {
            throw new IllegalArgumentException("limit must not be negative: " + limit);
        }
        super(messageFor(dimension, limit, label), false);
        this.dimension = dimension;
        this.limit = limit;
        this.label = label;
    }

    /**
     * Returns the resource dimension that exhausted the budget.
     *
     * @return the first exhausted dimension
     */
    @NotNull
    @Contract(pure = true)
    public BudgetDimension dimension() {
        return this.dimension;
    }

    /**
     * Returns the configured limit in the dimension's documented unit.
     *
     * @return steps, nesting levels, size units, or milliseconds according to {@link #dimension()}
     */
    @Contract(pure = true)
    public @Range(from = 0, to = Long.MAX_VALUE) long limit() {
        return this.limit;
    }

    /**
     * Returns the operation label attached at exhaustion.
     *
     * @return the label, including an empty label if supplied, or {@code null} when absent
     */
    @Nullable
    @Contract(pure = true)
    public String label() {
        return this.label;
    }

    /**
     * Formats the stable, locale-independent message for a validated exhaustion.
     *
     * @param dimension the exhausted dimension
     * @param limit the non-negative limit
     * @param label the optional operation label
     * @return the complete exception message
     */
    @NotNull
    private static String messageFor(@NotNull final BudgetDimension dimension, final long limit,
                                     @Nullable final String label) {
        final String base = switch (dimension) {
            case STEPS -> "step limit of " + limit + " exceeded";
            case DEPTH -> "nesting depth limit of " + limit + " exceeded";
            case SIZE -> "size limit of " + limit + " units exceeded";
            case TIME -> "time limit of " + limit + " ms exceeded";
        };
        return label == null ? base : base + " in " + label;
    }
}
