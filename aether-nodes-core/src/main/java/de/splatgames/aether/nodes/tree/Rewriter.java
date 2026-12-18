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
import de.splatgames.aether.nodes.tree.internal.IdentityTable;
import de.splatgames.aether.nodes.tree.internal.StepCounter;
import org.jetbrains.annotations.CheckReturnValue;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Range;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/**
 * Applies partial strategies to immutable trees while rebuilding only changed ancestor paths.
 *
 * <h2>Traversal orders</h2>
 * {@link #bottomUp(Object, Strategy)} visits children before their parent. {@link #topDown(Object, Strategy)} applies
 * at a parent first and then traverses the replacement's children without re-matching that replacement.
 * {@link #innermost(Object, Strategy)} repeatedly normalizes replacements until a rule fails or returns the same
 * instance. {@link #once(Object, Strategy)} replaces the first preorder match and stops.
 *
 * <h2>Identity and limits</h2>
 * A null strategy result means that the strategy did not apply. A non-null result identical to its input is an
 * unchanged success. Every non-identical success counts against {@link #withMaxApplications(long)}; the default limit
 * is 1,000,000 applications. All walks are iterative, poll cancellation every 1,024 visited nodes and preserve the
 * original root instance when no position changes. Node graphs must be acyclic; an encountered cycle throws
 * {@link IllegalStateException}.
 *
 * <h2>Origins</h2>
 * {@link #withOrigins(NodeMap)} records each changed result as a key and the node originally occupying that position as
 * its value. Keys use identity, repeated results retain their first insertion position and later occurrences replace
 * the value. A frozen map rejects the first attempted record.
 *
 * <h2>Thread safety</h2>
 * Configuration instances are immutable and thread-safe unless an origins map is configured. A rewriter with a mutable
 * origins map is confined to the thread using that map.
 *
 * @param <N> the immutable node type
 * @author Erik Pförtner
 * @since 0.1.0
 * @see Strategy
 * @see RebuildShape
 */
public final class Rewriter<N> {

    /**
     * Bounds accidental non-termination while permitting large compilation trees by default.
     */
    private static final long DEFAULT_MAX_APPLICATIONS = 1_000_000L;

    /**
     * Supplies ordered children and immutable rebuilding.
     */
    @NotNull
    private final RebuildShape<N> shape;

    /**
     * Receives bounded-interval cancellation polls.
     */
    @NotNull
    private final Cancellation cancellation;

    /**
     * Receives changed-result origins when configured.
     */
    @Nullable
    private final NodeMap<N, N> origins;

    /**
     * Caps non-identical successful strategy applications per rewrite call.
     */
    private final long maxApplications;

    /**
     * Retains one immutable rewrite configuration.
     *
     * @param shape the rebuilding tree shape
     * @param cancellation the cancellation token
     * @param origins the optional changed-result origin map
     * @param maxApplications the positive application cap
     */
    private Rewriter(@NotNull final RebuildShape<N> shape,
            @NotNull final Cancellation cancellation,
            @Nullable final NodeMap<N, N> origins,
            final long maxApplications) {
        this.shape = shape;
        this.cancellation = cancellation;
        this.origins = origins;
        this.maxApplications = maxApplications;
    }

    /**
     * Creates a rewriter with no cancellation, no origin recording and the default application cap.
     *
     * @param <N> the immutable node type
     * @param shape the rebuilding tree shape
     * @return a new immutable rewrite configuration
     * @throws NullPointerException if {@code shape} is {@code null}
     */
    @NotNull
    @CheckReturnValue
    @Contract(value = "_ -> new", pure = true)
    public static <N> Rewriter<N> over(@NotNull final RebuildShape<N> shape) {
        return new Rewriter<>(Objects.requireNonNull(shape, "shape"), Cancellation.NONE, null,
                DEFAULT_MAX_APPLICATIONS);
    }

    /**
     * Returns a new configuration that polls a supplied cancellation token.
     *
     * @param cancellation the token checked every 1,024 visited nodes
     * @return a new configuration retaining the other settings
     * @throws NullPointerException if {@code cancellation} is {@code null}
     */
    @NotNull
    @CheckReturnValue
    @Contract(value = "_ -> new", pure = true)
    public Rewriter<N> withCancellation(@NotNull final Cancellation cancellation) {
        return new Rewriter<>(this.shape, Objects.requireNonNull(cancellation, "cancellation"), this.origins,
                this.maxApplications);
    }

