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

import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Range;

import java.util.List;
import java.util.Objects;

/**
 * Compiles path well-formedness and per-step shadowing order into one reusable resolution policy.
 *
 * <p>The well-formedness pattern becomes a deterministic finite automaton over enum-label ordinals. The automaton is
 * not minimised: equivalent reachable states remain separate, and {@link #stateCount()} reports that unminimised count.
 * Label-order tiers are flattened beside the automaton for allocation-free resolution steps.
 *
 * <h2>Usage</h2>
 * <!-- @formatter:off -->
 * {@snippet lang=java id=analysisPathPolicy :
 * enum Label {
 *     PARENT,
 *     NAMED_IMPORT,
 *     STAR_IMPORT
 * }
 * final ResolutionPolicy<Label> lexical = ResolutionPolicy.of(Label.class,
 *         PathPattern.label(Label.PARENT).star()
 *                 .then(PathPattern.anyOf(Label.NAMED_IMPORT, Label.STAR_IMPORT).optional()),
 *         LabelOrder.builder(Label.class)
 *                 .declarationsWith()
 *                 .tier(Label.NAMED_IMPORT)
 *                 .tier(Label.STAR_IMPORT)
 *                 .tier(Label.PARENT)
 *                 .build());
 * return lexical.stateCount() + " "
 *         + lexical.accepts(List.of(Label.PARENT, Label.PARENT, Label.NAMED_IMPORT)) + " "
 *         + lexical.accepts(List.of(Label.NAMED_IMPORT, Label.PARENT));
 * }
 * <!-- @formatter:on -->
 *
 * <h2>Contract</h2>
 * The label class, pattern and order must agree. At most {@value #MAX_LABELS} enum constants and
 * {@value #MAX_STATES} reachable automaton states are accepted. Every live state is reachable from the start and can
 * reach an accepting state. An absent transition therefore proves that no continuation can make that path well formed.
 *
 * <p>{@link #accepts(List)} validates labels as it consumes them with the list's iterator. It returns immediately after
 * the first dead transition; later elements are deliberately not inspected. The operation is linear in the consumed
 * path prefix and requires no cancellation because the caller already holds the finite list.
 *
 * <h2>Equality</h2>
 * Policies compare structurally by label class, pattern and label order. Automaton arrays are derived deterministically
 * from those values and are not exposed.
 *
 * <h2>Thread safety</h2>
 * Resolution policies are immutable, thread-safe and reusable across scope graphs.
 *
 * <h2>Performance</h2>
 * Compilation is bounded by the public pattern, label and state limits. DFA states are discovered breadth first in
 * ascending label-ordinal order; equal inputs therefore produce identical state numbering and debug tables.
 *
 * @param <L> the edge-label enum
 * @author Erik Pförtner
 * @since 0.1.0
 * @see PathPattern
 * @see LabelOrder
 * @see ScopeGraph
 */
public final class ResolutionPolicy<L extends Enum<L>> {

    /**
     * Maximum number of constants in a policy's label enum.
     */
    public static final int MAX_LABELS = 64;

    /**
     * Maximum number of reachable states in the compiled DFA.
     */
    public static final int MAX_STATES = 1_024;

    /**
     * Start-state number of every compiled policy.
     */
    static final int START_STATE = 0;

    /**
     * Sentinel returned when a label has no live successor.
     */
    static final int DEAD_STATE = -1;

    /**
     * Declaring enum class accepted by the policy.
     */
    @NotNull
    private final Class<L> labels;

    /**
     * Structural well-formedness expression compiled by the policy.
     */
    @NotNull
    private final PathPattern<L> pattern;

    /**
     * Per-step shadowing order flattened by the policy.
     */
    @NotNull
    private final LabelOrder<L> order;

    /**
     * Number of enum labels and transition columns.
     */
    private final int labelCount;

    /**
     * Number of reachable, unminimised DFA states.
     */
    private final int stateCount;

    /**
     * Row-major state-by-label transition table.
     */
    private final int[] transitions;

    /**
     * Accepting-state bitset.
     */
    private final long[] accepting;

    /**
     * Label ordinals grouped by tier.
     */
    private final int[][] tierLabelOrdinals;

    /**
     * Index of the tier containing declarations.
     */
    private final int declarationsTier;

    /**
     * Tier index addressed by label ordinal.
     */
    private final int[] tierOfOrdinal;

    /**
     * Deterministic structural hash cached at construction.
     */
    private final int hash;

