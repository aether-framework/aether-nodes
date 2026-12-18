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

package de.splatgames.aether.nodes.analysis.graph;

import org.jetbrains.annotations.CheckReturnValue;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Range;
import org.jetbrains.annotations.Unmodifiable;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.List;
import java.util.Objects;

/**
 * Orders edge labels and a scope's own declarations into shadowing tiers.
 *
 * <p>Resolution examines lower-numbered tiers before higher-numbered tiers at each step. Labels in the same tier are
 * incomparable. The declarations marker occupies exactly one tier and may share it with labels through
 * {@link Builder#declarationsWith(Enum[])}. Labels omitted from explicit builder calls are grouped in one final tier in
 * enum ordinal order.
 *
 * <h2>Usage</h2>
 * A builder may place import edges before or after declarations and leave fallback labels unmentioned. If
 * {@code declarationsWith} is not called, declarations form the first tier by themselves.
 * <!-- @formatter:off -->
 * {@snippet lang=java id=analysisLabelOrder :
 * enum Label {
 *     PARENT,
 *     NAMED_IMPORT,
 *     STAR_IMPORT
 * }
 * final LabelOrder<Label> order = LabelOrder.builder(Label.class)
 *         .tier(Label.NAMED_IMPORT)
 *         .declarationsWith()
 *         .tier(Label.STAR_IMPORT)
 *         .build();
 * return order.tierCount() + " " + order.declarationsTier() + " " + order.tierOf(Label.PARENT);
 * }
 * <!-- @formatter:on -->
 * The unmentioned {@code PARENT} label is placed in the final tier.
 *
 * <h2>Contract</h2>
 * Every constant of the label enum occurs in exactly one tier. A label cannot be supplied twice, either in one call or
 * across calls. A duplicate-label exception names the label and its builder-tier index; that index is the prospective
 * builder position and can differ from the completed order when {@link Builder#build()} inserts declarations first.
 * Failed calls leave the builder unchanged. {@link Builder#build()} snapshots its current state; the builder remains
 * usable, and changes to it do not affect built orders.
 *
 * <h2>Thread safety</h2>
 * Label orders are immutable and thread-safe. Builders are mutable and confined to one thread.
 *
 * @param <L> the edge-label enum
 * @author Erik Pförtner
 * @since 0.1.0
 * @see PathPattern
 * @see ScopeGraph
 */
public final class LabelOrder<L extends Enum<L>> {

    /**
     * Declaring enum class whose constants are ordered.
     */
    @NotNull
    private final Class<L> labels;

    /**
     * Immutable tiers with labels in enum ordinal order.
     */
    @NotNull
    private final List<List<L>> tiers;

    /**
     * Index of the tier containing the scope's own declarations.
     */
    private final int declarationsTier;

    /**
     * Tier index addressed by enum ordinal.
     */
    private final int[] tierOfOrdinal;

    /**
     * Deterministic structural hash cached at construction.
     */
    private final int hash;

    /**
     * Creates a complete order from a builder snapshot.
     *
     * @param labels the declaring enum class
     * @param tiers the complete immutable tier list
     * @param declarationsTier the declarations tier index
     */
    private LabelOrder(@NotNull final Class<L> labels,
            @NotNull final List<List<L>> tiers,
            final int declarationsTier) {
        this.labels = labels;
        this.tiers = tiers;
        this.declarationsTier = declarationsTier;
        this.tierOfOrdinal = new int[enumConstants(labels).length];
        for (int tier = 0; tier < tiers.size(); tier++) {
            for (final L label : tiers.get(tier)) {
                this.tierOfOrdinal[label.ordinal()] = tier;
            }
        }
        this.hash = hash(labels, tiers, declarationsTier);
    }

    /**
     * Starts an order for the constants of {@code labels}.
     *
     * @param <L> the edge-label enum
     * @param labels the declaring enum class
     * @return a new mutable builder
     * @throws NullPointerException if {@code labels} is {@code null}
     * @throws IllegalArgumentException if {@code labels} is not an enum class
     */
    @NotNull
    @CheckReturnValue
    @Contract("_ -> new")
    public static <L extends Enum<L>> Builder<L> builder(@NotNull final Class<L> labels) {
        Objects.requireNonNull(labels, "labels");
        if (!labels.isEnum()) {
            throw new IllegalArgumentException("label class is not an enum: " + labels.getName());
        }
        return new Builder<>(labels, enumConstants(labels));
    }

    /**
     * Returns the declaring enum class whose labels are ordered.
     *
     * @return the exact class supplied to {@link #builder(Class)}
     */
    @NotNull
    @Contract(pure = true)
    public Class<L> labels() {
        return this.labels;
    }