    /**
     * Returns a new configuration that records changed results in an identity-keyed map.
     *
     * <p>The map is retained, not copied. A mutable map and the resulting configuration are confined to one thread.
     *
     * @param newToOld the map from changed result identities to original position identities
     * @return a new configuration retaining the other settings
     * @throws NullPointerException if {@code newToOld} is {@code null}
     */
    @NotNull
    @CheckReturnValue
    @Contract(value = "_ -> new", pure = true)
    public Rewriter<N> withOrigins(@NotNull final NodeMap<N, N> newToOld) {
        return new Rewriter<>(this.shape, this.cancellation, Objects.requireNonNull(newToOld, "newToOld"),
                this.maxApplications);
    }

    /**
     * Returns a new configuration with a positive cap on non-identical successful applications.
     *
     * <p>The cap applies independently to each invocation of every rewrite method. A rewrite that legitimately changes
     * more positions raises the cap explicitly.
     *
     * @param max the maximum accepted applications in one invocation
     * @return a new configuration retaining the other settings
     * @throws IllegalArgumentException if {@code max} is less than one
     */
    @NotNull
    @CheckReturnValue
    @Contract(value = "_ -> new", pure = true)
    public Rewriter<N> withMaxApplications(@Range(from = 1, to = Long.MAX_VALUE) final long max) {
        if (max < 1L) {
            throw new IllegalArgumentException("maxApplications " + max + " must be at least 1");
        }
        return new Rewriter<>(this.shape, this.cancellation, this.origins, max);
    }

    /**
     * Returns the rebuilding shape used by all operations.
     *
     * @return the configured shape by identity
     */
    @NotNull
    @Contract(pure = true)
    public RebuildShape<N> shape() {
        return this.shape;
    }

    /**
     * Rewrites every position in postorder, applying the strategy after rewritten children are installed.
     *
     * <!-- @formatter:off -->
     * {@snippet lang=java id=rewriterBottomUp :
     * final Expr unchanged = TREES.rewriter().bottomUp(expression, Strategy.fail());
     * final NodeMap<Expr, Expr> origins = NodeMap.create();
     * final Expr rewritten = TREES.rewriter().withOrigins(origins).bottomUp(expression, fold);
     * return unchanged == expression && origins.get(rewritten) == expression;
     * }
     * <!-- @formatter:on -->
     *
     * @param root the root position
     * @param strategy the partial transformation
     * @return the rewritten root, or {@code root} by identity when no position changes
     * @throws NullPointerException if an argument or shape-produced value is {@code null}
     * @throws CancelledException if cancellation is observed
     * @throws IllegalStateException if the application cap or visit counter is exceeded, the graph contains a cycle,
     *         or origin recording rejects a change
     */
    @NotNull
    public N bottomUp(@NotNull final N root, @NotNull final Strategy<N> strategy) {
        Objects.requireNonNull(root, "root");
        Objects.requireNonNull(strategy, "strategy");
        final StepCounter steps = new StepCounter(this.cancellation, "bottomUp rewrite");
        final ApplicationCounter applications = new ApplicationCounter("bottomUp", this.maxApplications);
        final IdentityTable active = new IdentityTable(0);
        final List<Frame<N>> frames = new ArrayList<>();
        frames.add(this.frame(root, root, steps, active));
        while (true) {
            final Frame<N> frame = frames.getLast();
            if (frame.cursor < frame.children.size()) {
                final int index = frame.cursor;
                frame.cursor++;
                final N child = Traversal.checkedChild(this.shape, frame.node, frame.children, index);
                frames.add(this.frame(child, child, steps, active));
                continue;
            }
            final N rebuilt = frame.changed ? this.rebuild(frame) : frame.node;
            final N applied = strategy.apply(rebuilt);
            applications.accept(rebuilt, applied);
            final N result = applied == null ? rebuilt : applied;
            this.recordOrigin(result, frame.original);
            active.remove(frame.node);
            frames.removeLast();
            if (frames.isEmpty()) {
                return result;
            }
            this.integrate(frames.getLast(), result);
        }
    }

