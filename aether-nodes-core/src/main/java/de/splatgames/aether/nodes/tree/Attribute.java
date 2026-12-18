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

package de.splatgames.aether.nodes.tree;

import de.splatgames.aether.nodes.control.Cancellation;
import de.splatgames.aether.nodes.control.CancelledException;
import org.jetbrains.annotations.CheckReturnValue;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.Debug;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Range;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.function.BiFunction;
import java.util.function.Function;

/**
 * Memoizes a demand-driven node property and detects dependency cycles.
 *
 * <h2>Usage</h2>
 * A synthesized attribute created by {@link #of(String, Function)} keys nodes by identity. Priming it in postorder
 * makes child values available before a parent's equation runs and avoids recursive calls through the user equation.
 *
 * <!-- @formatter:off -->
 * {@snippet lang=java id=attributeMemoize :
 * @SuppressWarnings({"rawtypes", "unchecked"})
 * final Attribute<Entry, Long>[] holder = new Attribute[1];
 * final Attribute<Entry, Long> totalSize = Attribute.of("totalSize", entry -> {
 *     long size = entry.size();
 *     for (final Entry child : entry.children()) {
 *         size += holder[0].get(child);
 *     }
 *     return size;
 * });
 * holder[0] = totalSize;
 * totalSize.computeBottomUp(root, Entry::children);
 * return totalSize.get(root);
 * }
 * <!-- @formatter:on -->
 *
 * <p>{@link #byValue(String, Function)} uses {@link Object#equals(Object)} and {@link Object#hashCode()} instead. It is
 * intended for short-lived cursor values that are recreated during navigation. {@link #circular(String, Object,
 * BiFunction)} computes a bounded fixpoint, while {@link #inherited(String, Function, Function, BiFunction)} resolves
 * a root value and propagates it down a parent relation.
 *
 * <h2>Evaluation contract</h2>
 * Each successful equation result is retained strongly until {@link #reset()}. A repeated access is one memo-table
 * probe and does not invoke the equation. Equations must return non-null values. A user exception propagates unchanged,
 * leaves the current node uncached and permits a later access to retry. A non-circular self-dependency raises
 * {@link AttributeCycleException} with {@code AN0310}; a circular equation that exhausts its iteration cap raises the
 * same exception with {@code AN0311}.
 *
 * <p>Calls from synthesized and circular equations use the Java call stack supplied by those equations. Use
 * {@link #computeBottomUp(Object, TreeShape)} before reading a deeply nested synthesized or circular dependency tree.
 * Inherited parent walks and the pass loop of a circular driver are iterative. The framework never catches stack
 * exhaustion caused by recursive user code.
 *
 * <h2>Lifecycle and thread safety</h2>
 * An attribute is mutable, confined to one thread and performs no ownership check. Names need not be unique, and
 * separate instances never share state. Long-lived attributes retain their node keys strongly; call {@link #reset()}
 * when replacing a tree version. Resetting one attribute does not affect any other attribute.
 *
 * @param <N> the node key type
 * @param <V> the non-null computed value type
 * @author Erik Pförtner
 * @since 0.1.0
 * @see TreeShape
 * @see Traversal
 */
@Debug.Renderer(text = "toString()")
public final class Attribute<N, V> implements Function<N, V> {

    /**
     * Default pass cap for circular fixpoint evaluation.
     */
    private static final int DEFAULT_MAX_ITERATIONS = 200;

    /**
     * Lowest accepted circular pass cap.
     */
    private static final int MIN_MAX_ITERATIONS = 1;

    /**
     * Highest accepted circular pass cap.
     */
    private static final int MAX_MAX_ITERATIONS = 1_000_000;

    /**
     * Distinguishes factory semantics without exposing another public hierarchy.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private enum Kind {

        /**
         * Uses identity keys and ordinary dependency-cycle detection.
         */
        SYNTHESIZED,

        /**
         * Uses value keys and ordinary dependency-cycle detection.
         */
        VALUE,

        /**
         * Uses identity keys and bounded fixpoint iteration.
         */
        CIRCULAR,

