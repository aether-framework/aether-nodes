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

package de.splatgames.aether.nodes.testkit.diagnostic;

import de.splatgames.aether.nodes.diagnostic.suggest.Suggestion;
import de.splatgames.aether.nodes.source.SourceId;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Unmodifiable;

import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * Contains source texts produced by accepted fixes and the candidate partition.
 *
 * <p>{@code texts} contains only representative units that received an applied edit. Repeated included units sharing
 * source text and resource identity collapse to their lowest source id. The map is an immutable {@link Map#copyOf(Map)}
 * result and has no iteration-order contract; callers needing deterministic output sort keys by {@link SourceId}'s
 * natural order. Applied and skipped lists retain the original suggestion instances in candidate order. Their union
 * is exactly the candidate set; filter-rejected suggestions are absent from both.
 *
 * <p>The record and all returned collections are immutable and thread-safe.
 *
 * @param texts changed text keyed by representative source id
 * @param applied original suggestions accepted in candidate order
 * @param skipped original suggestions rejected in candidate order
 * @author Erik Pförtner
 * @since 0.1.0
 * @see FixApplier
 */
public record FixResult(@NotNull @Unmodifiable Map<SourceId, String> texts,
        @NotNull @Unmodifiable List<Suggestion> applied,
        @NotNull @Unmodifiable List<Suggestion> skipped) {

    /**
     * Defensively copies every collection.
     *
     * @throws NullPointerException if a collection, key, value or element is {@code null}
     */
    @SuppressWarnings("RequireJavadocComplete")
    public FixResult {
        texts = Map.copyOf(Objects.requireNonNull(texts, "texts"));
        applied = List.copyOf(Objects.requireNonNull(applied, "applied"));
        skipped = List.copyOf(Objects.requireNonNull(skipped, "skipped"));
    }

    /**
     * Reports whether no candidate suggestion was applied.
     *
     * @return {@code true} when {@link #applied()} is empty
     */
    @Contract(pure = true)
    public boolean isEmpty() {
        return this.applied.isEmpty();
    }

    /**
     * Returns bounded collection counts without source or suggestion contents.
     *
     * @return changed-unit, applied and skipped counts
     */
    @Override
    @NotNull
    @Contract(pure = true)
    public String toString() {
        return "FixResult[units=" + this.texts.size() + ", applied=" + this.applied.size()
                + ", skipped=" + this.skipped.size() + "]";
    }
}