    /**
     * Rewrites every position in preorder and traverses children of each replacement.
     *
     * <p>A replacement is not itself matched again at the same position.
     *
     * @param root the root position
     * @param strategy the partial transformation
     * @return the rewritten root, or {@code root} by identity when no position changes
     * @throws NullPointerException if an argument or shape-produced value is {@code null}
     * @throws CancelledException if cancellation is observed
     * @throws IllegalStateException if the application cap or visit counter is exceeded, the graph contains a cycle,
     *         or origin recording rejects a change
     */
    @NotNull
    public N topDown(@NotNull final N root, @NotNull final Strategy<N> strategy) {
        Objects.requireNonNull(root, "root");
        Objects.requireNonNull(strategy, "strategy");
        final StepCounter steps = new StepCounter(this.cancellation, "topDown rewrite");
        final ApplicationCounter applications = new ApplicationCounter("topDown", this.maxApplications);
        final IdentityTable active = new IdentityTable(0);
        final List<Frame<N>> frames = new ArrayList<>();
        final List<OriginEntry<N>> pendingOrigins = new ArrayList<>();
        frames.add(this.topDownFrame(root, strategy, applications, steps, active));
        while (true) {
            final Frame<N> frame = frames.getLast();
            if (frame.cursor < frame.children.size()) {
                final int index = frame.cursor;
                frame.cursor++;
                final N child = Traversal.checkedChild(this.shape, frame.node, frame.children, index);
                frames.add(this.topDownFrame(child, strategy, applications, steps, active));
                continue;
            }
            final N result = frame.changed ? this.rebuild(frame) : frame.node;
            this.collectOrigin(pendingOrigins, frame.visitOrder, result, frame.original);
            frames.removeLast();
            if (frames.isEmpty()) {
                this.recordOriginsInVisitOrder(pendingOrigins);
                return result;
            }
            this.integrate(frames.getLast(), result);
        }
    }

    /**
     * Rewrites each position to a bottom-up normal form.
     *
     * <p>After a non-identical success, the replacement's children are normalized before the strategy is tried again
     * at that position. Failure or an unchanged success ends the loop. Reused subtrees already proven normal are
     * skipped by identity.
     *
     * <!-- @formatter:off -->
     * {@snippet lang=java id=rewriterInnermost :
     * final Strategy<Expr> eliminateDoubleNegation = Strategy.rule(Neg.class, outer -> {
     *     if (outer.operand() instanceof Neg inner) {
     *         return inner.operand();
     *     }
     *     return null;
     * });
     * final Expr expression = new Neg(new Neg(new Neg(new Neg(new Num(5)))));
     * return TREES.rewriter()
     *         .withMaxApplications(100)
     *         .innermost(expression, eliminateDoubleNegation);
     * }
     * <!-- @formatter:on -->
     *
     * @param root the root position
     * @param strategy the partial normalizing transformation
     * @return the normal-form root, or {@code root} by identity when no position changes
     * @throws NullPointerException if an argument or shape-produced value is {@code null}
     * @throws CancelledException if cancellation is observed
     * @throws IllegalStateException if the application cap or visit counter is exceeded, the graph contains a cycle,
     *         or origin recording rejects a change
     */
    @NotNull
    public N innermost(@NotNull final N root, @NotNull final Strategy<N> strategy) {
        Objects.requireNonNull(root, "root");
        Objects.requireNonNull(strategy, "strategy");
        final StepCounter steps = new StepCounter(this.cancellation, "innermost rewrite");
        final ApplicationCounter applications = new ApplicationCounter("innermost", this.maxApplications);
        final IdentityTable normal = new IdentityTable(0);
        final IdentityTable active = new IdentityTable(0);
        final List<Frame<N>> frames = new ArrayList<>();
        frames.add(this.frame(root, root, steps, active));
        while (true) {
            final Frame<N> frame = frames.getLast();
            if (frame.cursor < frame.children.size()) {
                final int index = frame.cursor;
                frame.cursor++;
                final N child = Traversal.checkedChild(this.shape, frame.node, frame.children, index);
                if (normal.orderOf(child) != IdentityTable.ABSENT) {
                    this.integrate(frame, child);
                } else {
                    frames.add(this.frame(child, child, steps, active));
                }
                continue;
            }
            final N rebuilt = frame.changed ? this.rebuild(frame) : frame.node;
            final N applied = strategy.apply(rebuilt);
            applications.accept(rebuilt, applied);
            if (applied != null && !sameIdentity(applied, rebuilt)) {
                if (normal.orderOf(applied) != IdentityTable.ABSENT) {
                    this.finishInnermost(frames, normal, applied, active);
                } else {
                    final Frame<N> previous = frames.removeLast();
                    active.remove(previous.node);
                    frames.add(this.frame(applied, previous.original, steps, active));
                }
                if (frames.isEmpty()) {
                    return applied;
                }
                continue;
            }
            final N result = applied == null ? rebuilt : applied;
            normal.add(result, null);
            this.recordOrigin(result, frame.original);
            active.remove(frame.node);
            active.remove(frame.node);
            frames.removeLast();
            if (frames.isEmpty()) {
                return result;
            }
            this.integrate(frames.getLast(), result);
        }
    }

