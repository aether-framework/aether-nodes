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

import de.splatgames.aether.nodes.kit.config.ConfigProvenance;
import de.splatgames.aether.nodes.kit.config.Definition;
import de.splatgames.aether.nodes.kit.config.merge.MergeContext;
import de.splatgames.aether.nodes.kit.config.merge.MergeOutcome;
import de.splatgames.aether.nodes.kit.config.merge.MergeStrategy;
import de.splatgames.aether.nodes.kit.config.value.ConfigValue;
import de.splatgames.aether.nodes.kit.config.value.ListValue;
import de.splatgames.aether.nodes.kit.config.value.UnknownValue;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.NotNull;

import java.util.List;
import java.util.Objects;

/**
 * Appends every surviving candidate into one list while preserving contribution order.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@ApiStatus.Internal
public final class AccumulateStrategy implements MergeStrategy {

    /**
     * Shared stateless strategy instance.
     */
    @NotNull
    public static final AccumulateStrategy INSTANCE = new AccumulateStrategy();

    /**
     * Prevents additional strategy instances.
     */
    private AccumulateStrategy() {
    }

    /**
     * Accumulates scalar candidates as one element and list candidates element by element.
     *
     * @param context the active leaf context
     * @return an accumulated list or the latest unknown candidate value
     * @throws NullPointerException if {@code context} is {@code null}
     */
    @Override
    @NotNull
    public MergeOutcome merge(@NotNull final MergeContext context) {
        Objects.requireNonNull(context, "context");
        final ListBuilder builder = new ListBuilder(context);
        UnknownValue unknown = null;
        boolean firstCandidate = true;
        for (final Definition candidate : context.candidates()) {
            final ConfigValue value = context.valueOf(candidate);
            if (value instanceof final UnknownValue unknownValue) {
                unknown = unknownValue;
            } else if (firstCandidate && value instanceof ListValue) {
                builder.seedWholeList(candidate, value);
            } else {
                builder.append(candidate, value);
            }
            firstCandidate = false;
        }
        final List<Definition> candidates = context.candidates();
        final ConfigValue result = unknown == null ? builder.build() : unknown;
        return MergeOutcome.merged(
                result,
                ConfigProvenance.Kind.ACCUMULATED,
                candidates.getLast(),
                candidates,
                List.of());
    }

    /**
     * Returns the stable built-in strategy name.
     *
     * @return {@code accumulate}
     */
    @Override
    @NotNull
    public String toString() {
        return "accumulate";
    }
}