    /**
     * Returns the number of shadowing tiers, including the declarations tier.
     *
     * @return at least one tier
     */
    @Contract(pure = true)
    public @Range(from = 1, to = Integer.MAX_VALUE) int tierCount() {
        return this.tiers.size();
    }

    /**
     * Returns the tier containing the scope's own declarations.
     *
     * @return an index from zero through {@code tierCount() - 1}
     */
    @Contract(pure = true)
    public @Range(from = 0, to = Integer.MAX_VALUE) int declarationsTier() {
        return this.declarationsTier;
    }

    /**
     * Returns the labels in one tier in enum ordinal order.
     *
     * <p>The declarations marker is not represented in the returned list. Consequently, a declarations-only tier is an
     * empty immutable list.
     *
     * @param index the tier index
     * @return the immutable labels of the tier
     * @throws IndexOutOfBoundsException if {@code index} is outside {@code [0, tierCount())}
     */
    @NotNull
    @Contract(pure = true)
    public @Unmodifiable List<L> tier(
            @Range(from = 0, to = Integer.MAX_VALUE) final int index) {
        return this.tiers.get(index);
    }

    /**
     * Returns the tier assigned to {@code label}.
     *
     * @param label the label to locate
     * @return an index from zero through {@code tierCount() - 1}
     * @throws NullPointerException if {@code label} is {@code null}
     * @throws IllegalArgumentException if {@code label} belongs to another enum class
     */
    @Contract(pure = true)
    public @Range(from = 0, to = Integer.MAX_VALUE) int tierOf(@NotNull final L label) {
        Objects.requireNonNull(label, "label");
        if (label.getDeclaringClass() != this.labels) {
            throw new IllegalArgumentException(
                    "label " + label.name() + " belongs to " + label.getDeclaringClass().getName()
                            + ", expected " + this.labels.getName());
        }
        return this.tierOfOrdinal[label.ordinal()];
    }

    /**
     * Compares the label class, declarations position and ordinal-ordered tiers.
     *
     * @param other the candidate value, which may be {@code null}
     * @return {@code true} when both values describe the same tier order
     */
    @Override
    @Contract(value = "null -> false", pure = true)
    public boolean equals(@Nullable final Object other) {
        if (this == other) {
            return true;
        }
        if (!(other instanceof LabelOrder<?> order)
                || this.labels != order.labels
                || this.declarationsTier != order.declarationsTier
                || this.hash != order.hash
                || this.tiers.size() != order.tiers.size()) {
            return false;
        }
        for (int tier = 0; tier < this.tiers.size(); tier++) {
            final List<L> first = this.tiers.get(tier);
            final List<?> second = order.tiers.get(tier);
            if (first.size() != second.size()) {
                return false;
            }
            for (int index = 0; index < first.size(); index++) {
                if (first.get(index) != second.get(index)) {
                    return false;
                }
            }
        }
        return true;
    }

    /**
     * Returns the cached deterministic tier hash.
     *
     * @return a hash derived from the class name, declarations tier, tier boundaries and label ordinals
     */
    @Override
    @Contract(pure = true)
    public int hashCode() {
        return this.hash;
    }

    /**
     * Renders the tiers as a bounded shadowing-order description.
     *
     * <p>The complete form is retained through 256 UTF-16 units; a longer form is replaced by that bounded prefix and
     * {@code ...} without splitting a surrogate pair.
     *
     * @return an ordinal-stable form beginning with {@code LabelOrder[}
     */
    @NotNull
    @Override
    @Contract(pure = true)
    public String toString() {
        final StringBuilder result = new StringBuilder();
        boolean complete = PathPattern.appendBounded(result, "LabelOrder[");
        render:
        for (int tier = 0; complete && tier < this.tiers.size(); tier++) {
            if (tier > 0) {
                complete = PathPattern.appendBounded(result, " < ");
            }
            if (!complete || !PathPattern.appendBounded(result, "{")) {
                complete = false;
                break;
            }
            boolean needsSeparator = false;
            if (tier == this.declarationsTier) {
                complete = PathPattern.appendBounded(result, "declarations");
                needsSeparator = true;
            }
            final List<L> tierLabels = this.tiers.get(tier);
            for (final L label : tierLabels) {
                if (needsSeparator && !PathPattern.appendBounded(result, ", ")) {
                    complete = false;
                    break render;
                }
                if (!PathPattern.appendBounded(result, label.name())) {
                    complete = false;
                    break render;
                }
                needsSeparator = true;
            }
            if (!PathPattern.appendBounded(result, "}")) {
                complete = false;
                break;
            }
        }
        if (complete) {
            complete = PathPattern.appendBounded(result, "]");
        }
        return PathPattern.finishBounded(result, !complete);
    }