    /**
     * Replaces the first preorder position where the strategy succeeds.
     *
     * <p>A same-instance result is a success and returns the original root unchanged. When no position matches, the
     * result is {@code null}; this is distinct from a successful unchanged result.
     *
     * @param root the root position
     * @param strategy the partial transformation
     * @return the rewritten root, or {@code null} when no position matches
     * @throws NullPointerException if an argument or shape-produced value is {@code null}
     * @throws CancelledException if cancellation is observed
     * @throws IllegalStateException if the application cap or visit counter is exceeded, the graph contains a cycle,
     *         or origin recording rejects a change
     */
    @Nullable
    public N once(@NotNull final N root, @NotNull final Strategy<N> strategy) {
        Objects.requireNonNull(root, "root");
        Objects.requireNonNull(strategy, "strategy");
        final StepCounter steps = new StepCounter(this.cancellation, "once rewrite");
        final ApplicationCounter applications = new ApplicationCounter("once", this.maxApplications);
        final IdentityTable active = new IdentityTable(0);
        steps.step();
        final N rootResult = strategy.apply(root);
        applications.accept(root, rootResult);
        if (rootResult != null) {
            this.recordOrigin(rootResult, root);
            return rootResult;
        }
        final List<Frame<N>> frames = new ArrayList<>();
        final List<OriginEntry<N>> pendingOrigins = new ArrayList<>();
        frames.add(this.frameAfterVisit(root, root, steps.count(), active));
        while (!frames.isEmpty()) {
            final Frame<N> frame = frames.getLast();
            if (frame.cursor >= frame.children.size()) {
                active.remove(frame.node);
                frames.removeLast();
                continue;
            }
            final int index = frame.cursor;
            frame.cursor++;
            final N child = Traversal.checkedChild(this.shape, frame.node, frame.children, index);
            steps.step();
            final N childResult = strategy.apply(child);
            applications.accept(child, childResult);
            if (childResult != null) {
                this.collectOrigin(pendingOrigins, steps.count(), childResult, child);
                final N result = this.rebuildOnceSpine(frames, childResult, pendingOrigins);
                this.recordOriginsInVisitOrder(pendingOrigins);
                return result;
            }
            frames.add(this.frameAfterVisit(child, child, steps.count(), active));
        }
        return null;
    }

    /**
     * Rebuilds one node only when at least one supplied child differs by identity.
     *
     * <p>The operation does not apply a strategy, consume the application budget or record an origin.
     *
     * @param node the node whose non-child data is retained
     * @param children replacement children in document order
     * @return {@code node} when every child is identical, otherwise the shape's rebuilt node
     * @throws NullPointerException if {@code node}, {@code children}, an element or shape-produced value is
     *         {@code null}
     * @throws IllegalArgumentException if the replacement size differs from the current child count
     */
    @NotNull
    public N replaceChildren(@NotNull final N node, @NotNull final List<? extends N> children) {
        Objects.requireNonNull(node, "node");
        Objects.requireNonNull(children, "children");
        final List<? extends N> current = Traversal.checkedChildren(this.shape, node);
        if (children.size() != current.size()) {
            throw new IllegalArgumentException("replacement child count " + children.size()
                    + " differs from current child count " + current.size());
        }
        boolean changed = false;
        for (int index = 0; index < children.size(); index++) {
            final N replacement = Objects.requireNonNull(
                    children.get(index), "children contains null at index " + index);
            final N previous = Traversal.checkedChild(this.shape, node, current, index);
            if (!sameIdentity(replacement, previous)) {
                changed = true;
            }
        }
        if (!changed) {
            return node;
        }
        return this.checkedRebuild(node, children);
    }