    /**
     * Creates a policy from already validated inputs and compiled arrays.
     *
     * @param labels the declaring enum class
     * @param pattern the source path pattern
     * @param order the source label order
     * @param constants the enum constants in ordinal order
     * @param compiled the compiled DFA arrays
     */
    private ResolutionPolicy(@NotNull final Class<L> labels,
            @NotNull final PathPattern<L> pattern,
            @NotNull final LabelOrder<L> order,
            @NotNull final Object[] constants,
            @NotNull final PathAutomatonCompiler.Compiled compiled) {
        this.labels = labels;
        this.pattern = pattern;
        this.order = order;
        this.labelCount = constants.length;
        this.stateCount = compiled.stateCount();
        this.transitions = compiled.transitions();
        this.accepting = compiled.accepting();
        this.tierLabelOrdinals = new int[order.tierCount()][];
        this.tierOfOrdinal = new int[constants.length];
        for (int tier = 0; tier < order.tierCount(); tier++) {
            final List<L> tierLabels = order.tier(tier);
            final int[] ordinals = new int[tierLabels.size()];
            for (int index = 0; index < tierLabels.size(); index++) {
                final int ordinal = tierLabels.get(index).ordinal();
                ordinals[index] = ordinal;
                this.tierOfOrdinal[ordinal] = tier;
            }
            this.tierLabelOrdinals[tier] = ordinals;
        }
        this.declarationsTier = order.declarationsTier();
        this.hash = hash(labels, pattern, order);
    }

    /**
     * Compiles a path pattern and label order for one enum class.
     *
     * <p>The enum may contain no constants. Pattern and order values are retained by identity; all generated automaton
     * and tier arrays remain internal.
     *
     * @param <L> the edge-label enum
     * @param labels the declaring edge-label enum class
     * @param wellFormed the regular expression of well-formed resolution paths
     * @param order the per-step label shadowing order
     * @return a new compiled policy
     * @throws NullPointerException if any argument is {@code null}
     * @throws IllegalArgumentException if {@code labels} is not an enum, has more than {@link #MAX_LABELS} constants,
     * the inputs use different enum classes, or compilation needs more than {@link #MAX_STATES} states
     */
    @NotNull
    @Contract("_, _, _ -> new")
    public static <L extends Enum<L>> ResolutionPolicy<L> of(@NotNull final Class<L> labels,
            @NotNull final PathPattern<L> wellFormed,
            @NotNull final LabelOrder<L> order) {
        Objects.requireNonNull(labels, "labels");
        Objects.requireNonNull(wellFormed, "wellFormed");
        Objects.requireNonNull(order, "order");
        if (!labels.isEnum()) {
            throw new IllegalArgumentException("label class is not an enum: " + labels.getName());
        }
        final Object[] constants = LabelOrder.enumConstants(labels);
        if (constants.length > MAX_LABELS) {
            throw new IllegalArgumentException(
                    "at most " + MAX_LABELS + " labels, " + labels.getName() + " has " + constants.length);
        }
        if (order.labels() != labels) {
            throw new IllegalArgumentException(
                    "label order uses " + order.labels().getName() + ", expected " + labels.getName());
        }
        final Class<L> patternClass = wellFormed.labelClass();
        if (patternClass != null && patternClass != labels) {
            throw new IllegalArgumentException(
                    "path pattern uses " + patternClass.getName() + ", expected " + labels.getName());
        }
        final PathAutomatonCompiler.Compiled compiled = PathAutomatonCompiler.compile(wellFormed, constants.length);
        return new ResolutionPolicy<>(labels, wellFormed, order, constants, compiled);
    }

    /**
     * Returns the declaring edge-label enum class.
     *
     * @return the exact class supplied at compilation
     */
    @NotNull
    @Contract(pure = true)
    public Class<L> labels() {
        return this.labels;
    }

    /**
     * Returns the source well-formedness pattern.
     *
     * @return the exact pattern supplied at compilation
     */
    @NotNull
    @Contract(pure = true)
    public PathPattern<L> pattern() {
        return this.pattern;
    }

    /**
     * Returns the source per-step shadowing order.
     *
     * @return the exact order supplied at compilation
     */
    @NotNull
    @Contract(pure = true)
    public LabelOrder<L> order() {
        return this.order;
    }

    /**
     * Returns the number of reachable states in the unminimised automaton.
     *
     * @return a value from one through {@link #MAX_STATES}
     */
    @Contract(pure = true)
    public @Range(from = 1, to = MAX_STATES) int stateCount() {
        return this.stateCount;
    }

    /**
     * Tests whether the complete label path matches the well-formedness pattern.
     *
     * <p>Iteration stops on the first dead transition. Elements after that point are not validated or otherwise read.
     *
     * @param path the label path, consumed through its iterator
     * @return {@code true} only when the complete consumed path ends in an accepting state
     * @throws NullPointerException if {@code path} or a consumed element is {@code null}
     * @throws IllegalArgumentException if a consumed element belongs to another enum class
     */
    @Contract(pure = true)
    public boolean accepts(@NotNull final List<? extends L> path) {
        Objects.requireNonNull(path, "path");
        int state = START_STATE;
        for (final L label : path) {
            final L present = Objects.requireNonNull(label, "path element");
            if (present.getDeclaringClass() != this.labels) {
                throw new IllegalArgumentException(
                        "path label " + present.name() + " belongs to " + present.getDeclaringClass().getName()
                                + ", expected " + this.labels.getName());
            }
            state = this.step(state, present.ordinal());
            if (state == DEAD_STATE) {
                return false;
            }
        }
        return this.accepting(state);
    }

