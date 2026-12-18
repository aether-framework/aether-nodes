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

import de.splatgames.aether.nodes.control.Cancellation;
import de.splatgames.aether.nodes.kit.config.ConfigPath;
import de.splatgames.aether.nodes.kit.config.KeyNormalizer;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Unmodifiable;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.SequencedMap;

/**
 * Selects merge strategies by the longest exact configuration-path prefix.
 *
 * <p>An override applies when a leaf starts with its prefix, including an exact match. The deepest matching prefix
 * wins; the default strategy is used when none match. Prefix segments are compared exactly by
 * {@link #strategyFor(ConfigPath)}.
 * During {@link de.splatgames.aether.nodes.kit.config.LayeredConfig#resolve()}, policy prefixes are normalized with the
 * configuration's key normalizer. If two prefixes normalize alike, the one added later wins.
 *
 * <h2>Usage</h2>
 * <!-- @formatter:off -->
 * {@snippet lang=java id=configMergePolicy :
 * final MergePolicy policy = MergePolicy.defaults()
 *         .with(ConfigPath.of("plugins"), MergeStrategy.accumulate())
 *         .with(ConfigPath.of("security"), MergeStrategy.unify());
 * // policy.strategyFor(ConfigPath.of("plugins", "enabled")) -> accumulate
 * // policy.strategyFor(ConfigPath.of("server", "port"))    -> lastWins
 * }
 * <!-- @formatter:on -->
 *
 * <p>Policies are immutable and thread-safe. Overrides retain first-insertion order. Replacing a prefix keeps its
 * original
 * position and uses the later strategy. Each {@link #with(ConfigPath, MergeStrategy)} call copies all overrides, so
 * assembling {@code n} prefixes takes quadratic time; policies are intended to hold a small number of prefixes.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see MergeStrategy
 */
public final class MergePolicy {

    /**
     * Shared default policy.
     */
    @NotNull
    private static final MergePolicy DEFAULTS = new MergePolicy(
            MergeStrategy.lastWins(), new LinkedHashMap<>(), List.of());

    /**
     * Strategy used when no override prefix matches.
     */
    @NotNull
    private final MergeStrategy defaultStrategy;

    /**
     * Prefix overrides in stable first-insertion order.
     */
    @NotNull
    private final SequencedMap<ConfigPath, MergeStrategy> overrides;

    /**
     * Every {@link #with(ConfigPath, MergeStrategy)} assignment in call order.
     */
    @NotNull
    private final List<Assignment> assignments;

    /**
     * Creates a policy from already copied state.
     *
     * @param defaultStrategy the fallback strategy
     * @param overrides insertion-ordered overrides to snapshot
     * @param assignments every prefix assignment in call order
     * @throws NullPointerException if an argument is {@code null}
     */
    private MergePolicy(@NotNull final MergeStrategy defaultStrategy,
            @NotNull final Map<ConfigPath, MergeStrategy> overrides,
            @NotNull final List<Assignment> assignments
    ) {
        this.defaultStrategy = Objects.requireNonNull(defaultStrategy, "defaultStrategy");
        this.overrides = Collections.unmodifiableSequencedMap(new LinkedHashMap<>(
                Objects.requireNonNull(overrides, "overrides")));
        this.assignments = List.copyOf(Objects.requireNonNull(assignments, "assignments"));
    }

    /**
     * Returns the shared last-wins policy without prefix overrides.
     *
     * @return the immutable default policy
     */
    @Contract(pure = true)
    @NotNull
    public static MergePolicy defaults() {
        return DEFAULTS;
    }

    /**
     * Creates a policy using the supplied strategy for unmatched leaves.
     *
     * @param defaultStrategy the strategy used without a matching override
     * @return a new policy without prefix overrides
     * @throws NullPointerException if {@code defaultStrategy} is {@code null}
     */
    @Contract(value = "_ -> new", pure = true)
    @NotNull
    public static MergePolicy of(@NotNull final MergeStrategy defaultStrategy) {
        return new MergePolicy(
                Objects.requireNonNull(defaultStrategy, "defaultStrategy"),
                new LinkedHashMap<>(),
                List.of());
    }

    /**
     * Copies the policy with a strategy override for one exact prefix.
     *
     * @param prefix the non-empty path prefix
     * @param strategy the strategy selected below the prefix
     * @return a new policy retaining stable override order
     * @throws NullPointerException if an argument is {@code null}
     */
    @Contract(value = "_, _ -> new", pure = true)
    @NotNull
    public MergePolicy with(@NotNull final ConfigPath prefix, @NotNull final MergeStrategy strategy) {
        Objects.requireNonNull(prefix, "prefix");
        Objects.requireNonNull(strategy, "strategy");
        final LinkedHashMap<ConfigPath, MergeStrategy> copy = new LinkedHashMap<>(this.overrides);
        copy.put(prefix, strategy);
        final List<Assignment> copies = new ArrayList<>(this.assignments);
        copies.add(new Assignment(prefix, strategy));
        return new MergePolicy(this.defaultStrategy, copy, copies);
    }