    /**
     * Returns a bounded summary without rendering the shape or any tree.
     *
     * @return the shape class, application cap and origin-recording state
     */
    @NotNull
    @Override
    public String toString() {
        return "Rewriter[shape=" + this.shape.getClass().getName() + ", maxApplications=" + this.maxApplications
                + ", origins=" + (this.origins != null) + "]";
    }

    /**
     * Creates a postorder frame and counts its node visit.
     *
     * @param node the current node whose children are traversed
     * @param original the node originally occupying the rewrite position
     * @param steps the operation's visit counter
     * @param active active ancestor identities
     * @return a fresh frame
     */
    @NotNull
    private Frame<N> frame(@NotNull final N node,
            @NotNull final N original,
            @NotNull final StepCounter steps,
            @NotNull final IdentityTable active) {
        steps.step();
        return this.frameAfterVisit(node, original, steps.count(), active);
    }

    /**
     * Creates a frame after its visit has already been counted.
     *
     * @param node the current node whose children are traversed
     * @param original the node originally occupying the rewrite position
     * @param visitOrder the one-based order in which the position was visited
     * @param active active ancestor identities
     * @return a fresh frame with validated children
     */
    @NotNull
    private Frame<N> frameAfterVisit(@NotNull final N node,
            @NotNull final N original,
            @Range(from = 1, to = Integer.MAX_VALUE) final int visitOrder,
            @NotNull final IdentityTable active) {
        this.enterAcyclic(active, node);
        return new Frame<>(node, original, Traversal.checkedChildren(this.shape, node), visitOrder);
    }

    /**
     * Applies a top-down rule before creating the replacement's child frame.
     *
     * @param original the node entering the position
     * @param strategy the top-down strategy
     * @param applications the operation's application counter
     * @param steps the operation's visit counter
     * @param active active ancestor identities
     * @return a frame over the original or its replacement
     */
    @NotNull
    private Frame<N> topDownFrame(@NotNull final N original,
            @NotNull final Strategy<N> strategy,
            @NotNull final ApplicationCounter applications,
            @NotNull final StepCounter steps,
            @NotNull final IdentityTable active) {
        steps.step();
        final N applied = strategy.apply(original);
        applications.accept(original, applied);
        final N node = applied == null ? original : applied;
        return this.frameAfterVisit(node, original, steps.count(), active);
    }

    /**
     * Registers a node as active after rejecting an ancestor back-edge.
     *
     * @param active the identity set of active ancestors
     * @param node the entering node
     * @throws IllegalStateException if the node is already an ancestor
     */
    private void enterAcyclic(@NotNull final IdentityTable active, @NotNull final N node) {
        if (active.orderOf(node) != IdentityTable.ABSENT) {
            throw cyclicNodeFailure();
        }
        active.add(node, null);
    }

    /**
     * Returns the common failure for an encountered rewrite cycle.
     *
     * @return the cycle failure
     */
    @NotNull
    private static IllegalStateException cyclicNodeFailure() {
        return new IllegalStateException("rewriter operations require an acyclic node graph");
    }

    /**
     * Stores one completed child result in its parent's replacement buffer.
     *
     * @param parent the parent frame whose cursor already passed the child
     * @param result the completed child result
     */
    private void integrate(@NotNull final Frame<N> parent, @NotNull final N result) {
        final int index = parent.cursor - 1;
        final N previous = Traversal.checkedChild(this.shape, parent.node, parent.children, index);
        parent.newChildren[index] = result;
        if (!sameIdentity(previous, result)) {
            parent.changed = true;
        }
    }

