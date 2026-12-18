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
import de.splatgames.aether.nodes.kit.config.Priority;
import de.splatgames.aether.nodes.kit.config.merge.MergeContext;
import de.splatgames.aether.nodes.kit.config.merge.MergeOutcome;
import de.splatgames.aether.nodes.kit.config.merge.MergeStrategy;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.NotNull;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/**
 * Selects the greatest priority group and requires that group's known values to agree.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@ApiStatus.Internal
public final class PrioritiesStrategy implements MergeStrategy {

    /**
     * Shared stateless strategy instance.
     */
    @NotNull
    public static final PrioritiesStrategy INSTANCE = new PrioritiesStrategy();

    /**
     * Prevents additional strategy instances.
     */
    private PrioritiesStrategy() {
    }

    /**
     * Unifies the greatest priority group, overrides lower groups, and rejects append operations.
     *
     * @param context the active leaf context
     * @return a winner, unified top group, or poisoned conflict
     * @throws NullPointerException if {@code context} is {@code null}
     */
    @Override
    @NotNull
    public MergeOutcome merge(@NotNull final MergeContext context) {
        Objects.requireNonNull(context, "context");
        final List<Definition> candidates = context.candidates();
        final List<Definition> appends = UnifyStrategy.appendCandidates(candidates);
        if (!appends.isEmpty()) {
            final ErrorReported proof = context.reportUnsupported(appends.getLast(), "priorities");
            return MergeOutcome.conflict(proof, appends);
        }
        if (candidates.size() == 1) {
            return MergeOutcome.winner(candidates.getFirst());
        }
        final Priority greatest = candidates.getLast().priority();
        int firstTop = candidates.size() - 1;
        while (firstTop > 0 && candidates.get(firstTop - 1).priority().compareTo(greatest) == 0) {
            firstTop--;
        }
        final List<Definition> group = List.copyOf(candidates.subList(firstTop, candidates.size()));
        if (group.size() == 1) {
            return MergeOutcome.winner(group.getFirst());
        }
        final UnifyStrategy.KnownValues known = UnifyStrategy.scanKnown(context, group);
        if (known.distinct().size() > 1) {
            final ErrorReported proof = context.reportConflict(
                    known.distinct(), known.hasUnlistedDistinctValues());
            return MergeOutcome.conflict(proof, group);
        }
        final Definition winner = known.lastKnown() == null ? group.getLast() : known.lastKnown();
        final List<Definition> overridden = new ArrayList<>(candidates.subList(0, firstTop));
        return MergeOutcome.merged(
                context.valueOf(winner),
                ConfigProvenance.Kind.UNIFIED,
                winner,
                group,
                overridden);
    }

    /**
     * Returns the stable built-in strategy name.
     *
     * @return {@code priorities}
     */
    @Override
    @NotNull
    public String toString() {
        return "priorities";
    }
}