        /**
         * Uses identity keys and an iterative parent walk.
         */
        INHERITED
    }

    /**
     * Retains one circular value and the pass in which it was last evaluated.
     *
     * @param value the non-null current approximation
     * @param iteration the positive pass number
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record Approximation(@NotNull Object value, int iteration) {

        /**
         * Validates one approximation before it enters the driver table.
         *
         * @throws NullPointerException if {@code value} is {@code null}
         * @throws IllegalArgumentException if {@code iteration} is not positive
         */
        @SuppressWarnings("RequireJavadocComplete")
        private Approximation {
            Objects.requireNonNull(value, "value");
            if (iteration < 1) {
                throw new IllegalArgumentException("iteration must be positive: " + iteration);
            }
        }
    }

    /**
     * Identifies the attribute in diagnostics and bounded debugging output.
     */
    @NotNull
    private final String name;

    /**
     * Selects evaluation and keying semantics.
     */
    @NotNull
    private final Kind kind;

    /**
     * Stores completed values under the factory's key relation.
     */
    @NotNull
    private final MemoTable cache;

    /**
     * Holds active non-circular nodes in evaluation order.
     */
    @NotNull
    private final ArrayList<Object> inProgress;

    /**
     * Maps active nodes to their stack positions under the same key relation as the cache.
     */
    @NotNull
    private final MemoTable inProgressIndex;

    /**
     * Evaluates synthesized and value-keyed nodes.
     */
    @Nullable
    private final Function<? super N, ? extends V> equation;

    /**
     * Supplies the least circular value before the driver reaches a node.
     */
    @Nullable
    private final V bottom;

    /**
     * Evaluates one circular node with access to the same memo.
     */
    @Nullable
    private final BiFunction<? super Attribute<N, V>, ? super N, ? extends V> circularEquation;

    /**
     * Locates the immediate inherited parent, or null at a root.
     */
    @Nullable
    private final Function<? super N, ? extends @Nullable N> parent;

    /**
     * Computes an inherited value at a parentless node.
     */
    @Nullable
    private final Function<? super N, ? extends V> atRoot;

    /**
     * Propagates a cached parent value to one child.
     */
    @Nullable
    private final BiFunction<? super V, ? super N, ? extends V> fromParent;

    /**
     * Holds identity-keyed circular approximations while a driver is active.
     */
    @Nullable
    private final MemoTable approximations;

    /**
     * Limits circular passes and remains configurable before a successful computation.
     */
    private int maxIterations = DEFAULT_MAX_ITERATIONS;

    /**
     * Identifies the pass used by nested circular accesses.
     */
    private int currentIteration;

    /**
     * Records whether a value changed during the current circular pass.
     */
    private boolean changed;

    /**
     * Records whether the current pass closed a recursive dependency.
     */
    private boolean approximationReentered;

    /**
     * Prevents nested circular accesses from starting a second driver.
     */
    private boolean driverActive;

    /**
     * Supplies cancellation polling while a circular driver runs.
     */
    @NotNull
    private Cancellation circularCancellation;

    /**
     * Creates an empty attribute with one factory-selected set of callbacks.
     *
     * @param name the validated non-blank name
     * @param kind the evaluation kind
     * @param equation the ordinary equation, or {@code null}
     * @param bottom the circular bottom value, or {@code null}
     * @param circularEquation the circular equation, or {@code null}
     * @param parent the inherited parent function, or {@code null}
     * @param atRoot the inherited root equation, or {@code null}
     * @param fromParent the inherited propagation equation, or {@code null}
     */
    private Attribute(@NotNull final String name,
            @NotNull final Kind kind,
            @Nullable final Function<? super N, ? extends V> equation,
            @Nullable final V bottom,
            @Nullable final BiFunction<? super Attribute<N, V>, ? super N, ? extends V> circularEquation,
            @Nullable final Function<? super N, ? extends @Nullable N> parent,
            @Nullable final Function<? super N, ? extends V> atRoot,
            @Nullable final BiFunction<? super V, ? super N, ? extends V> fromParent) {
        this.name = name;
        this.kind = kind;
        this.cache = kind == Kind.VALUE ? MemoTable.byValue() : MemoTable.identity();
        this.inProgress = new ArrayList<>();
        this.inProgressIndex = kind == Kind.VALUE ? MemoTable.byValue() : MemoTable.identity();
        this.equation = equation;
        this.bottom = bottom;
        this.circularEquation = circularEquation;
        this.parent = parent;
        this.atRoot = atRoot;
        this.fromParent = fromParent;
        this.approximations = kind == Kind.CIRCULAR ? MemoTable.identity() : null;
        this.circularCancellation = Cancellation.NONE;
    }

    /**
     * Creates an identity-keyed synthesized attribute.
     *
     * <p>Equal but distinct nodes are computed independently. Recursive dependencies among active nodes are rejected
     * with {@code AN0310}. The returned attribute is empty and retains no node until first use.
     *
     * @param <N> the node key type
     * @param <V> the non-null computed value type
     * @param name the non-blank diagnostic name
     * @param equation the equation called once per successfully computed node identity
     * @return a new empty identity-keyed attribute
     * @throws NullPointerException if {@code name} or {@code equation} is {@code null}
     * @throws IllegalArgumentException if {@code name} is blank
     */
    @NotNull
    @CheckReturnValue
    @Contract(value = "_, _ -> new", pure = true)
    public static <N, V> Attribute<N, V> of(@NotNull final String name,
            @NotNull final Function<? super N, ? extends V> equation) {
        return new Attribute<>(
                requireName(name),
                Kind.SYNTHESIZED,
                Objects.requireNonNull(equation, "equation"),
                null,
                null,
                null,
                null,
                null);
    }

    /**
     * Creates a value-keyed synthesized attribute.
     *
     * <p>Equal nodes share one value and one active-dependency entry. Keys must have stable, inexpensive
     * {@link Object#equals(Object)} and {@link Object#hashCode()} implementations. A deeply recursive record key can
     * exhaust the user's Java stack during a map probe; use {@link #of(String, Function)} for record trees whose value
     * equality recursively visits children.
     *
     * @param <N> the node key type
     * @param <V> the non-null computed value type
     * @param name the non-blank diagnostic name
     * @param equation the equation called once per successfully computed value key
     * @return a new empty value-keyed attribute
     * @throws NullPointerException if {@code name} or {@code equation} is {@code null}
     * @throws IllegalArgumentException if {@code name} is blank
     */
    @NotNull
    @CheckReturnValue
    @Contract(value = "_, _ -> new", pure = true)
    public static <N, V> Attribute<N, V> byValue(@NotNull final String name,
            @NotNull final Function<? super N, ? extends V> equation) {
        return new Attribute<>(
                requireName(name),
                Kind.VALUE,
                Objects.requireNonNull(equation, "equation"),
                null,
                null,
                null,
                null,
                null);
    }

    /**
     * Creates an identity-keyed circular attribute evaluated to a bounded fixpoint.
     *
     * <p>The equation receives the new attribute and may call {@link #get(Object)} through that argument. An unseen
     * dependency starts at {@code bottom}. Values compare with {@link Object#equals(Object)} after each pass. The
     * default cap is 200 passes and can be changed with {@link #withMaxIterations(int)} before a value is computed.
     * An acyclic dependency tree settles in one pass. A shared dependency can require one verification pass even
     * without a dependency cycle; a recursive dependency repeats until no value changes.
     *
     * <!-- @formatter:off -->
     * {@snippet lang=java id=attributeCircular :
     * final Map<String, String> next = Map.of("A", "B", "B", "C", "C", "A");
     * final Map<String, Integer> seed = Map.of("A", 1, "B", 5, "C", 3);
     * final Attribute<String, Integer> maximum = Attribute.circular(
     *         "maximum", 0,
     *         (self, node) -> Math.max(seed.get(node), self.get(next.get(node))));
     * return maximum.get("A");
     * }
     * <!-- @formatter:on -->
     *
     * @param <N> the node key type
     * @param <V> the non-null computed value type
     * @param name the non-blank diagnostic name
     * @param bottom the initial approximation for every reached node
     * @param equation the fixpoint equation
     * @return a new empty circular attribute
     * @throws NullPointerException if an argument is {@code null}
     * @throws IllegalArgumentException if {@code name} is blank
     */
    @NotNull
    @CheckReturnValue
    @Contract(value = "_, _, _ -> new", pure = true)
    public static <N, V> Attribute<N, V> circular(@NotNull final String name,
            @NotNull final V bottom,
            @NotNull final BiFunction<? super Attribute<N, V>, ? super N, ? extends V> equation) {
        return new Attribute<>(
                requireName(name),
                Kind.CIRCULAR,
                null,
                Objects.requireNonNull(bottom, "bottom"),
                Objects.requireNonNull(equation, "equation"),
                null,
                null,
                null);
    }

    /**
     * Creates an identity-keyed inherited attribute with an iterative parent walk.
     *
     * <p>Evaluation walks from a requested node to the nearest cached ancestor or parentless root. It then computes
     * downward, passing each cached parent value and child to {@code fromParent}. A cyclic parent relation or re-entry
     * of the child currently being propagated raises {@code AN0310}. Calling the attribute for an already cached
     * ancestor from {@code fromParent} is permitted.
     *
     * <!-- @formatter:off -->
     * {@snippet lang=java id=attributeInherited :
     * final Traversal<Entry> traversal = Traversal.over(Entry::children);
     * final ParentMap<Entry> parents = traversal.parents(root);
     * final Attribute<Entry, String> path = Attribute.inherited(
     *         "path", parents::parent, Entry::name,
     *         (parentPath, child) -> parentPath + "/" + child.name());
     * return path.get(guide);
     * }
     * <!-- @formatter:on -->
     *
     * @param <N> the node key type
     * @param <V> the non-null computed value type
     * @param name the non-blank diagnostic name
     * @param parent the immediate-parent function, returning {@code null} at a root
     * @param atRoot the equation for a parentless node
     * @param fromParent the equation receiving the parent value and current child
     * @return a new empty inherited attribute
     * @throws NullPointerException if an argument is {@code null}
     * @throws IllegalArgumentException if {@code name} is blank
     */
    @NotNull
    @CheckReturnValue
    @Contract(value = "_, _, _, _ -> new", pure = true)
    public static <N, V> Attribute<N, V> inherited(@NotNull final String name,
            @NotNull final Function<? super N, ? extends @Nullable N> parent,
            @NotNull final Function<? super N, ? extends V> atRoot,
            @NotNull final BiFunction<? super V, ? super N, ? extends V> fromParent) {
        return new Attribute<>(
                requireName(name),
                Kind.INHERITED,
                null,
                null,
                null,
                Objects.requireNonNull(parent, "parent"),
                Objects.requireNonNull(atRoot, "atRoot"),
                Objects.requireNonNull(fromParent, "fromParent"));
    }

    /**
     * Returns the caller-supplied diagnostic name.
     *
     * @return the non-blank immutable name
     */
    @NotNull
    @Contract(pure = true)
    public String name() {
        return this.name;
    }

    /**
     * Returns a cached value or evaluates the requested node.
     *
     * <p>An equation is called at most once after a successful computation and may call the same attribute for its
     * dependencies. A null result raises a {@link NullPointerException} naming the attribute and runtime node class.
     * Any exception thrown by user code propagates unchanged and leaves the current node uncached. A later call
     * retries.
     *
     * @param node the non-null node key
     * @return the non-null cached or freshly computed value
     * @throws NullPointerException if {@code node} is {@code null} or an equation returns {@code null}
     * @throws AttributeCycleException if a non-circular dependency repeats an active key or a circular attribute does
     *         not converge
     */
    @NotNull
    public V get(@NotNull final N node) {
        return this.get(node, Cancellation.NONE);
    }

    /**
     * Returns a cached value or evaluates a node with a traversal cancellation token.
     *
     * @param node the non-null node key
     * @param cancellation the token used by a circular driver
     * @return the non-null cached or freshly computed value
     * @throws CancelledException if a circular driver receives a cancellation request
     * @throws NullPointerException if {@code node} or {@code cancellation} is {@code null} or an equation returns
     *         {@code null}
     * @throws AttributeCycleException if a non-circular dependency repeats an active key or a circular attribute does
     *         not converge
     */
    @NotNull
    private V get(@NotNull final N node, @NotNull final Cancellation cancellation) {
        Objects.requireNonNull(node, "node");
        Objects.requireNonNull(cancellation, "cancellation");
        final Object cached = this.cache.get(node);
        if (cached != null) {
            return this.castValue(cached);
        }
        return switch (this.kind) {
            case SYNTHESIZED, VALUE -> this.evaluateOrdinary(node);
            case CIRCULAR -> this.evaluateCircularEntry(node, cancellation);
            case INHERITED -> this.evaluateInherited(node);
        };
    }

    /**
     * Delegates functional application to {@link #get(Object)}.
     *
     * @param node the non-null node key
     * @return the non-null cached or freshly computed value
     * @throws NullPointerException if {@code node} is {@code null} or an equation returns {@code null}
     * @throws AttributeCycleException if evaluation detects a cycle or exhausts a fixpoint cap
     */
    @NotNull
    @Override
    public V apply(@NotNull final N node) {
        return this.get(node);
    }

    /**
     * Reports whether the final cache contains an equivalent key.
     *
     * <p>A temporary circular approximation is not a computed value.
     *
     * @param node the key to inspect
     * @return {@code true} when {@link #get(Object)} can return without an equation call
     * @throws NullPointerException if {@code node} is {@code null}
     */
    @Contract(pure = true)
    public boolean isComputed(@NotNull final N node) {
        return this.cache.containsKey(Objects.requireNonNull(node, "node"));
    }

    /**
     * Computes every occurrence in iterative children-before-parent order.
     *
     * <p>The operation uses {@link Cancellation#NONE}. Shared nodes can occur more than once in the traversal but their
     * equations run once per attribute key. A circular attribute starts a driver for each encountered node not already
     * cached; a single {@link #get(Object)} is preferable when only one circular result is needed.
     *
     * @param root the included traversal root
     * @param shape the ordered acyclic child relation
     * @throws NullPointerException if {@code root}, {@code shape}, a child list or a child is {@code null}
     * @throws AttributeCycleException if evaluation detects a cycle or a circular attribute does not converge
     */
    public void computeBottomUp(@NotNull final N root, @NotNull final TreeShape<N> shape) {
        this.computeBottomUp(root, shape, Cancellation.NONE);
    }

    /**
     * Computes every occurrence in iterative children-before-parent order with bounded cancellation polling.
     *
     * <p>The traversal polls after each 1,024 processing steps, and a circular attribute polls before every
     * approximation evaluation. {@link CancelledException} propagates, and values completed before cancellation remain
     * cached so a later call can resume useful work.
     *
     * @param root the included traversal root
     * @param shape the ordered acyclic child relation
     * @param cancellation the token polled by the traversal and a circular driver
     * @throws NullPointerException if an argument, a child list or a child is {@code null}
     * @throws CancelledException if the token requests cancellation at a traversal poll
     * @throws AttributeCycleException if evaluation detects a cycle or a circular attribute does not converge
     */
    public void computeBottomUp(@NotNull final N root,
            @NotNull final TreeShape<N> shape,
            @NotNull final Cancellation cancellation) {
        Objects.requireNonNull(root, "root");
        Objects.requireNonNull(shape, "shape");
        Objects.requireNonNull(cancellation, "cancellation");
        for (final N node : Traversal.over(shape).withCancellation(cancellation).postorder(root)) {
            this.get(node, cancellation);
        }
    }

    /**
     * Computes every occurrence in iterative parent-before-children order.
     *
     * <p>The operation uses {@link Cancellation#NONE} and is the natural priming order for an inherited attribute.
     * Shared nodes are traversed per occurrence and computed once per attribute key.
     *
     * @param root the included traversal root
     * @param shape the ordered acyclic child relation
     * @throws NullPointerException if {@code root}, {@code shape}, a child list or a child is {@code null}
     * @throws AttributeCycleException if evaluation detects a cycle or a circular attribute does not converge
     */
    public void computeTopDown(@NotNull final N root, @NotNull final TreeShape<N> shape) {
        this.computeTopDown(root, shape, Cancellation.NONE);
    }

    /**
     * Computes every occurrence in iterative parent-before-children order with bounded cancellation polling.
     *
     * <p>The traversal polls after each 1,024 processing steps, and a circular attribute polls before every
     * approximation evaluation. {@link CancelledException} propagates, and values completed before cancellation remain
     * cached so a later call can resume useful work.
     *
     * @param root the included traversal root
     * @param shape the ordered acyclic child relation
     * @param cancellation the token polled by the traversal and a circular driver
     * @throws NullPointerException if an argument, a child list or a child is {@code null}
     * @throws CancelledException if the token requests cancellation at a traversal poll
     * @throws AttributeCycleException if evaluation detects a cycle or a circular attribute does not converge
     */
    public void computeTopDown(@NotNull final N root,
            @NotNull final TreeShape<N> shape,
            @NotNull final Cancellation cancellation) {
        Objects.requireNonNull(root, "root");
        Objects.requireNonNull(shape, "shape");
        Objects.requireNonNull(cancellation, "cancellation");
        for (final N node : Traversal.over(shape).withCancellation(cancellation).preorder(root)) {
            this.get(node, cancellation);
        }
    }

    /**
     * Changes the pass cap of an unused circular attribute.
     *
     * <p>The setting remains in effect across {@link #reset()}, which reopens configuration for another tree version.
     *
     * @param max the inclusive pass cap from 1 through 1,000,000
     * @return this attribute
     * @throws IllegalArgumentException if {@code max} is outside {@code 1..1000000}
     * @throws IllegalStateException if the attribute is not circular or has computed a value since its last reset
     */
    @NotNull
    @Contract(value = "_ -> this", mutates = "this")
    public Attribute<N, V> withMaxIterations(
            @Range(from = MIN_MAX_ITERATIONS, to = MAX_MAX_ITERATIONS) final int max) {
        if (max < MIN_MAX_ITERATIONS || max > MAX_MAX_ITERATIONS) {
            throw new IllegalArgumentException(
                    "max " + max + " is outside " + MIN_MAX_ITERATIONS + ".." + MAX_MAX_ITERATIONS);
        }
        if (this.kind != Kind.CIRCULAR) {
            throw new IllegalStateException("attribute " + this.name + " is not circular");
        }
        if (this.cache.size() != 0) {
            throw new IllegalStateException(
                    "attribute " + this.name + " already computed values; call reset() before reconfiguring it");
        }
        this.maxIterations = max;
        return this;
    }

    /**
     * Drops every completed value and temporary evaluation state.
     *
     * <p>The operation is idempotent when no evaluation is active. It retains the configured circular iteration cap
     * and permits {@link #withMaxIterations(int)} to change that cap again.
     *
     * @throws IllegalStateException if called from an equation while this attribute is evaluating
     */
    @Contract(mutates = "this")
    public void reset() {
        if (this.isEvaluating()) {
            throw new IllegalStateException("attribute " + this.name + " cannot be reset while it is evaluating");
        }
        this.cache.clear();
        this.inProgress.clear();
        this.inProgressIndex.clear();
        final MemoTable circularApproximations = this.approximations;
        if (circularApproximations != null) {
            circularApproximations.clear();
        }
        this.currentIteration = 0;
        this.changed = false;
        this.approximationReentered = false;
    }

    /**
     * Returns a bounded summary without rendering any node or value.
     *
     * @return the name, evaluation kind and completed-value count
     */
    @NotNull
    @Override
    public String toString() {
        return "Attribute[name=" + this.name + ", kind=" + this.kind + ", computed=" + this.cache.size() + ']';
    }

    /**
     * Evaluates an ordinary identity- or value-keyed equation once.
     *
     * @param node the absent cache key
     * @return the newly cached value
     * @throws AttributeCycleException if an equivalent key is already active
     * @throws NullPointerException if the equation returns {@code null}
     */
    @NotNull
    private V evaluateOrdinary(@NotNull final N node) {
        if (this.inProgressIndex.containsKey(node)) {
            throw this.cycleFor(node);
        }
        final int baseSize = this.inProgress.size();
        this.pushProgress(node);
        try {
            final V value = this.requireValue(this.ordinaryEquation().apply(node), node);
            this.cache.put(node, value);
            return value;
        } finally {
            this.removeProgressTo(baseSize);
        }
    }

    /**
     * Starts a circular driver or joins the active driver's current pass.
     *
     * @param node the absent cache key
     * @param cancellation the token polled during the driver's approximation evaluations
     * @return the converged value or current nested approximation
     * @throws AttributeCycleException if the driver exhausts its cap
     * @throws CancelledException if the active traversal cancellation token requests cancellation
     * @throws NullPointerException if the equation returns {@code null}
     */
    @NotNull
    private V evaluateCircularEntry(@NotNull final N node, @NotNull final Cancellation cancellation) {
        if (this.driverActive) {
            return this.evaluateCircularNode(node);
        }
        this.driverActive = true;
        this.circularCancellation = cancellation;
        try {
            for (int iteration = 1; iteration <= this.maxIterations; iteration++) {
                this.currentIteration = iteration;
                this.changed = false;
                this.approximationReentered = false;
                final V value = this.evaluateCircularNode(node);
                if (!this.approximationReentered || !this.changed) {
                    this.promoteApproximations();
                    return value;
                }
            }
            throw AttributeCycleException.notConverged(this.name, node, this.maxIterations);
        } finally {
            this.circularApproximations().clear();
            this.currentIteration = 0;
            this.changed = false;
            this.approximationReentered = false;
            this.circularCancellation = Cancellation.NONE;
            this.driverActive = false;
        }
    }

    /**
     * Evaluates one node at most once in the current circular pass.
     *
     * @param node the identity key requested inside the active driver
     * @return the current or freshly produced approximation
     * @throws CancelledException if the active traversal cancellation token requests cancellation
     * @throws NullPointerException if the circular equation returns {@code null}
     */
    @NotNull
    private V evaluateCircularNode(@NotNull final N node) {
        this.circularCancellation.checkCancelled();
        final Object cached = this.cache.get(node);
        if (cached != null) {
            return this.castValue(cached);
        }
        final MemoTable table = this.circularApproximations();
        final Approximation previous = (Approximation) table.get(node);
        if (previous != null && previous.iteration() == this.currentIteration) {
            this.approximationReentered = true;
            return this.castValue(previous.value());
        }
        final V oldValue = previous == null ? this.circularBottom() : this.castValue(previous.value());
        table.put(node, new Approximation(oldValue, this.currentIteration));
        final V fresh = this.requireValue(this.circularEquation().apply(this, node), node);
        table.put(node, new Approximation(fresh, this.currentIteration));
        if (!fresh.equals(oldValue)) {
            this.changed = true;
        }
        return fresh;
    }

    /**
     * Copies approximations reached in the converged pass into the final cache in insertion order.
     *
     * <p>Approximations reached only by an earlier pass may depend on values that changed later. Leaving those entries
     * uncached makes a later access evaluate them against the converged cache.
     */
    private void promoteApproximations() {
        this.circularApproximations().forEach((key, value) -> {
            final Approximation approximation = (Approximation) value;
            if (approximation.iteration() == this.currentIteration) {
                this.cache.put(key, approximation.value());
            }
        });
        this.circularApproximations().clear();
    }

    /**
     * Resolves an inherited value by walking upward and computing downward iteratively.
     *
     * @param node the absent requested node
     * @return the newly cached inherited value
     * @throws AttributeCycleException if the parent relation repeats an active identity
     * @throws NullPointerException if a root or propagation equation returns {@code null}
     */
    @NotNull
    private V evaluateInherited(@NotNull final N node) {
        final int baseSize = this.inProgress.size();
        N current = node;
        try {
            V base;
            while (true) {
                final Object cached = this.cache.get(current);
                if (cached != null) {
                    base = this.castValue(cached);
                    break;
                }
                if (this.inProgressIndex.containsKey(current)) {
                    throw this.cycleFor(current);
                }
                this.pushProgress(current);
                final N next = this.parentFunction().apply(current);
                if (next == null) {
                    base = this.requireValue(this.rootEquation().apply(current), current);
                    this.cache.put(current, base);
                    this.popProgress();
                    break;
                }
                current = next;
            }
            while (this.inProgress.size() > baseSize) {
                final N child = this.castNode(this.inProgress.getLast());
                final V value = this.requireValue(this.parentEquation().apply(base, child), child);
                this.cache.put(child, value);
                this.popProgress();
                base = value;
            }
            return base;
        } finally {
            this.removeProgressTo(baseSize);
        }
    }

    /**
     * Creates the repeated suffix of the active stack for one equivalent key.
     *
     * @param repeated the key requested for a second time
     * @return a new {@code AN0310} exception
     */
    @NotNull
    private AttributeCycleException cycleFor(@NotNull final N repeated) {
        final Object storedIndex = this.inProgressIndex.get(repeated);
        if (!(storedIndex instanceof final Integer start)) {
            throw new AssertionError("active attribute key has no stack index");
        }
        final List<Object> chain = new ArrayList<>(this.inProgress.size() - start + 1);
        for (int index = start; index < this.inProgress.size(); index++) {
            chain.add(this.inProgress.get(index));
        }
        chain.add(repeated);
        return AttributeCycleException.cycle(this.name, chain, this.cache.identityKeyed());
    }

    /**
     * Pushes one active key and records its stable stack index.
     *
     * @param node the absent active key
     */
    private void pushProgress(@NotNull final N node) {
        final int index = this.inProgress.size();
        this.inProgress.add(node);
        this.inProgressIndex.put(node, index);
    }

    /**
     * Removes the most recent active key from both stack structures.
     *
     * @throws IllegalStateException if the progress stack is empty
     */
    private void popProgress() {
        if (this.inProgress.isEmpty()) {
            throw new IllegalStateException("attribute progress stack is empty");
        }
        final Object node = this.inProgress.removeLast();
        this.inProgressIndex.remove(node);
    }

    /**
     * Restores an outer evaluation's stack depth after success or failure.
     *
     * @param size the stack size owned by the caller's outer context
     */
    private void removeProgressTo(final int size) {
        while (this.inProgress.size() > size) {
            this.popProgress();
        }
    }

    /**
     * Rejects a null equation result with stable attribute and node details.
     *
     * @param value the user equation result
     * @param node the node whose equation returned
     * @return the same non-null value
     * @throws NullPointerException if {@code value} is {@code null}
     */
    @NotNull
    private V requireValue(@Nullable final V value, @NotNull final N node) {
        if (value == null) {
            throw new NullPointerException(
                    "attribute " + this.name + " returned null for a node of type " + node.getClass().getName());
        }
        return value;
    }

    /**
     * Reports whether reset would invalidate an active computation.
     *
     * @return {@code true} while a non-circular stack or circular driver is active
     */
    @Contract(pure = true)
    private boolean isEvaluating() {
        return this.driverActive || !this.inProgress.isEmpty();
    }

    /**
     * Returns the ordinary equation selected by the synthesized factories.
     *
     * @return the non-null ordinary equation
     * @throws IllegalStateException if called for another attribute kind
     */
    @NotNull
    private Function<? super N, ? extends V> ordinaryEquation() {
        final Function<? super N, ? extends V> function = this.equation;
        if (function == null) {
            throw new IllegalStateException("attribute " + this.name + " has no ordinary equation");
        }
        return function;
    }

    /**
     * Returns the bottom selected by the circular factory.
     *
     * @return the non-null initial approximation
     * @throws IllegalStateException if called for another attribute kind
     */
    @NotNull
    private V circularBottom() {
        final V value = this.bottom;
        if (value == null) {
            throw new IllegalStateException("attribute " + this.name + " has no circular bottom");
        }
        return value;
    }

    /**
     * Returns the equation selected by the circular factory.
     *
     * @return the non-null circular equation
     * @throws IllegalStateException if called for another attribute kind
     */
    @NotNull
    private BiFunction<? super Attribute<N, V>, ? super N, ? extends V> circularEquation() {
        final BiFunction<? super Attribute<N, V>, ? super N, ? extends V> function = this.circularEquation;
        if (function == null) {
            throw new IllegalStateException("attribute " + this.name + " has no circular equation");
        }
        return function;
    }

    /**
     * Returns the active circular approximation table.
     *
     * @return the non-null identity-keyed table
     * @throws IllegalStateException if called for a non-circular attribute
     */
    @NotNull
    private MemoTable circularApproximations() {
        final MemoTable table = this.approximations;
        if (table == null) {
            throw new IllegalStateException("attribute " + this.name + " has no circular approximations");
        }
        return table;
    }

    /**
     * Returns the parent function selected by the inherited factory.
     *
     * @return the non-null immediate-parent function
     * @throws IllegalStateException if called for another attribute kind
     */
    @NotNull
    private Function<? super N, ? extends @Nullable N> parentFunction() {
        final Function<? super N, ? extends @Nullable N> function = this.parent;
        if (function == null) {
            throw new IllegalStateException("attribute " + this.name + " has no parent function");
        }
        return function;
    }

    /**
     * Returns the root equation selected by the inherited factory.
     *
     * @return the non-null root equation
     * @throws IllegalStateException if called for another attribute kind
     */
    @NotNull
    private Function<? super N, ? extends V> rootEquation() {
        final Function<? super N, ? extends V> function = this.atRoot;
        if (function == null) {
            throw new IllegalStateException("attribute " + this.name + " has no root equation");
        }
        return function;
    }

    /**
     * Returns the propagation equation selected by the inherited factory.
     *
     * @return the non-null parent-value equation
     * @throws IllegalStateException if called for another attribute kind
     */
    @NotNull
    private BiFunction<? super V, ? super N, ? extends V> parentEquation() {
        final BiFunction<? super V, ? super N, ? extends V> function = this.fromParent;
        if (function == null) {
            throw new IllegalStateException("attribute " + this.name + " has no parent propagation equation");
        }
        return function;
    }

    /**
     * Casts an object inserted through the attribute's value-typed paths.
     *
     * @param value the non-null stored value
     * @return the value under the attribute's declared type
     */
    @NotNull
    @SuppressWarnings("unchecked")
    private V castValue(@NotNull final Object value) {
        return (V) value;
    }

    /**
     * Casts a node inserted through the attribute's node-typed progress path.
     *
     * @param node the non-null stored node
     * @return the node under the attribute's declared type
     */
    @NotNull
    @SuppressWarnings("unchecked")
    private N castNode(@NotNull final Object node) {
        return (N) node;
    }

    /**
     * Validates the stable diagnostic name shared by all factories.
     *
     * @param name the caller-supplied name
     * @return the same non-blank string
     * @throws NullPointerException if {@code name} is {@code null}
     * @throws IllegalArgumentException if {@code name} is blank
     */
    @NotNull
    private static String requireName(@NotNull final String name) {
        Objects.requireNonNull(name, "name");
        if (name.isBlank()) {
            throw new IllegalArgumentException("attribute name must not be blank");
        }
        return name;
    }
}
