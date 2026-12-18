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

import java.util.Objects;

/**
 * Describes why cooperative work ended before completing normally.
 *
 * <p>The permitted set is permanently closed to {@link Cancelled} and {@link LimitExceeded}. Cancellation carries no
 * exception identity or message; converting a reason-carrying {@link CancelledException} subtype deliberately retains
 * only the fact of cancellation. A limit reason retains a stable machine name, its configured non-negative maximum and
 * the optional operation label exactly as supplied.
 *
 * <h2>Usage</h2>
 * <!-- @formatter:off -->
 * {@snippet lang=java id=abortReason :
 * final ControlException exception =
 *         new BudgetExceededException(BudgetDimension.STEPS, 1_024L, "expansion");
 * final AbortReason reason = AbortReason.of(exception);
 * return switch (reason) {
 *     case AbortReason.Cancelled ignored -> "cancelled";
 *     case AbortReason.LimitExceeded limit -> limit.limit() + ": " + limit.maximum();
 * };
 * }
 * <!-- @formatter:on -->
 *
 * <h2>Thread safety</h2>
 * Both permitted records are immutable and thread-safe.
 *
 * <h2>Performance</h2>
 * Conversion and every generated record operation take constant time. Record equality and hashing inspect only the
 * fixed component set.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see Outcome.Aborted
 */
public sealed interface AbortReason permits AbortReason.Cancelled, AbortReason.LimitExceeded {

    /**
     * Represents cancellation without retaining a throwable, message or module-specific reason.
     *
     * <p>All instances are equal, have hash code {@code 0} and render as {@code Cancelled[]}.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     * @see CancelledException
     */
    record Cancelled() implements AbortReason {
    }

    /**
     * Represents exhaustion of one named non-negative resource limit.
     *
     * <p>The machine name is non-blank and remains independent of enum spelling. Budget dimensions use
     * {@code steps}, {@code depth}, {@code size} and {@code time}. The maximum is measured in the named limit's unit;
     * {@code time} uses milliseconds. The optional label is retained unchanged, including an empty string.
     *
     * @param limit the stable non-blank lower-case machine name of the exhausted limit
     * @param maximum the configured maximum in the unit identified by {@code limit}
     * @param label the operation label, including an empty label if supplied, or {@code null} when absent
     * @author Erik Pförtner
     * @since 0.1.0
     * @see BudgetExceededException
     */
    record LimitExceeded(@NotNull String limit,
                         @Range(from = 0, to = Long.MAX_VALUE) long maximum,
                         @Nullable String label) implements AbortReason {

        /**
         * Validates the machine name and non-negative maximum before storing the components.
         *
         * @throws NullPointerException if {@code limit} is {@code null}
         * @throws IllegalArgumentException if {@code limit} is blank or {@code maximum} is negative
         */
        @SuppressWarnings("RequireJavadocComplete")
        public LimitExceeded {
            Objects.requireNonNull(limit, "limit");
            if (limit.isBlank()) {
                throw new IllegalArgumentException("limit must not be blank");
            }
            if (maximum < 0L) {
                throw new IllegalArgumentException("maximum must not be negative: " + maximum);
            }
        }
    }

    /**
     * Converts a stackless cooperative-control exception into a stable value.
     *
     * <p>A budget exhaustion becomes a {@link LimitExceeded} with a literal machine name for its dimension. Every
     * cancellation exception, including a module-specific subclass, becomes a fresh component-less {@link Cancelled}
     * value and loses its throwable identity and message.
     *
     * @param exception the cooperative abort to convert
     * @return a new immutable reason
     * @throws NullPointerException if {@code exception} is {@code null}
     */
    @NotNull
    @Contract(value = "_ -> new", pure = true)
    static AbortReason of(@NotNull final ControlException exception) {
        Objects.requireNonNull(exception, "exception");
        return switch (exception) {
            case BudgetExceededException exceeded -> new LimitExceeded(
                    limitNameOf(exceeded.dimension()), exceeded.limit(), exceeded.label());
            case CancelledException ignored -> new Cancelled();
        };
    }

    /**
     * Maps a budget dimension to its stable lower-case machine name without locale-sensitive conversion.
     *
     * @param dimension the exhausted dimension
     * @return {@code steps}, {@code depth}, {@code size} or {@code time}
     */
    @NotNull
    @Contract(pure = true)
    private static String limitNameOf(@NotNull final BudgetDimension dimension) {
        return switch (dimension) {
            case STEPS -> "steps";
            case DEPTH -> "depth";
            case SIZE -> "size";
            case TIME -> "time";
        };
    }
}
