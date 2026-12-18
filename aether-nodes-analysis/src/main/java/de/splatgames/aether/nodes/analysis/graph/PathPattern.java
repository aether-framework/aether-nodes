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

import java.util.ArrayDeque;
import java.util.Arrays;
import java.util.Comparator;
import java.util.List;
import java.util.Objects;

/**
 * Describes the well-formed label sequences of resolution paths.
 *
 * <p>A path pattern is an immutable regular expression over an enum of edge labels. Patterns are assembled directly in
 * Java: {@link #empty()} matches the empty path, while {@link #label(Enum)} and {@link #anyOf(Enum[])} match one edge.
 * The instance combinators form concatenation, union and repetition. For example, a lexical policy can admit any number
 * of parent edges followed by at most one import edge.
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
 * Every pattern matches at least one path. There is deliberately no empty-language value; {@code anyOf()} therefore
 * rejects an empty label set. Structural equality follows the construction tree rather than regular-language
 * equivalence. Consequently, {@code label(A).or(label(B))} differs from {@code anyOf(A, B)}, and concatenations with
 * different grouping differ even when their debug rendering is the same.
 *
 * <p>Labels in one pattern must belong to one declaring enum class. Duplicate labels in
 * {@link #anyOf(Enum[])} collapse, and the retained labels follow enum ordinal order. Each operation returns a new
 * pattern except {@link #empty()}, which returns a shared value.
 *
 * <h2>Limits and performance</h2>
 * The expanded construction tree contains at most {@value #MAX_SIZE} nodes. Shared operands count once per occurrence,
 * so {@code pattern.then(pattern)} counts the operand twice. Factory and combinator calls take constant time except
 * {@link #anyOf(Enum[])}, which sorts its labels. Equality, rendering and policy compilation walk the expanded tree
 * iteratively, without depending on the Java call stack.
 *
 * <h2>Thread safety</h2>
 * Path patterns are immutable and thread-safe.
 *
 * @param <L> the edge-label enum
 * @author Erik Pförtner
 * @since 0.1.0
 * @see LabelOrder
 * @see ScopeGraph
 */
public final class PathPattern<L extends Enum<L>> {

    /**
     * Maximum expanded node count accepted by a pattern.
     */
    public static final int MAX_SIZE = 4_096;

    /**
     * Node kind for the expression matching only the empty path.
     */
    static final byte EMPTY = 0;

    /**
     * Node kind for one position carrying one or more labels.
     */
    static final byte SET = 1;

    /**
     * Node kind for concatenation.
     */
    static final byte THEN = 2;

    /**
     * Node kind for union.
     */
    static final byte OR = 3;

    /**
     * Node kind for zero-or-more repetition.
     */
    static final byte STAR = 4;

    /**
     * Node kind for one-or-more repetition.
     */
    static final byte PLUS = 5;

    /**
     * Node kind for zero-or-one repetition.
     */
    static final byte OPTIONAL = 6;

    /**
     * Maximum number of UTF-16 units retained by a debug rendering before its ellipsis.
     */
    private static final int TEXT_LIMIT = 256;

    /**
     * Shared expression matching only the empty path.
     */
    @NotNull
    @SuppressWarnings({"rawtypes", "unchecked"})
    private static final PathPattern<?> EMPTY_PATTERN = new PathPattern(
            EMPTY, null, null, List.of(), 1, mix(EMPTY), null);

    /**
     * Expression node kind.
     */
    private final byte kind;

    /**
     * Left or unary operand, absent for leaf nodes.
     */
    @Nullable
    private final PathPattern<L> left;

    /**
     * Right operand, present only for binary nodes.
     */
    @Nullable
    private final PathPattern<L> right;

    /**
     * Ordinal-ordered labels for a set node, empty for every other node.
     */
    @NotNull
    private final List<L> labels;

    /**
     * Expanded node count, including repeated occurrences of shared operands.
     */
    private final int size;

    /**
     * Deterministic structural hash cached at construction.
     */
    private final int hash;

    /**
     * Declaring enum class of labels in the subtree, or {@code null} when the subtree has no label.
     */
    @Nullable
    private final Class<L> labelClass;

