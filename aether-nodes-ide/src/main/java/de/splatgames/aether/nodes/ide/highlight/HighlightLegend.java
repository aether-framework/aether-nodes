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

package de.splatgames.aether.nodes.ide.highlight;

import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Range;
import org.jetbrains.annotations.Unmodifiable;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/**
 * Assigns stable indices to standard and language-specific highlight kinds.
 *
 * <p>Every legend begins with the 24 standard kinds in declaration order. Custom kinds follow in caller order and must
 * name a super type that is either standard or appears earlier in the same custom list. The closure rule lets
 * downstream consumers fall back without encountering an unregistered kind.
 *
 * <h2>Usage</h2>
 * <!-- @formatter:off -->
 * {@snippet lang=java id=customHighlightKinds :
 * final HighlightKind domainType = HighlightKind.custom("domainType", HighlightKind.TYPE);
 * final LanguageFeatures features = LanguageFeatures.builder("blocks")
 *         .syntax(SYNTAX)
 *         .customHighlightKinds(List.of(domainType))
 *         .build();
 * final HighlightLegend legend = features.highlightLegend();
 * return domainType.name() + "@" + legend.indexOf(domainType);
 * }
 * <!-- @formatter:on -->
 *
 * <h2>Thread safety</h2>
 * Instances are immutable and thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see de.splatgames.aether.nodes.ide.LanguageFeatures.Builder#customHighlightKinds(List)
 */
public final class HighlightLegend {

    /**
     * Maximum number of kinds addressable by the legend index.
     */
    private static final int MAXIMUM_KIND_COUNT = 65_536;

    /**
     * Shared standard-only legend.
     */
    @NotNull
    private static final HighlightLegend STANDARD = new HighlightLegend(List.of());

    /**
     * Standard kinds followed by validated custom kinds.
     */
    @NotNull
    private final List<HighlightKind> kinds;

    /**
     * Kind-to-index lookup, never used for output iteration.
     */
    @NotNull
    private final Map<HighlightKind, Integer> indices;

    /**
     * Number of custom kinds in the legend.
     */
    private final int customCount;

    /**
     * Validates and captures one custom-kind sequence.
     *
     * @param customKinds the non-null copied custom-kind list
     * @throws IllegalArgumentException if a kind is standard, duplicated, out of super-type order or over the limit
     */
    private HighlightLegend(@NotNull final List<HighlightKind> customKinds) {
        if (customKinds.size() > MAXIMUM_KIND_COUNT - HighlightKind.standard().size()) {
            throw new IllegalArgumentException("too many custom highlight kinds: " + customKinds.size());
        }
        final Set<String> names = new HashSet<>();
        final Set<HighlightKind> available = new HashSet<>(HighlightKind.standard());
        for (final HighlightKind kind : customKinds) {
            if (kind.isStandard()) {
                throw new IllegalArgumentException("standard kinds are always part of the legend: " + kind.name());
            }
            if (!names.add(kind.name())) {
                throw new IllegalArgumentException("duplicate custom highlight kind: " + kind.name());
            }
            final HighlightKind superType = kind.superType();
            if (superType == null || !available.contains(superType)) {
                throw new IllegalArgumentException(
                        "super type must be standard or registered earlier: " + kind.name());
            }
            available.add(kind);
        }

        final ArrayList<HighlightKind> all = new ArrayList<>(HighlightKind.standard().size() + customKinds.size());
        all.addAll(HighlightKind.standard());
        all.addAll(customKinds);
        this.kinds = List.copyOf(all);
        final HashMap<HighlightKind, Integer> builtIndices = new HashMap<>();
        for (int index = 0; index < this.kinds.size(); index++) {
            builtIndices.put(this.kinds.get(index), index);
        }
        this.indices = Map.copyOf(builtIndices);
        this.customCount = customKinds.size();
    }

    /**
     * Returns the shared standard-only legend.
     *
     * @return the legend containing exactly the 24 standard kinds and ten standard modifiers
     */
    @NotNull
    @Contract(pure = true)
    public static HighlightLegend standard() {
        return STANDARD;
    }

    /**
     * Creates a legend with custom kinds appended in caller order.
     *
     * @param customKinds custom kinds in super-type-before-subtype order
     * @return a new immutable legend
     * @throws NullPointerException if the list or an element is {@code null}
     * @throws IllegalArgumentException if a standard kind is supplied, a name repeats, a super type is unavailable or
     *                                  more than 65,512 custom kinds are supplied
     */
    @NotNull
    @Contract("_ -> new")
    public static HighlightLegend of(@NotNull final List<HighlightKind> customKinds) {
        return new HighlightLegend(List.copyOf(Objects.requireNonNull(customKinds, "customKinds")));
    }

    /**
     * Returns all kinds in stable legend order.
     *
     * @return standard kinds followed by custom kinds in registration order
     */
    @NotNull
    @Unmodifiable
    @Contract(pure = true)
    public List<HighlightKind> kinds() {
        return this.kinds;
    }

    /**
     * Returns all supported modifiers in stable bit order.
     *
     * @return the shared immutable standard-modifier list
     */
    @NotNull
    @Unmodifiable
    @Contract(pure = true)
    public List<HighlightModifier> modifiers() {
        return HighlightModifier.standard();
    }

    /**
     * Returns the stable index assigned to a registered kind.
     *
     * @param kind the kind to locate by value
     * @return an index from 0 through 65,535
     * @throws NullPointerException if {@code kind} is {@code null}
     * @throws IllegalArgumentException if the kind is absent from the legend
     */
    @Contract(pure = true)
    public @Range(from = 0, to = 65_535) int indexOf(@NotNull final HighlightKind kind) {
        Objects.requireNonNull(kind, "kind");
        final Integer index = this.indices.get(kind);
        if (index == null) {
            throw new IllegalArgumentException(
                    "highlight kind " + kind + " is not registered; register it with "
                            + "LanguageFeatures.Builder.customHighlightKinds");
        }
        return index;
    }

    /**
     * Reports whether a kind is registered by value.
     *
     * @param kind the kind to test
     * @return {@code true} when the kind has an index
     * @throws NullPointerException if {@code kind} is {@code null}
     */
    @Contract(pure = true)
    public boolean contains(@NotNull final HighlightKind kind) {
        return this.indices.containsKey(Objects.requireNonNull(kind, "kind"));
    }

    /**
     * Compares legends by ordered kinds.
     *
     * @param other the candidate value
     * @return {@code true} when both legends contain value-equal kinds in the same order
     */
    @Override
    public boolean equals(@Nullable final Object other) {
        return this == other || other instanceof HighlightLegend legend && this.kinds.equals(legend.kinds);
    }

    /**
     * Returns the ordered-kind hash.
     *
     * @return the deterministic list hash
     */
    @Override
    public int hashCode() {
        return this.kinds.hashCode();
    }

    /**
     * Returns a bounded legend summary.
     *
     * @return standard and custom kind counts
     */
    @NotNull
    @Override
    public String toString() {
        return "HighlightLegend[24 standard kinds, " + this.customCount + " custom]";
    }
}
