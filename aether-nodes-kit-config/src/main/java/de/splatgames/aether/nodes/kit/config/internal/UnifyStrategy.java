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

package de.splatgames.aether.nodes.kit.config.internal;

import de.splatgames.aether.nodes.diagnostic.report.ErrorReported;
import de.splatgames.aether.nodes.kit.config.ConfigProvenance;
import de.splatgames.aether.nodes.kit.config.Definition;
import de.splatgames.aether.nodes.kit.config.Operation;
import de.splatgames.aether.nodes.kit.config.merge.MergeContext;
import de.splatgames.aether.nodes.kit.config.merge.MergeOutcome;
import de.splatgames.aether.nodes.kit.config.merge.MergeStrategy;
import de.splatgames.aether.nodes.kit.config.value.ConfigValue;
import de.splatgames.aether.nodes.kit.config.value.UnknownValue;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/**
 * Requires every known surviving candidate to carry the same effective value.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@ApiStatus.Internal
public final class UnifyStrategy implements MergeStrategy {

    /**
     * Maximum distinct values listed by one conflict diagnostic.
     */
    static final int MAX_REPORTED = 16;

    /**
     * Shared stateless strategy instance.
     */
    @NotNull
    public static final UnifyStrategy INSTANCE = new UnifyStrategy();

    /**
     * Prevents additional strategy instances.
     */
    private UnifyStrategy() {
    }

    /**
     * Unifies known values, ignores unknown values for agreement, and rejects append operations.
     *
     * @param context the active leaf context
     * @return a winner, unified value, or poisoned conflict
     * @throws NullPointerException if {@code context} is {@code null}
     */
    @Override
    @NotNull
    public MergeOutcome merge(@NotNull final MergeContext context) {
        Objects.requireNonNull(context, "context");
        final List<Definition> appends = appendCandidates(context.candidates());
        if (!appends.isEmpty()) {
            final ErrorReported proof = context.reportUnsupported(appends.getLast(), "unify");
            return MergeOutcome.conflict(proof, appends);
        }
        final List<Definition> candidates = context.candidates();
        if (candidates.size() == 1) {
            return MergeOutcome.winner(candidates.getFirst());
        }
        final KnownValues known = scanKnown(context, candidates);
        if (known.distinct().size() > 1) {
            final ErrorReported proof = context.reportConflict(
                    known.distinct(), known.hasUnlistedDistinctValues());
            return MergeOutcome.conflict(proof, candidates);
        }
        final Definition winner = known.lastKnown() == null ? candidates.getLast() : known.lastKnown();
        return MergeOutcome.merged(
                context.valueOf(winner),
                ConfigProvenance.Kind.UNIFIED,
                winner,
                candidates,
                List.of());
    }

    /**
     * Collects append definitions in ascending candidate order.
     *
     * @param candidates the ascending candidates
     * @return a new list containing only appends
     */
    @NotNull
    static List<Definition> appendCandidates(@NotNull final List<Definition> candidates) {
        final List<Definition> appends = new ArrayList<>();
        for (final Definition candidate : candidates) {
            if (candidate.operation() == Operation.APPEND) {
                appends.add(candidate);
            }
        }
        return appends;
    }

    /**
     * Finds up to sixteen first definitions of distinct known values and detects a further distinct value.
     *
     * <p>After reaching the reporting bound, the scan continues through repeated values and stops at the first distinct
     * value that cannot be listed. This prevents a truncation note when every later candidate repeats a listed value.
     *
     * @param context the active merge context
     * @param candidates candidates to inspect in ascending order
     * @return bounded distinct representatives, the latest inspected known candidate, and truncation state
     */
    @NotNull
    static KnownValues scanKnown(@NotNull final MergeContext context,
            @NotNull final List<Definition> candidates
    ) {
        final List<Definition> distinct = new ArrayList<>();
        Definition lastKnown = null;
        boolean hasUnlistedDistinctValues = false;
        for (final Definition candidate : candidates) {
            final ConfigValue value = context.valueOf(candidate);
            if (value instanceof UnknownValue) {
                continue;
            }
            lastKnown = candidate;
            boolean found = false;
            for (final Definition representative : distinct) {
                if (value.sameAs(context.valueOf(representative))) {
                    found = true;
                    break;
                }
            }
            if (!found) {
                if (distinct.size() == MAX_REPORTED) {
                    hasUnlistedDistinctValues = true;
                    break;
                }
                distinct.add(candidate);
            }
        }
        return new KnownValues(List.copyOf(distinct), lastKnown, hasUnlistedDistinctValues);
    }

    /**
     * Returns the stable built-in strategy name.
     *
     * @return {@code unify}
     */
    @Override
    @NotNull
    public String toString() {
        return "unify";
    }

    /**
     * Holds bounded distinct representatives and the latest known candidate from one scan.
     *
     * @param distinct first definitions of distinct known values
     * @param lastKnown latest inspected known candidate, or {@code null}
     * @param hasUnlistedDistinctValues whether another distinct value was found beyond {@code distinct}
     * @author Erik Pförtner
     * @since 0.1.0
     */
    record KnownValues(@NotNull List<Definition> distinct,
            @Nullable Definition lastKnown,
            boolean hasUnlistedDistinctValues
    ) {

        /**
         * Validates one scan result.
         *
         * @throws NullPointerException if {@code distinct} is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        KnownValues {
            Objects.requireNonNull(distinct, "distinct");
        }
    }
}