    /**
     * Reads enum constants without triggering a generic-array checkcast on polluted class tokens.
     *
     * @param labels the validated enum class
     * @return its constants in ordinal order
     * @throws IllegalArgumentException if {@code labels} is not an enum class
     */
    @NotNull
    static Object[] enumConstants(@NotNull final Class<?> labels) {
        final Object[] constants = labels.getEnumConstants();
        if (constants == null) {
            throw new IllegalArgumentException("label class is not an enum: " + labels.getName());
        }
        return constants;
    }

    /**
     * Computes a deterministic hash from stable class text and ordinal structure.
     *
     * @param labels the declaring enum class
     * @param tiers the complete tier list
     * @param declarationsTier the declarations tier index
     * @return the mixed deterministic hash
     */
    private static int hash(@NotNull final Class<?> labels,
            @NotNull final List<? extends List<? extends Enum<?>>> tiers,
            final int declarationsTier) {
        int value = PathPattern.mix(labels.getName().hashCode() ^ declarationsTier);
        for (int tier = 0; tier < tiers.size(); tier++) {
            value = PathPattern.mix(value * 0x9E3779B1 + tier + 1);
            for (final Enum<?> label : tiers.get(tier)) {
                value = PathPattern.mix(value * 0x7F4A7C15 + label.ordinal() + 1);
            }
            value = PathPattern.mix(value ^ 0x632BE5AB);
        }
        return value;
    }

    /**
     * Builds a shadowing order incrementally.
     *
     * <p>Each successful call appends one tier. A failed call performs no mutation. Duplicate-label failures name the
     * label and the builder-tier index it already has. A duplicate within one call names that call's prospective
     * builder index. The completed order can differ because {@link #build()} can insert declarations before explicit
     * tiers. Builders remain usable after {@link #build()} and may create further snapshots.
     *
     * <h2>Thread safety</h2>
     * Builders are mutable and confined to one thread.
     *
     * @param <L> the edge-label enum
     * @author Erik Pförtner
     * @since 0.1.0
     * @see LabelOrder#builder(Class)
     */
    public static final class Builder<L extends Enum<L>> {

        /**
         * Declaring enum class accepted by the builder.
         */
        @NotNull
        private final Class<L> labels;

        /**
         * Enum constants in ordinal order, stored without a generic array type.
         */
        @NotNull
        private final Object[] constants;

        /**
         * Explicit tiers appended so far.
         */
        @NotNull
        private final ArrayList<List<L>> tiers;

        /**
         * Explicit tier index for each label, or {@code -1} when unmentioned.
         */
        private final int[] tierOfOrdinal;

        /**
         * Explicit declarations tier, or {@code -1} until declared.
         */
        private int declarationsTier;

        /**
         * Creates an empty builder for a validated enum class.
         *
         * @param labels the declaring enum class
         * @param constants its constants in ordinal order
         */
        private Builder(@NotNull final Class<L> labels, @NotNull final Object[] constants) {
            this.labels = labels;
            this.constants = constants.clone();
            this.tiers = new ArrayList<>();
            this.tierOfOrdinal = new int[constants.length];
            Arrays.fill(this.tierOfOrdinal, -1);
            this.declarationsTier = -1;
        }

        /**
         * Appends the tier containing declarations and the supplied labels.
         *
         * <p>An empty label list creates a declarations-only tier. The declarations tier can be defined only once.
         *
         * @param labels labels incomparable with declarations
         * @return this builder
         * @throws NullPointerException if {@code labels} or an element is {@code null}
         * @throws IllegalArgumentException if a label belongs to another enum class or was already assigned; duplicate
         * label messages name the label and its builder-tier index
         * @throws IllegalStateException if the declarations tier is already defined
         */
        @NotNull
        @SafeVarargs
        @Contract("_ -> this")
        public final Builder<L> declarationsWith(@NotNull final L... labels) {
            if (this.declarationsTier >= 0) {
                throw new IllegalStateException("the declarations tier is already defined");
            }
            final List<L> validated = this.validateTier(labels, true);
            final int tier = this.tiers.size();
            this.tiers.add(validated);
            this.assign(validated, tier);
            this.declarationsTier = tier;
            return this;
        }