    /**
     * Creates a validated expression node.
     *
     * @param kind the expression node kind
     * @param left the left or unary operand, or {@code null}
     * @param right the right operand, or {@code null}
     * @param labels the immutable labels of a set node
     * @param size the expanded node count
     * @param hash the deterministic structural hash
     * @param labelClass the declaring enum class, or {@code null}
     */
    private PathPattern(final byte kind,
            @Nullable final PathPattern<L> left,
            @Nullable final PathPattern<L> right,
            @NotNull final List<L> labels,
            final int size,
            final int hash,
            @Nullable final Class<L> labelClass) {
        this.kind = kind;
        this.left = left;
        this.right = right;
        this.labels = labels;
        this.size = size;
        this.hash = hash;
        this.labelClass = labelClass;
    }

    /**
     * Returns the shared pattern that matches exactly the empty path.
     *
     * @param <L> the edge-label enum
     * @return the shared empty-path pattern
     */
    @NotNull
    @Contract(pure = true)
    @SuppressWarnings("unchecked")
    public static <L extends Enum<L>> PathPattern<L> empty() {
        return (PathPattern<L>) EMPTY_PATTERN;
    }

    /**
     * Creates a pattern that matches one occurrence of {@code label}.
     *
     * @param <L> the edge-label enum
     * @param label the label to match
     * @return a new single-label pattern
     * @throws NullPointerException if {@code label} is {@code null}
     */
    @NotNull
    @Contract(value = "_ -> new", pure = true)
    public static <L extends Enum<L>> PathPattern<L> label(@NotNull final L label) {
        return anyOf(Objects.requireNonNull(label, "label"));
    }

    /**
     * Creates a pattern that matches one occurrence of any supplied label.
     *
     * <p>The input array is copied before validation. Duplicate constants collapse and the stored labels follow their
     * enum ordinal order.
     *
     * @param <L> the edge-label enum
     * @param labels the non-empty set of labels to match
     * @return a new one-position pattern
     * @throws NullPointerException if {@code labels} or an element is {@code null}
     * @throws IllegalArgumentException if no label is supplied or labels have different declaring enum classes
     */
    @NotNull
    @SafeVarargs
    @Contract(value = "_ -> new", pure = true)
    public static <L extends Enum<L>> PathPattern<L> anyOf(@NotNull final L... labels) {
        Objects.requireNonNull(labels, "labels");
        if (labels.length == 0) {
            throw new IllegalArgumentException("anyOf needs at least one label");
        }
        final L[] copy = labels.clone();
        Class<L> declaringClass = null;
        for (int index = 0; index < copy.length; index++) {
            final L label = Objects.requireNonNull(copy[index], "labels[" + index + "]");
            final Class<L> currentClass = label.getDeclaringClass();
            if (declaringClass == null) {
                declaringClass = currentClass;
            } else if (declaringClass != currentClass) {
                throw differentLabelClasses(declaringClass, currentClass);
            }
        }
        Arrays.sort(copy, Comparator.comparingInt(Enum::ordinal));
        final java.util.ArrayList<L> distinct = new java.util.ArrayList<>(copy.length);
        L previous = null;
        for (final L label : copy) {
            if (label != previous) {
                distinct.add(label);
                previous = label;
            }
        }
        final List<L> storedLabels = List.copyOf(distinct);
        return new PathPattern<>(
                SET,
                null,
                null,
                storedLabels,
                1,
                hashLabels(storedLabels),
                Objects.requireNonNull(declaringClass));
    }

    /**
     * Concatenates this expression with {@code next}.
     *
     * @param next the expression matched after this expression
     * @return a new concatenation pattern
     * @throws NullPointerException if {@code next} is {@code null}
     * @throws IllegalArgumentException if the operands use different enum classes or exceed {@link #MAX_SIZE}
     */
    @NotNull
    @Contract(value = "_ -> new", pure = true)
    public PathPattern<L> then(@NotNull final PathPattern<L> next) {
        return binary(THEN, this, Objects.requireNonNull(next, "next"));
    }

    /**
     * Forms the union of this expression and {@code alternative}.
     *
     * @param alternative the alternative expression
     * @return a new union pattern
     * @throws NullPointerException if {@code alternative} is {@code null}
     * @throws IllegalArgumentException if the operands use different enum classes or exceed {@link #MAX_SIZE}
     */
    @NotNull
    @Contract(value = "_ -> new", pure = true)
    public PathPattern<L> or(@NotNull final PathPattern<L> alternative) {
        return binary(OR, this, Objects.requireNonNull(alternative, "alternative"));
    }

    /**
     * Repeats this expression zero or more times.
     *
     * @return a new repetition pattern
     * @throws IllegalArgumentException if the result exceeds {@link #MAX_SIZE}
     */
    @NotNull
    @Contract(value = "-> new", pure = true)
    public PathPattern<L> star() {
        return unary(STAR, this);
    }

