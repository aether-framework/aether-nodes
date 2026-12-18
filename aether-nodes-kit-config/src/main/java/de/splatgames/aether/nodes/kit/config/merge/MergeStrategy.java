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

package de.splatgames.aether.nodes.kit.config.merge;

import de.splatgames.aether.nodes.kit.config.internal.AccumulateStrategy;
import de.splatgames.aether.nodes.kit.config.internal.LastWinsStrategy;
import de.splatgames.aether.nodes.kit.config.internal.PrioritiesStrategy;
import de.splatgames.aether.nodes.kit.config.internal.UnifyStrategy;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;

/**
 * Selects or combines the surviving definitions of one resolved configuration leaf.
 *
 * <h2>Contract</h2>
 * <p>A resolution calls {@link #merge(MergeContext)} once per leaf with a non-empty ascending candidate list containing
 * only set and append definitions. Clears have already been applied. Implementations read effective values through
 * {@link MergeContext#valueOf(de.splatgames.aether.nodes.kit.config.Definition)} rather than directly from definitions,
 * report malformed combinations through the context, and return an outcome whose definitions partition the candidates.
 * Calling {@code valueOf} may run a deferred user computation. The context is valid only for the duration of the call
 * and must not be retained.
 *
 * <p>Implementations must be deterministic, side-effect free, and thread-safe because a policy may share one strategy
 * across concurrent resolutions. An implementation exception propagates unchanged and aborts that resolution.
 *
 * <h2>Usage</h2>
 * <p>The following strategy chooses the greatest integer and reports any non-integer candidate as a conflict.
 * <!-- @formatter:off -->
 * {@snippet lang=java id=configCustomStrategy :
 * final MergeStrategy largestInteger = context -> {
 *     final Definition first = context.candidates().getFirst();
 *     if (!(context.valueOf(first) instanceof IntegerValue(final long firstValue))) {
 *         final List<Definition> conflicting = List.of(first);
 *         return MergeOutcome.conflict(context.reportConflict(conflicting), conflicting);
 *     }
 *     Definition winner = first;
 *     long largest = firstValue;
 *     for (final Definition candidate : context.candidates().subList(1, context.candidates().size())) {
 *         if (!(context.valueOf(candidate) instanceof IntegerValue(final long value))) {
 *             final List<Definition> conflicting = List.of(candidate);
 *             return MergeOutcome.conflict(context.reportConflict(conflicting), conflicting);
 *         }
 *         if (value >= largest) {
 *             largest = value;
 *             winner = candidate;
 *         }
 *     }
 *     return MergeOutcome.winner(winner);
 * };
 * }
 * <!-- @formatter:on -->
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see MergePolicy
 * @see MergeOutcome
 */
@FunctionalInterface
public interface MergeStrategy {

    /**
     * Resolves one non-empty set of surviving candidates.
     *
     * @param context the call-scoped leaf context
     * @return an outcome containing only candidates from {@code context}
     * @throws NullPointerException if {@code context} is {@code null}
     * @throws RuntimeException if an implementation deliberately aborts the resolution
     */
    @ApiStatus.OverrideOnly
    @NotNull
    MergeOutcome merge(@NotNull final MergeContext context);

    /**
     * Returns the shared strategy that applies definitions in order and lets later sets replace earlier state.
     *
     * <p>It forces only the base extended by trailing appends and the appended values. A deferred candidate overridden
     * by the final set is never computed.
     *
     * @return the immutable last-wins singleton
     */
    @Contract(pure = true)
    @NotNull
    static MergeStrategy lastWins() {
        return LastWinsStrategy.INSTANCE;
    }

    /**
     * Returns the shared strategy that turns every surviving contribution into list elements.
     *
     * <p>It reads and therefore forces every candidate.
     *
     * @return the immutable accumulation singleton
     */
    @Contract(pure = true)
    @NotNull
    static MergeStrategy accumulate() {
        return AccumulateStrategy.INSTANCE;
    }

    /**
     * Returns the shared strategy that selects the greatest-priority group and requires that group's known values to
     * agree.
     *
     * <p>An append is rejected without forcing any candidate. Otherwise it compares values in the greatest-priority
     * group when that group has more than one candidate. Comparison stops at the first distinct value beyond the
     * sixteen listed in a conflict diagnostic, so later candidates are not forced. Lower-priority groups are never
     * forced by the strategy.
     *
     * @return the immutable priority-aware singleton
     */
    @Contract(pure = true)
    @NotNull
    static MergeStrategy priorities() {
        return PrioritiesStrategy.INSTANCE;
    }

    /**
     * Returns the shared strategy that requires every known candidate value to agree.
     *
     * <p>An append is rejected without forcing any candidate. Otherwise it compares values while seeking agreement.
     * Comparison stops at the first distinct value beyond the sixteen listed in a conflict diagnostic, so later
     * candidates are not forced.
     *
     * @return the immutable unification singleton
     */
    @Contract(pure = true)
    @NotNull
    static MergeStrategy unify() {
        return UnifyStrategy.INSTANCE;
    }
}