    /**
     * Completes a replacement already known to be normal and hands it to the parent.
     *
     * @param frames the active innermost stack
     * @param normal the identity set of normal nodes
     * @param result the already-normal replacement
     * @param active active ancestor identities
     */
    private void finishInnermost(@NotNull final List<Frame<N>> frames,
            @NotNull final IdentityTable normal,
            @NotNull final N result,
            @NotNull final IdentityTable active) {
        final Frame<N> frame = frames.removeLast();
        active.remove(frame.node);
        normal.add(result, null);
        this.recordOrigin(result, frame.original);
        if (!frames.isEmpty()) {
            this.integrate(frames.getLast(), result);
        }
    }

    /**
     * Rebuilds every ancestor retained by a successful {@link #once(Object, Strategy)} search.
     *
     * @param frames the root-to-parent search spine
     * @param matchedResult the successful position result
     * @param pendingOrigins changed results awaiting preorder recording
     * @return the rewritten root
     */
    @NotNull
    private N rebuildOnceSpine(@NotNull final List<Frame<N>> frames,
            @NotNull final N matchedResult,
            @NotNull final List<OriginEntry<N>> pendingOrigins) {
        final ResultBox<N> result = new ResultBox<>(matchedResult);
        while (!frames.isEmpty()) {
            final Frame<N> parent = frames.removeLast();
            final int index = parent.cursor - 1;
            final N previous = Traversal.checkedChild(this.shape, parent.node, parent.children, index);
            if (!sameIdentity(previous, result.node)) {
                parent.newChildren[index] = result.node;
                for (int childIndex = 0; childIndex < parent.children.size(); childIndex++) {
                    if (childIndex != index) {
                        parent.newChildren[childIndex] = Traversal.checkedChild(
                                this.shape, parent.node, parent.children, childIndex);
                    }
                }
                result.node = this.rebuild(parent);
                this.collectOrigin(pendingOrigins, parent.visitOrder, result.node, parent.original);
            } else {
                result.node = parent.node;
            }
        }
        return result.node;
    }

    /**
     * Invokes the shape with a frame's completed replacement children.
     *
     * @param frame the completed changed frame
     * @return the non-null rebuilt node
     */
    @NotNull
    private N rebuild(@NotNull final Frame<N> frame) {
        return this.checkedRebuild(frame.node, childList(frame));
    }

    /**
     * Invokes the rebuilding shape and explains a null contract violation.
     *
     * @param node the node being rebuilt
     * @param children the replacement children
     * @return the shape's non-null result
     * @throws NullPointerException if the shape returns {@code null}
     */
    @NotNull
    private N checkedRebuild(@NotNull final N node, @NotNull final List<? extends N> children) {
        final N rebuilt = this.shape.withChildren(node, children);
        if (rebuilt == null) {
            throw new NullPointerException("shape " + this.shape.getClass().getName()
                    + " returned null while rebuilding a node of type " + node.getClass().getName());
        }
        return rebuilt;
    }

    /**
     * Records one changed position when an origins map is configured.
     *
     * @param result the final result at the position
     * @param original the node originally occupying the position
     */
    private void recordOrigin(@NotNull final N result, @NotNull final N original) {
        if (this.origins != null && !sameIdentity(result, original)) {
            this.origins.put(result, original);
        }
    }

    /**
     * Collects a changed origin for later recording in visit order.
     *
     * @param entries the operation-local changed origins
     * @param visitOrder the one-based order in which the position was visited
     * @param result the final result at the position
     * @param original the node originally occupying the position
     */
    private void collectOrigin(@NotNull final List<OriginEntry<N>> entries,
            @Range(from = 1, to = Integer.MAX_VALUE) final int visitOrder,
            @NotNull final N result,
            @NotNull final N original) {
        if (this.origins != null && !sameIdentity(result, original)) {
            entries.add(new OriginEntry<>(visitOrder, result, original));
        }
    }

    /**
     * Records collected origins in ascending visit order.
     *
     * @param entries the changed origins collected while positions completed
     */
    private void recordOriginsInVisitOrder(@NotNull final List<OriginEntry<N>> entries) {
        entries.sort((first, second) -> Integer.compare(first.visitOrder(), second.visitOrder()));
        for (final OriginEntry<N> entry : entries) {
            this.recordOrigin(entry.result(), entry.original());
        }
    }