    /**
     * Repeats this expression one or more times.
     *
     * @return a new repetition pattern
     * @throws IllegalArgumentException if the result exceeds {@link #MAX_SIZE}
     */
    @NotNull
    @Contract(value = "-> new", pure = true)
    public PathPattern<L> plus() {
        return unary(PLUS, this);
    }

    /**
     * Makes this expression optional, matching it zero or one time.
     *
     * @return a new optional pattern
     * @throws IllegalArgumentException if the result exceeds {@link #MAX_SIZE}
     */
    @NotNull
    @Contract(value = "-> new", pure = true)
    public PathPattern<L> optional() {
        return unary(OPTIONAL, this);
    }

    /**
     * Returns the expanded construction-tree size.
     *
     * <p>Every shared operand is counted once per occurrence in its parent expression.
     *
     * @return a value from {@code 1} through {@link #MAX_SIZE}
     */
    @Contract(pure = true)
    public @Range(from = 1, to = MAX_SIZE) int size() {
        return this.size;
    }

    /**
     * Returns the internal expression node kind used by policy compilation.
     *
     * @return one of the package node-kind constants
     */
    @Contract(pure = true)
    byte kind() {
        return this.kind;
    }

    /**
     * Returns the left or unary operand when the node kind carries one.
     *
     * @return the operand, or {@code null} for a leaf node
     */
    @Nullable
    @Contract(pure = true)
    PathPattern<L> left() {
        return this.left;
    }

    /**
     * Returns the right operand of a binary node.
     *
     * @return the right operand, or {@code null} for a leaf or unary node
     */
    @Nullable
    @Contract(pure = true)
    PathPattern<L> right() {
        return this.right;
    }

    /**
     * Returns the immutable labels of a set node.
     *
     * @return ordinal-ordered labels, or an empty list for a non-set node
     */
    @NotNull
    @Contract(pure = true)
    List<L> labels() {
        return this.labels;
    }

    /**
     * Returns the declaring enum class carried by this subtree.
     *
     * @return the label class, or {@code null} when no label occurs
     */
    @Nullable
    @Contract(pure = true)
    Class<L> labelClass() {
        return this.labelClass;
    }

    /**
     * Compares construction trees iteratively.
     *
     * @param other the candidate value, which may be {@code null}
     * @return {@code true} when both patterns have the same structural construction
     */
    @Override
    @Contract(value = "null -> false", pure = true)
    public boolean equals(@Nullable final Object other) {
        if (this == other) {
            return true;
        }
        if (!(other instanceof PathPattern<?> pattern)
                || this.hash != pattern.hash
                || this.size != pattern.size) {
            return false;
        }
        final ArrayDeque<PathPattern<?>> leftWork = new ArrayDeque<>();
        final ArrayDeque<PathPattern<?>> rightWork = new ArrayDeque<>();
        leftWork.push(this);
        rightWork.push(pattern);
        while (!leftWork.isEmpty()) {
            final PathPattern<?> first = leftWork.pop();
            final PathPattern<?> second = rightWork.pop();
            if (first == second) {
                continue;
            }
            if (first.kind != second.kind
                    || first.size != second.size
                    || first.hash != second.hash
                    || first.labelClass != second.labelClass
                    || !sameLabels(first.labels, second.labels)) {
                return false;
            }
            if (first.left != null) {
                if (second.left == null) {
                    return false;
                }
                leftWork.push(first.left);
                rightWork.push(second.left);
            } else if (second.left != null) {
                return false;
            }
            if (first.right != null) {
                if (second.right == null) {
                    return false;
                }
                leftWork.push(first.right);
                rightWork.push(second.right);
            } else if (second.right != null) {
                return false;
            }
        }
        return rightWork.isEmpty();
    }

    /**
     * Returns the cached deterministic structural hash.
     *
     * @return a hash derived from node kinds, label ordinals and operand order
     */
    @Override
    @Contract(pure = true)
    public int hashCode() {
        return this.hash;
    }