    /**
     * Returns a policy whose prefix assignments use normalized path segments.
     *
     * <p>Assignments are normalized in their original call order before repeated normalized paths replace prior
     * assignments. The returned policy consequently preserves the later-assignment rule even when a repeated spelled
     * prefix retained its original position in {@link #overrides()}.
     *
     * @param normalizer the normalizer applied to every assigned prefix
     * @return an immutable policy with normalized prefix assignments
     * @throws NullPointerException if {@code normalizer} is {@code null}
     * @throws IllegalStateException if the normalizer returns an invalid segment
     */
    @Contract(value = "_ -> new", pure = true)
    @NotNull
    public MergePolicy normalized(@NotNull final KeyNormalizer normalizer) {
        return this.normalized(normalizer, Cancellation.NONE);
    }

    /**
     * Returns a normalized policy while polling the supplied cancellation token every 256 assignments.
     *
     * <p>The returned policy is identical to {@link #normalized(KeyNormalizer)} when cancellation is not requested.
     *
     * @param normalizer the normalizer applied to every assigned prefix
     * @param cancellation the cooperative cancellation token
     * @return an immutable policy with normalized prefix assignments
     * @throws NullPointerException if an argument is {@code null}
     * @throws IllegalStateException if the normalizer returns an invalid segment
     * @throws de.splatgames.aether.nodes.control.CancelledException if cancellation is requested
     */
    @NotNull
    public MergePolicy normalized(@NotNull final KeyNormalizer normalizer,
            @NotNull final Cancellation cancellation
    ) {
        Objects.requireNonNull(normalizer, "normalizer");
        Objects.requireNonNull(cancellation, "cancellation");
        final LinkedHashMap<ConfigPath, MergeStrategy> normalized = new LinkedHashMap<>();
        final List<Assignment> normalizedAssignments = new ArrayList<>(this.assignments.size());
        long index = 0;
        long nextPoll = 0;
        for (final Assignment assignment : this.assignments) {
            if (index >= nextPoll) {
                cancellation.checkCancelled();
                nextPoll += 256;
            }
            final ConfigPath prefix = normalizer.normalizePath(assignment.prefix());
            normalized.put(prefix, assignment.strategy());
            normalizedAssignments.add(new Assignment(prefix, assignment.strategy()));
            index++;
        }
        return new MergePolicy(this.defaultStrategy, normalized, normalizedAssignments);
    }

    /**
     * Returns the fallback strategy.
     *
     * @return the non-null strategy used without a matching prefix
     */
    @Contract(pure = true)
    @NotNull
    public MergeStrategy defaultStrategy() {
        return this.defaultStrategy;
    }

    /**
     * Returns prefix overrides in first-insertion order.
     *
     * @return an unmodifiable sequenced view
     */
    @Contract(pure = true)
    @NotNull
    public @Unmodifiable SequencedMap<ConfigPath, MergeStrategy> overrides() {
        return this.overrides;
    }

    /**
     * Finds the strategy associated with the longest exact prefix of a leaf.
     *
     * @param leaf the path to classify
     * @return the deepest matching override, or {@link #defaultStrategy()}
     * @throws NullPointerException if {@code leaf} is {@code null}
     */
    @Contract(pure = true)
    @NotNull
    public MergeStrategy strategyFor(@NotNull final ConfigPath leaf) {
        Objects.requireNonNull(leaf, "leaf");
        MergeStrategy selected = this.defaultStrategy;
        int selectedDepth = -1;
        for (final Map.Entry<ConfigPath, MergeStrategy> entry : this.overrides.entrySet()) {
            final ConfigPath prefix = entry.getKey();
            if (prefix.depth() >= selectedDepth && leaf.startsWith(prefix)) {
                selected = entry.getValue();
                selectedDepth = prefix.depth();
            }
        }
        return selected;
    }

    /**
     * Returns a bounded summary of the default and override count.
     *
     * @return text in the form {@code MergePolicy[default lastWins, 2 overrides]}
     */
    @Override
    @Contract(pure = true)
    @NotNull
    public String toString() {
        return "MergePolicy[default " + stableName(this.defaultStrategy) + ", "
                + this.overrides.size() + " overrides]";
    }

    /**
     * Returns a deterministic name for built-ins and a stable fallback for user strategies.
     *
     * @param strategy the strategy to name
     * @return a built-in name or {@code custom}
     */
    @Contract(pure = true)
    @SuppressWarnings("ReferenceEquality")
    @NotNull
    private static String stableName(@NotNull final MergeStrategy strategy) {
        if (strategy == MergeStrategy.lastWins()) {
            return "lastWins";
        }
        if (strategy == MergeStrategy.accumulate()) {
            return "accumulate";
        }
        if (strategy == MergeStrategy.priorities()) {
            return "priorities";
        }
        if (strategy == MergeStrategy.unify()) {
            return "unify";
        }
        return "custom";
    }

    /**
     * Retains one prefix assignment even when a later call replaces the same map key.
     *
     * @param prefix the assigned prefix
     * @param strategy the assigned strategy
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record Assignment(@NotNull ConfigPath prefix, @NotNull MergeStrategy strategy) {

        /**
         * Validates one immutable assignment.
         *
         * @throws NullPointerException if a component is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        private Assignment {
            Objects.requireNonNull(prefix, "prefix");
            Objects.requireNonNull(strategy, "strategy");
        }
    }
}