    /**
     * Copies a completed frame's typed child results into a list view for the shape.
     *
     * @param <N> the node type
     * @param frame the completed frame
     * @return replacement children in document order
     */
    @NotNull
    @SuppressWarnings("unchecked")
    private static <N> List<N> childList(@NotNull final Frame<N> frame) {
        final List<N> result = new ArrayList<>(frame.newChildren.length);
        for (final Object child : frame.newChildren) {
            result.add((N) child);
        }
        return result;
    }

    /**
     * Compares node references by identity without invoking user equality.
     *
     * @param first the first nullable reference
     * @param second the second nullable reference
     * @return {@code true} only for the same reference
     */
    @SuppressWarnings("ReferenceEquality")
    private static boolean sameIdentity(@Nullable final Object first, @Nullable final Object second) {
        return first == second;
    }

    /**
     * Holds one active iterative rewrite position.
     *
     * @param <N> the node type
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class Frame<N> {

        /**
         * Current node, possibly a top-down or innermost replacement.
         */
        @NotNull
        private final N node;

        /**
         * Node occupying the position when the operation entered it.
         */
        @NotNull
        private final N original;

        /**
         * Stable current-node children.
         */
        @NotNull
        private final List<? extends N> children;

        /**
         * Completed child results parallel to {@link #children}.
         */
        @NotNull
        private final Object[] newChildren;

        /**
         * One-based order in which this position was visited.
         */
        private final int visitOrder;

        /**
         * Index of the next child to enter.
         */
        private int cursor;

        /**
         * Reports whether a completed child differs by identity.
         */
        private boolean changed;

        /**
         * Creates an unentered frame with an empty replacement buffer.
         *
         * @param node the current node
         * @param original the original position node
         * @param children the validated stable child list
         * @param visitOrder the one-based order in which the position was visited
         */
        private Frame(@NotNull final N node,
                @NotNull final N original,
                @NotNull final List<? extends N> children,
                @Range(from = 1, to = Integer.MAX_VALUE) final int visitOrder) {
            this.node = node;
            this.original = original;
            this.children = children;
            this.newChildren = new Object[children.size()];
            this.visitOrder = visitOrder;
        }
    }

    /**
     * Retains one completed changed position until origins can be recorded in visit order.
     *
     * @param <N> the node type
     * @param visitOrder the one-based order in which the position was visited
     * @param result the final result at the position
     * @param original the node originally occupying the position
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record OriginEntry<N>(@Range(from = 1, to = Integer.MAX_VALUE) int visitOrder,
            @NotNull N result,
            @NotNull N original) {
    }

    /**
     * Counts non-identical successful applications for one rewrite invocation.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class ApplicationCounter {

        /**
         * Names the public rewrite method in a limit failure.
         */
        @NotNull
        private final String operation;

        /**
         * Maximum accepted non-identical successes.
         */
        private final long maximum;

        /**
         * Number of accepted non-identical successes.
         */
        private long count;

        /**
         * Creates a zeroed counter for one public operation.
         *
         * @param operation the public operation name
         * @param maximum the positive accepted application count
         */
        private ApplicationCounter(@NotNull final String operation, final long maximum) {
            this.operation = operation;
            this.maximum = maximum;
        }

        /**
         * Counts a non-null result that is not identical to the node receiving the strategy.
         *
         * @param appliedTo the node supplied to the strategy
         * @param result the nullable strategy result
         * @throws IllegalStateException if accepting the result would exceed the configured cap
         */
        private void accept(@NotNull final Object appliedTo, @Nullable final Object result) {
            if (result == null || sameIdentity(appliedTo, result)) {
                return;
            }
            if (this.count == this.maximum) {
                throw new IllegalStateException("the " + this.operation + " rewrite exceeded maxApplications "
                        + this.maximum + " while rewriting a node of type " + appliedTo.getClass().getName()
                        + "; raise the limit with withMaxApplications(...)");
            }
            this.count++;
        }
    }

    /**
     * Carries a changing result through iterative ancestor reconstruction without a mutable local variable.
     *
     * @param <N> the node type
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class ResultBox<N> {

        /**
         * Current reconstructed subtree root.
         */
        @NotNull
        private N node;

        /**
         * Starts reconstruction at the successful rewrite result.
         *
         * @param node the initial changed node
         */
        private ResultBox(@NotNull final N node) {
            this.node = node;
        }
    }
}