    /**
     * Renders a bounded regex-like debugging form.
     *
     * <p>The form is not a parser input. It preserves the visible operator structure needed for diagnostics and appends
     * {@code ...} after at most 256 UTF-16 units when the complete form is longer.
     *
     * @return the bounded debugging form
     */
    @NotNull
    @Override
    @Contract(pure = true)
    public String toString() {
        final StringBuilder result = new StringBuilder();
        final ArrayDeque<Object> work = new ArrayDeque<>();
        work.push(this);
        boolean truncated = false;
        render:
        while (!work.isEmpty()) {
            final Object item = work.pop();
            if (item instanceof String text) {
                if (!appendBounded(result, text)) {
                    truncated = true;
                    break;
                }
                continue;
            }
            final PathPattern<?> node = (PathPattern<?>) item;
            switch (node.kind) {
                case EMPTY -> {
                    if (!appendBounded(result, "()")) {
                        truncated = true;
                        break render;
                    }
                }
                case SET -> {
                    if (node.labels.size() > 1 && !appendBounded(result, "(")) {
                        truncated = true;
                        break render;
                    }
                    for (int index = 0; index < node.labels.size(); index++) {
                        if (index > 0 && !appendBounded(result, " | ")) {
                            truncated = true;
                            break render;
                        }
                        final Enum<?> label = node.labels.get(index);
                        if (!appendBounded(result, label.name())) {
                            truncated = true;
                            break render;
                        }
                    }
                    if (node.labels.size() > 1 && !appendBounded(result, ")")) {
                        truncated = true;
                        break render;
                    }
                }
                case THEN -> {
                    pushPattern(work, Objects.requireNonNull(node.right), node.right.kind == OR);
                    work.push(" ");
                    pushPattern(work, Objects.requireNonNull(node.left), node.left.kind == OR);
                }
                case OR -> {
                    work.push(Objects.requireNonNull(node.right));
                    work.push(" | ");
                    work.push(Objects.requireNonNull(node.left));
                }
                case STAR -> pushPostfix(work, node, "*");
                case PLUS -> pushPostfix(work, node, "+");
                case OPTIONAL -> pushPostfix(work, node, "?");
                default -> throw new AssertionError("unknown path-pattern kind " + node.kind);
            }
        }
        return finishBounded(result, truncated || !work.isEmpty());
    }

    /**
     * Creates a validated binary expression.
     *
     * @param <L> the edge-label enum
     * @param kind the binary node kind
     * @param left the left operand
     * @param right the right operand
     * @return the new binary expression
     * @throws IllegalArgumentException if the classes differ or the result is too large
     */
    @NotNull
    private static <L extends Enum<L>> PathPattern<L> binary(final byte kind,
            @NotNull final PathPattern<L> left,
            @NotNull final PathPattern<L> right) {
        final Class<L> labelClass = combinedLabelClass(left.labelClass, right.labelClass);
        final int resultSize = 1 + left.size + right.size;
        checkSize(resultSize);
        return new PathPattern<>(
                kind,
                left,
                right,
                List.of(),
                resultSize,
                hashComposite(kind, left.hash, right.hash),
                labelClass);
    }

    /**
     * Creates a validated unary expression.
     *
     * @param <L> the edge-label enum
     * @param kind the unary node kind
     * @param operand the repeated or optional operand
     * @return the new unary expression
     * @throws IllegalArgumentException if the result is too large
     */
    @NotNull
    private static <L extends Enum<L>> PathPattern<L> unary(final byte kind,
            @NotNull final PathPattern<L> operand) {
        final int resultSize = 1 + operand.size;
        checkSize(resultSize);
        return new PathPattern<>(
                kind,
                operand,
                null,
                List.of(),
                resultSize,
                hashComposite(kind, operand.hash, 0x632BE5AB),
                operand.labelClass);
    }

    /**
     * Chooses the common label class of two operands.
     *
     * @param <L> the edge-label enum
     * @param first the first class, or {@code null}
     * @param second the second class, or {@code null}
     * @return the non-null class when either operand carries one, otherwise {@code null}
     * @throws IllegalArgumentException if both classes are present and differ
     */
    @Nullable
    private static <L extends Enum<L>> Class<L> combinedLabelClass(@Nullable final Class<L> first,
            @Nullable final Class<L> second) {
        if (first != null && second != null && first != second) {
            throw differentLabelClasses(first, second);
        }
        return first == null ? second : first;
    }

    /**
     * Builds the misuse exception for two different enum classes.
     *
     * @param first the first enum class
     * @param second the second enum class
     * @return an exception naming both classes
     */
    @NotNull
    private static IllegalArgumentException differentLabelClasses(@NotNull final Class<?> first,
            @NotNull final Class<?> second) {
        return new IllegalArgumentException(
                "path pattern labels use different enum classes: " + first.getName() + " and " + second.getName());
    }