    /**
     * Returns the number of transition columns.
     *
     * @return the number of enum constants, from zero through {@link #MAX_LABELS}
     */
    @Contract(pure = true)
    int labelCount() {
        return this.labelCount;
    }

    /**
     * Advances one live automaton state by one label ordinal.
     *
     * <p>{@code state} must name a live state; passing {@link #DEAD_STATE} is a caller bug. A dead result means no
     * continuation can become well formed.
     *
     * @param state the live state number
     * @param labelOrdinal the label ordinal
     * @return the next live state, or {@link #DEAD_STATE}
     */
    @Contract(pure = true)
    int step(final int state, final int labelOrdinal) {
        return this.transitions[state * this.labelCount + labelOrdinal];
    }

    /**
     * Tests whether a live state accepts the consumed path.
     *
     * @param state the live state number
     * @return {@code true} when the state is accepting
     */
    @Contract(pure = true)
    boolean accepting(final int state) {
        return (this.accepting[state / Long.SIZE] & 1L << state) != 0L;
    }

    /**
     * Returns the number of flattened shadowing tiers.
     *
     * @return at least one tier
     */
    @Contract(pure = true)
    int tierCount() {
        return this.tierLabelOrdinals.length;
    }

    /**
     * Returns the flattened declarations-tier index.
     *
     * @return the declarations tier
     */
    @Contract(pure = true)
    int declarationsTier() {
        return this.declarationsTier;
    }

    /**
     * Returns the flattened tier of one label ordinal.
     *
     * @param labelOrdinal the enum ordinal
     * @return the label's tier
     */
    @Contract(pure = true)
    int tierOfOrdinal(final int labelOrdinal) {
        return this.tierOfOrdinal[labelOrdinal];
    }

    /**
     * Returns the number of labels in a flattened tier.
     *
     * @param tier the tier index
     * @return the label count, excluding the declarations marker
     */
    @Contract(pure = true)
    int tierSize(final int tier) {
        return this.tierLabelOrdinals[tier].length;
    }

    /**
     * Returns one ascending label ordinal from a flattened tier.
     *
     * @param tier the tier index
     * @param index the index within the tier
     * @return the enum ordinal
     */
    @Contract(pure = true)
    int tierLabelOrdinal(final int tier, final int index) {
        return this.tierLabelOrdinals[tier][index];
    }

    /**
     * Renders every live transition in deterministic state and ordinal order.
     *
     * <p>Each newline-terminated row has the form {@code state[*]: LABEL->target}, where {@code *} marks an accepting
     * state. Dead transitions are omitted.
     *
     * @return the complete automaton table
     */
    @NotNull
    String automatonTable() {
        final Object[] constants = LabelOrder.enumConstants(this.labels);
        final StringBuilder result = new StringBuilder();
        for (int state = 0; state < this.stateCount; state++) {
            result.append(state);
            if (this.accepting(state)) {
                result.append('*');
            }
            result.append(':');
            for (int label = 0; label < this.labelCount; label++) {
                final int target = this.step(state, label);
                if (target != DEAD_STATE) {
                    result.append(' ')
                            .append(((Enum<?>) constants[label]).name())
                            .append("->")
                            .append(target);
                }
            }
            result.append('\n');
        }
        return result.toString();
    }

    /**
     * Compares the source values from which the deterministic arrays derive.
     *
     * @param other the candidate value, which may be {@code null}
     * @return {@code true} when label class, pattern and order are structurally equal
     */
    @Override
    @Contract(value = "null -> false", pure = true)
    public boolean equals(@Nullable final Object other) {
        if (this == other) {
            return true;
        }
        return other instanceof ResolutionPolicy<?> policy
                && this.hash == policy.hash
                && this.labels == policy.labels
                && this.pattern.equals(policy.pattern)
                && this.order.equals(policy.order);
    }

    /**
     * Returns the cached deterministic structural hash.
     *
     * @return a hash of stable class text, pattern and order
     */
    @Override
    @Contract(pure = true)
    public int hashCode() {
        return this.hash;
    }

    /**
     * Renders the label class, state count, pattern and order for diagnostics.
     *
     * @return the bounded policy description
     */
    @NotNull
    @Override
    @Contract(pure = true)
    public String toString() {
        return "ResolutionPolicy[labels=" + this.labels.getSimpleName()
                + ", states=" + this.stateCount
                + ", pattern=" + this.pattern
                + ", order=" + this.order
                + ']';
    }

    /**
     * Computes a deterministic structural hash without class or enum identity hashes.
     *
     * @param labels the label class
     * @param pattern the source pattern
     * @param order the source order
     * @return the mixed stable hash
     */
    private static int hash(@NotNull final Class<?> labels,
            @NotNull final PathPattern<?> pattern,
            @NotNull final LabelOrder<?> order) {
        int value = labels.getName().hashCode();
        value = value * 0x9E3779B1 + pattern.hashCode();
        value = value * 0x9E3779B1 + order.hashCode();
        return PathPattern.mix(value);
    }
}