        /**
         * Appends a non-empty tier containing the supplied labels.
         *
         * @param labels labels that are mutually incomparable in this tier
         * @return this builder
         * @throws NullPointerException if {@code labels} or an element is {@code null}
         * @throws IllegalArgumentException if the tier is empty, a label belongs to another enum class, or a label was
         * already assigned; duplicate label messages name the label and its builder-tier index
         */
        @NotNull
        @SafeVarargs
        @Contract("_ -> this")
        public final Builder<L> tier(@NotNull final L... labels) {
            final List<L> validated = this.validateTier(labels, false);
            final int tier = this.tiers.size();
            this.tiers.add(validated);
            this.assign(validated, tier);
            return this;
        }

        /**
         * Creates an immutable snapshot and adds all unmentioned labels as one final tier.
         *
         * <p>If no declarations tier was defined, a declarations-only tier is inserted first. No empty final tier is
         * added when every enum constant was mentioned.
         *
         * @return a new immutable order snapshot
         */
        @NotNull
        @CheckReturnValue
        public LabelOrder<L> build() {
            final ArrayList<List<L>> result = new ArrayList<>(this.tiers.size() + 2);
            final int resultDeclarationsTier;
            if (this.declarationsTier < 0) {
                result.add(List.of());
                resultDeclarationsTier = 0;
            } else {
                resultDeclarationsTier = this.declarationsTier;
            }
            result.addAll(this.tiers);
            final ArrayList<L> unmentioned = new ArrayList<>();
            for (int ordinal = 0; ordinal < this.constants.length; ordinal++) {
                if (this.tierOfOrdinal[ordinal] < 0) {
                    unmentioned.add(this.constant(ordinal));
                }
            }
            if (!unmentioned.isEmpty()) {
                result.add(List.copyOf(unmentioned));
            }
            return new LabelOrder<>(this.labels, List.copyOf(result), resultDeclarationsTier);
        }

        /**
         * Copies and validates one prospective tier before any state changes.
         *
         * @param labels the prospective tier labels
         * @param emptyAllowed whether an empty tier is valid
         * @return an immutable ordinal-sorted label list
         * @throws NullPointerException if the array or an element is {@code null}
         * @throws IllegalArgumentException if the tier violates a label rule
         */
        @NotNull
        private List<L> validateTier(@NotNull final L[] labels, final boolean emptyAllowed) {
            Objects.requireNonNull(labels, "labels");
            if (!emptyAllowed && labels.length == 0) {
                throw new IllegalArgumentException("a label tier needs at least one label");
            }
            final L[] copy = labels.clone();
            final boolean[] seenHere = new boolean[this.constants.length];
            for (int index = 0; index < copy.length; index++) {
                final L label = Objects.requireNonNull(copy[index], "labels[" + index + "]");
                if (label.getDeclaringClass() != this.labels) {
                    throw new IllegalArgumentException(
                            "label " + label.name() + " belongs to " + label.getDeclaringClass().getName()
                                    + ", expected " + this.labels.getName());
                }
                final int ordinal = label.ordinal();
                final int priorTier = this.tierOfOrdinal[ordinal];
                if (priorTier >= 0) {
                    throw duplicate(label, priorTier);
                }
                if (seenHere[ordinal]) {
                    throw duplicate(label, this.tiers.size());
                }
                seenHere[ordinal] = true;
            }
            Arrays.sort(copy, Comparator.comparingInt(Enum::ordinal));
            return List.copyOf(Arrays.asList(copy));
        }

        /**
         * Commits validated labels to the ordinal assignment table.
         *
         * @param labels the validated labels
         * @param tier their tier index
         */
        private void assign(@NotNull final List<L> labels, final int tier) {
            for (final L label : labels) {
                this.tierOfOrdinal[label.ordinal()] = tier;
            }
        }

        /**
         * Returns one enum constant without a generic-array checkcast.
         *
         * @param ordinal the enum ordinal
         * @return the constant at {@code ordinal}
         */
        @NotNull
        @SuppressWarnings("unchecked")
        private L constant(final int ordinal) {
            return (L) this.constants[ordinal];
        }

        /**
         * Creates the duplicate-label exception with the relevant builder-tier index.
         *
         * <p>The completed order can insert its declarations tier before explicitly added tiers. The reported builder
         * index therefore identifies the erroneous builder call rather than necessarily describing the completed order.
         *
         * @param label the duplicate label
         * @param tier the existing or prospective builder-tier index
         * @return the misuse exception
         */
        @NotNull
        private static IllegalArgumentException duplicate(@NotNull final Enum<?> label, final int tier) {
            return new IllegalArgumentException(
                    "label " + label.name() + " is already assigned to builder tier " + tier);
        }
    }
}