    /**
     * Rejects an expanded size above the public limit.
     *
     * @param resultSize the proposed expanded size
     * @throws IllegalArgumentException if {@code resultSize} exceeds {@link #MAX_SIZE}
     */
    private static void checkSize(final int resultSize) {
        if (resultSize > MAX_SIZE) {
            throw new IllegalArgumentException(
                    "path pattern too large: " + resultSize + " nodes, at most " + MAX_SIZE);
        }
    }

    /**
     * Compares two enum-label lists by constant identity.
     *
     * @param first the first label list
     * @param second the second label list
     * @return {@code true} when both contain the same constants in the same order
     */
    private static boolean sameLabels(@NotNull final List<?> first, @NotNull final List<?> second) {
        if (first.size() != second.size()) {
            return false;
        }
        for (int index = 0; index < first.size(); index++) {
            if (first.get(index) != second.get(index)) {
                return false;
            }
        }
        return true;
    }

    /**
     * Hashes the ordinal sequence of a set node.
     *
     * @param labels the ordinal-ordered labels
     * @return the deterministic mixed hash
     */
    private static int hashLabels(@NotNull final List<? extends Enum<?>> labels) {
        int value = 0x13579BDF ^ SET;
        for (final Enum<?> label : labels) {
            value = value * 0x9E3779B1 + label.ordinal() + 1;
        }
        return mix(value ^ labels.size());
    }

    /**
     * Hashes an ordered composite node.
     *
     * @param kind the node kind
     * @param first the first child hash
     * @param second the second child hash or unary discriminator
     * @return the deterministic mixed hash
     */
    private static int hashComposite(final byte kind, final int first, final int second) {
        int value = 0x7F4A7C15 ^ kind;
        value = value * 0x9E3779B1 + first;
        value = value * 0x9E3779B1 + second;
        return mix(value);
    }

    /**
     * Avalanches all input bits without identity-dependent state.
     *
     * @param input the value to mix
     * @return the mixed value
     */
    static int mix(final int input) {
        int value = input;
        value ^= value >>> 16;
        value *= 0x7FEB352D;
        value ^= value >>> 15;
        value *= 0x846CA68B;
        value ^= value >>> 16;
        return value;
    }

    /**
     * Pushes a pattern and optional grouping punctuation in reverse rendering order.
     *
     * @param work the rendering stack
     * @param pattern the pattern to render
     * @param parenthesized whether parentheses surround the pattern
     */
    private static void pushPattern(@NotNull final ArrayDeque<Object> work,
            @NotNull final PathPattern<?> pattern,
            final boolean parenthesized) {
        if (parenthesized) {
            work.push(")");
        }
        work.push(pattern);
        if (parenthesized) {
            work.push("(");
        }
    }

    /**
     * Pushes a postfix expression in reverse rendering order.
     *
     * @param work the rendering stack
     * @param node the postfix node
     * @param operator the postfix operator
     */
    private static void pushPostfix(@NotNull final ArrayDeque<Object> work,
            @NotNull final PathPattern<?> node,
            @NotNull final String operator) {
        final PathPattern<?> operand = Objects.requireNonNull(node.left);
        work.push(operator);
        pushPattern(work, operand, operand.kind == THEN || operand.kind == OR);
    }

    /**
     * Appends only enough text to determine whether the public rendering limit was crossed.
     *
     * @param target the rendering buffer
     * @param text the next text fragment
     * @return {@code true} when the complete fragment fit in the probe window
     */
    static boolean appendBounded(@NotNull final StringBuilder target, @NotNull final String text) {
        final int available = TEXT_LIMIT + 1 - target.length();
        if (available <= 0) {
            return false;
        }
        if (text.length() <= available) {
            target.append(text);
            return true;
        }
        target.append(text, 0, available);
        return false;
    }

    /**
     * Finishes a bounded rendering without splitting a surrogate pair at the truncation point.
     *
     * @param target the rendering buffer
     * @param incomplete whether unrendered input remains
     * @return the complete text or its ellipsized prefix
     */
    @NotNull
    static String finishBounded(@NotNull final StringBuilder target, final boolean incomplete) {
        if (!incomplete && target.length() <= TEXT_LIMIT) {
            return target.toString();
        }
        int end = Math.min(TEXT_LIMIT, target.length());
        if (end > 0
                && end < target.length()
                && Character.isHighSurrogate(target.charAt(end - 1))
                && Character.isLowSurrogate(target.charAt(end))) {
            end--;
        }
        return target.substring(0, end) + "...";
    }
}
