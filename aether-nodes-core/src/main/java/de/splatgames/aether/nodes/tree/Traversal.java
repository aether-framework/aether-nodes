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
import de.splatgames.aether.nodes.tree.internal.WalkFrames;
import org.jetbrains.annotations.CheckReturnValue;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Range;
import org.jetbrains.annotations.Unmodifiable;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Iterator;
import java.util.List;
import java.util.NoSuchElementException;
import java.util.Objects;
import java.util.Spliterator;
import java.util.Spliterators;
import java.util.function.BiPredicate;
import java.util.function.Predicate;
import java.util.function.ToIntFunction;
import java.util.stream.Stream;
import java.util.stream.StreamSupport;

/**
 * Applies iterative, shape-generic algorithms to trees and shared node graphs.
 *
 * <h2>Usage</h2>
 * A shape supplies children in document order. All depth-first operations use explicit heap stacks, so tree depth does
 * not consume the Java call stack. Shared nodes are visited once per occurrence except where
 * {@link #parents(Object)} and {@link #firstShared(Object)} deliberately detect identity reuse.
 *
 * <!-- @formatter:off -->
 * {@snippet lang=java id=treeShapeFold :
 * final Traversal<Entry> traversal = Traversal.over(Entry::children);
 * final long total = traversal.fold(root, (entry, childTotals) -> {
 *     long sum = entry.size();
 *     for (final long childTotal : childTotals) {
 *         sum += childTotal;
 *     }
 *     return sum;
 * });
 * return total;
 * }
 * <!-- @formatter:on -->
 *
 * <h2>Cancellation</h2>
 * {@link #withCancellation(Cancellation)} returns a new traversal whose tree operations poll after every 1,024
 * processing steps. Taking a node for processing, including returning it from an iterator and popping its completed
 * frame, counts as one step. Operations below that interval complete without polling, even for an already-cancelled
 * token. Iterator {@code next()} and any eager operation may throw {@link CancelledException}. Structural comparison
 * counts one node pair as one step. Cursor moves are individually bounded and do not poll.
 *
 * <!-- @formatter:off -->
 * {@snippet lang=java id=cancellableTraversal :
 * try (CancellationSource source = CancellationSource.create()) {
 *     source.cancel();
 *     final TreeShape<Integer> chain = value -> value < 2_000 ? List.of(value + 1) : List.of();
 *     final Traversal<Integer> cancellable = Traversal.over(chain).withCancellation(source.token());
 *     int seen = 0;
 *     try {
 *         for (final int ignored : cancellable.preorder(0)) {
 *             seen++;
 *         }
 *     } catch (final CancelledException ignored) {
 *         return seen;
 *     }
 *     return seen;
 * }
 * }
 * <!-- @formatter:on -->
 *
 * <h2>Shape failures</h2>
 * A null child list or child is a shape contract violation and raises {@link NullPointerException} naming the shape,
 * parent node type and offending child index. Lists are consumed without copying and must remain stable for one
 * operation.
 *
 * <h2>Thread safety and cost</h2>
 * A traversal is immutable and thread-safe when its shape and cancellation token are thread-safe. Each iterator and
 * cursor is confined to one thread. Depth-first operations use memory proportional to depth; level order uses memory
 * proportional to maximum level width. Streams are lazy, sequential preorder streams without a known size; converting
 * one to parallel execution is unsupported because a shape may be thread-confined. Equality and hashing remain object
 * identity operations, and the bounded string form never converts a node.
 *
 * @param <N> the node type
 * @author Erik Pförtner
 * @since 0.1.0
 * @see TreeShape
 * @see TreeVisitor
 * @see NodeMap
 */
public final class Traversal<N> {

    /**
     * Bounds cancellation latency while avoiding a poll for every node.
     */
    private static final int CANCELLATION_INTERVAL = 1_024;

    /**
     * Supplies ordered children for every operation.
     */
    @NotNull
    private final TreeShape<N> shape;

    /**
     * Receives bounded cooperative cancellation polls.
     */
    @NotNull
    private final Cancellation cancellation;

    /**
     * Creates one immutable traversal configuration.
     *
     * @param shape the stable child provider
     * @param cancellation the token polled by tree operations
     */
    private Traversal(@NotNull final TreeShape<N> shape, @NotNull final Cancellation cancellation) {
        this.shape = shape;
        this.cancellation = cancellation;
    }

    /**
     * Creates a traversal that uses {@link Cancellation#NONE}.
     *
     * @param <N> the node type
     * @param shape the ordered child provider
     * @return a new immutable traversal
     * @throws NullPointerException if {@code shape} is {@code null}
     */
    @NotNull
    @CheckReturnValue
    @Contract(value = "_ -> new", pure = true)
    public static <N> Traversal<N> over(@NotNull final TreeShape<N> shape) {
        return new Traversal<>(Objects.requireNonNull(shape, "shape"), Cancellation.NONE);
    }

    /**
     * Copies the traversal with a cooperative cancellation token.
     *
     * <p>A distinct instance is returned even when {@code cancellation} is already configured. Every proportional tree
     * operation checks the token after each 1,024 processing steps, including completed-frame processing.
     *
     * @param cancellation the token to poll
     * @return a new traversal with the same shape
     * @throws NullPointerException if {@code cancellation} is {@code null}
     */
    @NotNull
    @CheckReturnValue
    @Contract(value = "_ -> new", pure = true)
    public Traversal<N> withCancellation(@NotNull final Cancellation cancellation) {
        return new Traversal<>(this.shape, Objects.requireNonNull(cancellation, "cancellation"));
    }

    /**
     * Returns the child provider used by every operation.
     *
     * @return the configured shape by identity
     */
    @NotNull
    @Contract(pure = true)
    public TreeShape<N> shape() {
        return this.shape;
    }

    /**
     * Returns a lazy root-before-children traversal.
     *
     * <p>For {@code A(B(D,E),C(F(G)))}, order is {@code A B D E C F G}. The iterable is re-iterable and each iterator
     * has independent state. A child list is consulted when its node is visited. Cancellation is checked every 1,024
     * visits.
     *
     * @param root the first node
     * @return a new lazy preorder iterable
     * @throws NullPointerException if {@code root} is {@code null} or the shape violates its contract
     * @throws CancelledException from an iterator's {@code next()} when cancellation is observed
     */
    @NotNull
    @CheckReturnValue
    @Contract(value = "_ -> new", pure = true)
    public Iterable<N> preorder(@NotNull final N root) {
        Objects.requireNonNull(root, "root");
        return () -> new PreorderIterator<>(this.shape, this.cancellation, root);
    }

    /**
     * Returns a lazy children-before-parent traversal.
     *
     * <p>For {@code A(B(D,E),C(F(G)))}, order is {@code D E B G F C A}. Iteration is re-iterable, uses memory
     * proportional to depth and checks cancellation every 1,024 visits.
     *
     * @param root the traversal root
     * @return a new lazy postorder iterable
     * @throws NullPointerException if {@code root} is {@code null} or the shape violates its contract
     * @throws CancelledException from iterator advancement when cancellation is observed
     */
    @NotNull
    @CheckReturnValue
    @Contract(value = "_ -> new", pure = true)
    public Iterable<N> postorder(@NotNull final N root) {
        Objects.requireNonNull(root, "root");
        return () -> new PostorderIterator<>(this.shape, this.cancellation, root);
    }

    /**
     * Returns a lazy breadth-first traversal.
     *
     * <p>For {@code A(B(D,E),C(F(G)))}, order is {@code A B C D E F G}. Memory is proportional to maximum level width,
     * and cancellation is checked every 1,024 visits.
     *
     * @param root the traversal root
     * @return a new lazy level-order iterable
     * @throws NullPointerException if {@code root} is {@code null} or the shape violates its contract
     * @throws CancelledException from an iterator's {@code next()} when cancellation is observed
     */
    @NotNull
    @CheckReturnValue
    @Contract(value = "_ -> new", pure = true)
    public Iterable<N> levelOrder(@NotNull final N root) {
        Objects.requireNonNull(root, "root");
        return () -> new LevelOrderIterator<>(this.shape, this.cancellation, root);
    }

    /**
     * Returns lazy preorder without the root.
     *
     * <p>For {@code A(B(D,E),C(F(G)))}, order is {@code B D E C F G}; a leaf has no descendants. Accessing the first
     * element still visits the root to obtain its children. Cancellation is checked every 1,024 visited nodes,
     * including that root.
     *
     * @param root the excluded traversal root
     * @return a new lazy descendant iterable
     * @throws NullPointerException if {@code root} is {@code null} or the shape violates its contract
     * @throws CancelledException from iterator advancement when cancellation is observed
     */
    @NotNull
    @CheckReturnValue
    @Contract(value = "_ -> new", pure = true)
    public Iterable<N> descendants(@NotNull final N root) {
        Objects.requireNonNull(root, "root");
        return () -> new DescendantIterator<>(new PreorderIterator<>(this.shape, this.cancellation, root));
    }

    /**
     * Returns lazy, correctly nested enter and leave events.
     *
     * <p>Each node produces one {@link WalkEvent.Enter} before its children and one {@link WalkEvent.Leave} afterwards,
     * so a finite traversal has exactly twice as many events as node occurrences. Cancellation is checked every
     * 1,024 processing steps, including both entry and leave event production.
     *
     * @param root the traversal root
     * @return a new lazy event iterable
     * @throws NullPointerException if {@code root} is {@code null} or the shape violates its contract
     * @throws CancelledException from iterator advancement when cancellation is observed
     */
    @NotNull
    @CheckReturnValue
    @Contract(value = "_ -> new", pure = true)
    public Iterable<WalkEvent<N>> events(@NotNull final N root) {
        Objects.requireNonNull(root, "root");
        return () -> new EventIterator<>(this.shape, this.cancellation, root);
    }

    /**
     * Returns a lazy sequential preorder stream.
     *
     * <p>The stream spliterator is ordered and non-null but not sized. Short-circuiting operations pull only required
     * nodes. Calling {@link Stream#parallel()} is unsupported because the shape may be confined to one thread.
     * Cancellation is checked every 1,024 visits.
     *
     * @param root the traversal root
     * @return a new sequential preorder stream
     * @throws NullPointerException if {@code root} is {@code null} or the shape violates its contract
     * @throws CancelledException during consumption when cancellation is observed
     */
    @NotNull
    @CheckReturnValue
    @Contract(value = "_ -> new", pure = true)
    public Stream<N> stream(@NotNull final N root) {
        Objects.requireNonNull(root, "root");
        final Iterator<N> iterator = this.preorder(root).iterator();
        final Spliterator<N> spliterator = Spliterators.spliteratorUnknownSize(
                iterator, Spliterator.ORDERED | Spliterator.NONNULL);
        return StreamSupport.stream(spliterator, false);
    }

    /**
     * Creates a mutable cursor positioned at the root without consulting the shape.
     *
     * @param root the initial and reset node
     * @return a new thread-confined cursor
     * @throws NullPointerException if {@code root} is {@code null}
     */
    @NotNull
    @CheckReturnValue
    @Contract(value = "_ -> new", pure = true)
    public TreeCursor<N> cursor(@NotNull final N root) {
        return new TreeCursor<>(this.shape, Objects.requireNonNull(root, "root"));
    }

    /**
     * Walks enter and leave callbacks with one live path object.
     *
     * <p>{@link WalkControl#CONTINUE} consults and visits children;
     * {@link WalkControl#SKIP_CHILDREN} does not consult the shape and immediately invokes leave;
     * {@link WalkControl#STOP} returns immediately without a leave callback for the current node or any ancestor. A
     * null control is rejected with a message naming the visitor and node classes. Exceptions from callbacks propagate
     * unchanged. The path expires in every return and exceptional case. Cancellation is checked every 1,024
     * processing steps, including enter and leave callbacks.
     *
     * @param root the walk root
     * @param visitor the callback receiver
     * @throws NullPointerException if {@code root}, {@code visitor}, a returned control or shape data is {@code null}
     * @throws CancelledException if cancellation is observed
     */
    public void walk(@NotNull final N root, @NotNull final TreeVisitor<N> visitor) {
        Objects.requireNonNull(root, "root");
        Objects.requireNonNull(visitor, "visitor");
        final WalkFrames<N> frames = new WalkFrames<>();
        frames.push(root, List.of());
        final FramePath<N> path = new FramePath<>(frames);
        final CancellationCounter counter = new CancellationCounter(this.cancellation);
        try {
            while (!frames.isEmpty()) {
                final N node = path.node();
                counter.visit();
                final WalkControl control = visitor.enter(node, path);
                if (control == null) {
                    throw new NullPointerException("visitor " + visitor.getClass().getName()
                            + " returned null control for a node of type " + node.getClass().getName());
                }
                if (control == WalkControl.STOP) {
                    return;
                }
                if (control == WalkControl.CONTINUE) {
                    final List<? extends N> children = checkedChildren(this.shape, node);
                    frames.pop();
                    frames.push(node, children);
                    if (!children.isEmpty()) {
                        final N child = checkedChild(this.shape, node, children, 0);
                        frames.advance(frames.depth() - 1);
                        frames.push(child, List.of());
                        continue;
                    }
                }
                counter.visit();
                visitor.leave(node, path);
                frames.pop();
                boolean descended = false;
                while (!frames.isEmpty()) {
                    final int level = frames.depth() - 1;
                    final List<? extends N> children = frames.children(level);
                    final int childIndex = frames.cursor(level);
                    if (childIndex < children.size()) {
                        final N parent = frames.node(level);
                        final N child = checkedChild(this.shape, parent, children, childIndex);
                        frames.advance(level);
                        frames.push(child, List.of());
                        descended = true;
                        break;
                    }
                    final N parent = frames.node(level);
                    counter.visit();
                    visitor.leave(parent, path);
                    frames.pop();
                }
                if (!descended && frames.isEmpty()) {
                    return;
                }
            }
        } finally {
            path.expire();
        }
    }

    /**
     * Reduces a tree iteratively in postorder.
     *
     * <p>Each callback receives an unmodifiable child-result list in child order. A null result raises an exception
     * naming the node's preorder index and class. Time is linear in visits; memory is proportional to depth plus
     * pending child results. Cancellation is checked every 1,024 processing steps, including each result application.
     *
     * @param <R> the result type
     * @param root the fold root
     * @param fold the non-null result function
     * @return the root result
     * @throws NullPointerException if {@code root}, {@code fold}, shape data or a fold result is {@code null}
     * @throws CancelledException if cancellation is observed
     */
    @NotNull
    public <R> R fold(@NotNull final N root, @NotNull final TreeFold<N, R> fold) {
        Objects.requireNonNull(root, "root");
        Objects.requireNonNull(fold, "fold");
        final WalkFrames<N> frames = new WalkFrames<>();
        final List<Integer> preorderIndices = new ArrayList<>();
        final List<R> results = new ArrayList<>();
        final CancellationCounter counter = new CancellationCounter(this.cancellation);
        int nextPreorderIndex = 0;

        counter.visit();
        frames.push(root, checkedChildren(this.shape, root));
        preorderIndices.add(nextPreorderIndex++);
        while (!frames.isEmpty()) {
            final int level = frames.depth() - 1;
            final List<? extends N> children = frames.children(level);
            final int childIndex = frames.cursor(level);
            if (childIndex < children.size()) {
                final N parent = frames.node(level);
                final N child = checkedChild(this.shape, parent, children, childIndex);
                frames.advance(level);
                counter.visit();
                frames.push(child, checkedChildren(this.shape, child));
                preorderIndices.add(nextPreorderIndex++);
                continue;
            }
            final N node = frames.node(level);
            final int childCount = children.size();
            final int from = results.size() - childCount;
            final List<R> childResults = childCount == 0
                    ? List.of()
                    : List.copyOf(results.subList(from, results.size()));
            if (childCount != 0) {
                results.subList(from, results.size()).clear();
            }
            final int preorderIndex = preorderIndices.removeLast();
            counter.visit();
            final R result = fold.apply(node, childResults);
            if (result == null) {
                throw new NullPointerException("fold returned null for the node at preorder index " + preorderIndex
                        + " of type " + node.getClass().getName());
            }
            results.add(result);
            frames.pop();
        }
        return results.getFirst();
    }

    /**
     * Finds the first preorder node accepted by a predicate.
     *
     * <p>The predicate is not called after a match. Cancellation is checked every 1,024 visits.
     *
     * @param root the search root
     * @param predicate the acceptance test
     * @return the first matching node, or {@code null}
     * @throws NullPointerException if {@code root}, {@code predicate} or shape data is {@code null}
     * @throws CancelledException if cancellation is observed
     */
    @Nullable
    public N find(@NotNull final N root, @NotNull final Predicate<? super N> predicate) {
        Objects.requireNonNull(root, "root");
        Objects.requireNonNull(predicate, "predicate");
        for (final N node : this.preorder(root)) {
            if (predicate.test(node)) {
                return node;
            }
        }
        return null;
    }

    /**
     * Collects preorder nodes assignable to an unrelated target type.
     *
     * <p>Matches are tested with {@link Class#isInstance(Object)} and converted with {@link Class#cast(Object)}.
     * Cancellation is checked every 1,024 visits.
     *
     * @param <T> the collected type
     * @param root the collection root
     * @param type the target runtime type
     * @return an unmodifiable match list in preorder
     * @throws NullPointerException if {@code root}, {@code type} or shape data is {@code null}
     * @throws CancelledException if cancellation is observed
     */
    @NotNull
    @Unmodifiable
    public <T> List<T> collect(@NotNull final N root, @NotNull final Class<T> type) {
        Objects.requireNonNull(root, "root");
        Objects.requireNonNull(type, "type");
        final List<T> result = new ArrayList<>();
        for (final N node : this.preorder(root)) {
            if (type.isInstance(node)) {
                result.add(type.cast(node));
            }
        }
        return List.copyOf(result);
    }

    /**
     * Counts node visits, including every occurrence of a shared node.
     *
     * <p>Cancellation is checked every 1,024 visits.
     *
     * @param root the counted root
     * @return the positive visit count
     * @throws NullPointerException if {@code root} or shape data is {@code null}
     * @throws IllegalStateException if more than {@link Integer#MAX_VALUE} nodes are visited
     * @throws CancelledException if cancellation is observed
     */
    @Range(from = 1, to = Integer.MAX_VALUE)
    public int size(@NotNull final N root) {
        Objects.requireNonNull(root, "root");
        int count = 0;
        for (final N ignored : this.preorder(root)) {
            count = checkedSizeIncrement(count);
        }
        return count;
    }

    /**
     * Increments a height without permitting signed integer wraparound.
     *
     * @param depth the greatest completed root-to-node edge count
     * @return {@code depth + 1}
     * @throws IllegalStateException if {@code depth} is already {@link Integer#MAX_VALUE}
     */
    @Range(from = 1, to = Integer.MAX_VALUE)
    static int checkedHeightIncrement(@Range(from = 0, to = Integer.MAX_VALUE) final int depth) {
        if (depth == Integer.MAX_VALUE) {
            throw new IllegalStateException("the tree height exceeds 2147483647");
        }
        return depth + 1;
    }

    /**
     * Increments a visit count without permitting signed integer wraparound.
     *
     * @param count the number of completed visits
     * @return {@code count + 1}
     * @throws IllegalStateException if {@code count} is already {@link Integer#MAX_VALUE}
     */
    @Range(from = 1, to = Integer.MAX_VALUE)
    static int checkedSizeIncrement(@Range(from = 0, to = Integer.MAX_VALUE) final int count) {
        if (count == Integer.MAX_VALUE) {
            throw new IllegalStateException(
                    "the tree has more than 2147483647 nodes; a shared subtree is counted once per occurrence");
        }
        return count + 1;
    }

    /**
     * Returns the greatest root-to-node edge count.
     *
     * <p>A leaf has height zero. Shared nodes contribute at every path on which they occur. Cancellation is checked
     * every 1,024 visits.
     *
     * @param root the measured root
     * @return zero for a leaf, otherwise the maximum reached depth
     * @throws NullPointerException if {@code root} or shape data is {@code null}
     * @throws IllegalStateException if a path exceeds {@link Integer#MAX_VALUE} edges
     * @throws CancelledException if cancellation is observed
     */
    @Range(from = 0, to = Integer.MAX_VALUE)
    public int height(@NotNull final N root) {
        Objects.requireNonNull(root, "root");
        final WalkFrames<N> frames = new WalkFrames<>();
        final CancellationCounter counter = new CancellationCounter(this.cancellation);
        counter.visit();
        frames.push(root, checkedChildren(this.shape, root));
        int maximum = 0;
        while (!frames.isEmpty()) {
            final int level = frames.depth() - 1;
            final List<? extends N> children = frames.children(level);
            final int childIndex = frames.cursor(level);
            if (childIndex >= children.size()) {
                counter.visit();
                frames.pop();
                continue;
            }
            final N parent = frames.node(level);
            final N child = checkedChild(this.shape, parent, children, childIndex);
            frames.advance(level);
            counter.visit();
            final int childDepth = checkedHeightIncrement(frames.depth() - 1);
            maximum = Math.max(maximum, childDepth);
            frames.push(child, checkedChildren(this.shape, child));
        }
        return maximum;
    }

    /**
     * Builds identity-based parent and child-index lookups for a proper tree.
     *
     * <p>A repeated identity, including a cycle, is rejected because one node cannot have two unambiguous positions.
     * Cancellation is checked every 1,024 visits.
     *
     * @param root the map root
     * @return an immutable parent map
     * @throws NullPointerException if {@code root} or shape data is {@code null}
     * @throws IllegalArgumentException if a node identity is reachable twice
     * @throws CancelledException if cancellation is observed
     */
    @NotNull
    public ParentMap<N> parents(@NotNull final N root) {
        Objects.requireNonNull(root, "root");
        final ParentBuilder<N> builder = new ParentBuilder<>();
        final WalkFrames<N> frames = new WalkFrames<>();
        final CancellationCounter counter = new CancellationCounter(this.cancellation);
        counter.visit();
        builder.add(root, -1, -1);
        frames.push(root, checkedChildren(this.shape, root));
        while (!frames.isEmpty()) {
            final int level = frames.depth() - 1;
            final List<? extends N> children = frames.children(level);
            final int childIndex = frames.cursor(level);
            if (childIndex >= children.size()) {
                counter.visit();
                frames.pop();
                continue;
            }
            final N parent = frames.node(level);
            final N child = checkedChild(this.shape, parent, children, childIndex);
            frames.advance(level);
            counter.visit();
            final int parentOrder = builder.orderOf(parent);
            if (!builder.add(child, parentOrder, childIndex)) {
                throw new IllegalArgumentException("node of type " + child.getClass().getName()
                        + " is reachable twice; a parent map needs a tree, not a shared graph");
            }
            frames.push(child, checkedChildren(this.shape, child));
        }
        return builder.build(root);
    }

    /**
     * Returns the first preorder node identity reached for a second time.
     *
     * <p>The operation terminates on cycles because a repeated node is returned before its children are consulted.
     * Cancellation is checked every 1,024 visits.
     *
     * @param root the graph root
     * @return the first repeated identity, or {@code null} for a proper tree
     * @throws NullPointerException if {@code root} or shape data is {@code null}
     * @throws CancelledException if cancellation is observed before a repetition is found
     */
    @Nullable
    public N firstShared(@NotNull final N root) {
        Objects.requireNonNull(root, "root");
        final IdentityTable seen = new IdentityTable(16);
        final WalkFrames<N> frames = new WalkFrames<>();
        final CancellationCounter counter = new CancellationCounter(this.cancellation);
        counter.visit();
        seen.add(root, null);
        frames.push(root, checkedChildren(this.shape, root));
        while (!frames.isEmpty()) {
            final int level = frames.depth() - 1;
            final List<? extends N> children = frames.children(level);
            final int childIndex = frames.cursor(level);
            if (childIndex >= children.size()) {
                counter.visit();
                frames.pop();
                continue;
            }
            final N parent = frames.node(level);
            final N child = checkedChild(this.shape, parent, children, childIndex);
            frames.advance(level);
            counter.visit();
            if (seen.orderOf(child) != IdentityTable.ABSENT) {
                return child;
            }
            seen.add(child, null);
            frames.push(child, checkedChildren(this.shape, child));
        }
        return null;
    }

    /**
     * Compares two tree occurrences by shallow node data and ordered child structure.
     *
     * <p>Pairs are processed in preorder. The shallow predicate runs before child lists are consulted and must compare
     * every node property except children. There is no identity shortcut, including when both roots are the same
     * object. The first false predicate or child-count mismatch ends comparison. Cancellation counts one pair as one
     * visit and checks every 1,024 pairs.
     *
     * @param first the first root
     * @param second the second root
     * @param shallow the non-child node comparison
     * @return {@code true} when all shallow data and ordered child structure agree
     * @throws NullPointerException if an argument or shape data is {@code null}
     * @throws CancelledException if cancellation is observed
     */
    public boolean structurallyEqual(@NotNull final N first,
            @NotNull final N second,
            @NotNull final BiPredicate<? super N, ? super N> shallow) {
        Objects.requireNonNull(first, "first");
        Objects.requireNonNull(second, "second");
        Objects.requireNonNull(shallow, "shallow");
        final ArrayDeque<N> left = new ArrayDeque<>();
        final ArrayDeque<N> right = new ArrayDeque<>();
        final CancellationCounter counter = new CancellationCounter(this.cancellation);
        left.push(first);
        right.push(second);
        while (!left.isEmpty()) {
            final N leftNode = left.pop();
            final N rightNode = right.pop();
            counter.visit();
            if (!shallow.test(leftNode, rightNode)) {
                return false;
            }
            final List<? extends N> leftChildren = checkedChildren(this.shape, leftNode);
            final List<? extends N> rightChildren = checkedChildren(this.shape, rightNode);
            if (leftChildren.size() != rightChildren.size()) {
                return false;
            }
            for (int index = leftChildren.size() - 1; index >= 0; index--) {
                left.push(checkedChild(this.shape, leftNode, leftChildren, index));
                right.push(checkedChild(this.shape, rightNode, rightChildren, index));
            }
        }
        return true;
    }

    /**
     * Computes a deterministic postorder structural hash.
     *
     * <p>For each node, the initial value is {@code shallow.applyAsInt(node)}; each child hash in document order
     * updates it as {@code hash = 31 * hash + childHash}. A leaf therefore has exactly its shallow hash. Cancellation
     * is checked every 1,024 visits.
     *
     * @param root the hash root
     * @param shallow the non-child node hash function
     * @return the deterministic structural hash
     * @throws NullPointerException if {@code root}, {@code shallow} or shape data is {@code null}
     * @throws CancelledException if cancellation is observed
     */
    public int structuralHash(@NotNull final N root,
            @NotNull final ToIntFunction<? super N> shallow) {
        Objects.requireNonNull(root, "root");
        Objects.requireNonNull(shallow, "shallow");
        return this.fold(root, (node, childHashes) -> {
            int hash = shallow.applyAsInt(node);
            for (final int childHash : childHashes) {
                hash = 31 * hash + childHash;
            }
            return hash;
        });
    }

    /**
     * Returns a bounded description without converting the shape.
     *
     * @return the fully qualified shape class name
     */
    @NotNull
    @Override
    public String toString() {
        return "Traversal[shape=" + this.shape.getClass().getName() + "]";
    }

    /**
     * Fetches a child list and turns a null return into a shape-specific contract failure.
     *
     * @param <N> the node type
     * @param shape the child provider
     * @param node the parent node
     * @return the non-null list returned by the shape
     * @throws NullPointerException if the shape returns null
     */
    @NotNull
    static <N> List<? extends N> checkedChildren(@NotNull final TreeShape<N> shape,
            @NotNull final N node) {
        final List<? extends N> children = shape.children(node);
        if (children == null) {
            throw new NullPointerException("shape " + shape.getClass().getName()
                    + " returned null children for a node of type " + node.getClass().getName());
        }
        return children;
    }

    /**
     * Takes one child and turns a null element into an indexed shape-contract failure.
     *
     * @param <N> the node type
     * @param shape the child provider used for the message
     * @param parent the node whose list is being consumed
     * @param children the stable child list
     * @param index the element being taken
     * @return the non-null child
     * @throws NullPointerException if the selected element is null
     */
    @NotNull
    static <N> N checkedChild(@NotNull final TreeShape<N> shape,
            @NotNull final N parent,
            @NotNull final List<? extends N> children,
            final int index) {
        final N child = children.get(index);
        if (child == null) {
            throw new NullPointerException("shape " + shape.getClass().getName()
                    + " returned a null child at index " + index
                    + " of a node of type " + parent.getClass().getName());
        }
        return child;
    }

    /**
     * Polls one token at the shared processing-step interval.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class CancellationCounter {

        /**
         * Receives interval polls.
         */
        @NotNull
        private final Cancellation cancellation;

        /**
         * Counts processing steps since the previous poll.
         */
        private int visits;

        /**
         * Starts an operation-local counter.
         *
         * @param cancellation the token to poll
         */
        private CancellationCounter(@NotNull final Cancellation cancellation) {
            this.cancellation = cancellation;
        }

        /**
         * Records one processing step and polls after the configured interval.
         *
         * @throws CancelledException if the interval ends after cancellation was requested
         */
        private void visit() {
            this.visits++;
            if (this.visits == CANCELLATION_INTERVAL) {
                this.visits = 0;
                this.cancellation.checkCancelled();
            }
        }
    }

    /**
     * Produces root-first depth-first nodes with an explicit frame stack.
     *
     * @param <N> the node type
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class PreorderIterator<N> implements Iterator<N> {

        /**
         * Supplies stable ordered children.
         */
        @NotNull
        private final TreeShape<N> shape;

        /**
         * Retains the root until the first advancement.
         */
        @NotNull
        private final N root;

        /**
         * Stores entered nodes and their next-child cursors.
         */
        @NotNull
        private final WalkFrames<N> frames = new WalkFrames<>();

        /**
         * Tracks cancellation across node entry and completed-frame processing.
         */
        @NotNull
        private final CancellationCounter counter;

        /**
         * Distinguishes the unvisited root from an exhausted empty stack.
         */
        private boolean started;

        /**
         * Creates a lazy independent preorder iterator.
         *
         * @param shape the child provider
         * @param cancellation the cancellation token
         * @param root the first node
         */
        private PreorderIterator(@NotNull final TreeShape<N> shape,
                @NotNull final Cancellation cancellation,
                @NotNull final N root) {
            this.shape = shape;
            this.root = root;
            this.counter = new CancellationCounter(cancellation);
        }

        /**
         * Reports whether the root or another unconsumed child remains.
         *
         * @return {@code true} when {@link #next()} can return a node
         */
        @Override
        public boolean hasNext() {
            if (!this.started) {
                return true;
            }
            this.discardCompletedFrames();
            return !this.frames.isEmpty();
        }

        /**
         * Enters and returns one node before its children.
         *
         * @return the next preorder node
         * @throws NoSuchElementException if iteration is exhausted
         * @throws CancelledException if cancellation is observed
         */
        @NotNull
        @Override
        public N next() {
            if (!this.started) {
                this.started = true;
                this.counter.visit();
                this.frames.push(this.root, checkedChildren(this.shape, this.root));
                return this.root;
            }
            this.discardCompletedFrames();
            if (this.frames.isEmpty()) {
                throw new NoSuchElementException();
            }
            final int level = this.frames.depth() - 1;
            final N parent = this.frames.node(level);
            final int childIndex = this.frames.cursor(level);
            final N child = checkedChild(this.shape, parent, this.frames.children(level), childIndex);
            this.frames.advance(level);
            this.counter.visit();
            this.frames.push(child, checkedChildren(this.shape, child));
            return child;
        }

        /**
         * Pops every node whose child list has been fully consumed.
         */
        private void discardCompletedFrames() {
            while (!this.frames.isEmpty()) {
                final int level = this.frames.depth() - 1;
                if (this.frames.cursor(level) < this.frames.children(level).size()) {
                    return;
                }
                this.counter.visit();
                this.frames.pop();
            }
        }
    }

    /**
     * Lazily removes the root from an underlying preorder sequence.
     *
     * @param <N> the node type
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class DescendantIterator<N> implements Iterator<N> {

        /**
         * Supplies the root-inclusive sequence.
         */
        @NotNull
        private final Iterator<N> preorder;

        /**
         * Marks that the root has been consumed.
         */
        private boolean initialized;

        /**
         * Wraps a fresh preorder iterator without advancing it.
         *
         * @param preorder the root-inclusive iterator
         */
        private DescendantIterator(@NotNull final Iterator<N> preorder) {
            this.preorder = preorder;
        }

        /**
         * Reports whether a node after the root remains.
         *
         * @return {@code true} when a descendant remains
         */
        @Override
        public boolean hasNext() {
            this.initialize();
            return this.preorder.hasNext();
        }

        /**
         * Returns the next node after the skipped root.
         *
         * @return the next preorder descendant
         * @throws NoSuchElementException if no descendant remains
         */
        @NotNull
        @Override
        public N next() {
            this.initialize();
            return this.preorder.next();
        }

        /**
         * Consumes the guaranteed root on first demand.
         */
        private void initialize() {
            if (!this.initialized) {
                this.preorder.next();
                this.initialized = true;
            }
        }
    }

    /**
     * Produces children-first depth-first nodes with a cached next value.
     *
     * @param <N> the node type
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class PostorderIterator<N> implements Iterator<N> {

        /**
         * Supplies stable ordered children.
         */
        @NotNull
        private final TreeShape<N> shape;

        /**
         * Retains the root until the first demand.
         */
        @NotNull
        private final N root;

        /**
         * Stores entered nodes and their next-child cursors.
         */
        @NotNull
        private final WalkFrames<N> frames = new WalkFrames<>();

        /**
         * Tracks cancellation across node entry and completed-frame processing.
         */
        @NotNull
        private final CancellationCounter counter;

        /**
         * Marks that root entry has occurred.
         */
        private boolean initialized;

        /**
         * Marks a prepared value not yet consumed by {@link #next()}.
         */
        private boolean ready;

        /**
         * Holds the completed node prepared by {@link #hasNext()}.
         */
        @Nullable
        private N nextValue;

        /**
         * Creates a lazy independent postorder iterator.
         *
         * @param shape the child provider
         * @param cancellation the cancellation token
         * @param root the traversal root
         */
        private PostorderIterator(@NotNull final TreeShape<N> shape,
                @NotNull final Cancellation cancellation,
                @NotNull final N root) {
            this.shape = shape;
            this.root = root;
            this.counter = new CancellationCounter(cancellation);
        }

        /**
         * Descends until one completed node is ready.
         *
         * @return {@code true} when a postorder value remains
         * @throws CancelledException if cancellation is observed during traversal advancement
         */
        @Override
        public boolean hasNext() {
            if (this.ready) {
                return true;
            }
            if (!this.initialized) {
                this.initialized = true;
                this.counter.visit();
                this.frames.push(this.root, checkedChildren(this.shape, this.root));
            }
            while (!this.frames.isEmpty()) {
                final int level = this.frames.depth() - 1;
                final List<? extends N> children = this.frames.children(level);
                final int childIndex = this.frames.cursor(level);
                if (childIndex < children.size()) {
                    final N parent = this.frames.node(level);
                    final N child = checkedChild(this.shape, parent, children, childIndex);
                    this.frames.advance(level);
                    this.counter.visit();
                    this.frames.push(child, checkedChildren(this.shape, child));
                } else {
                    this.nextValue = this.frames.node(level);
                    this.counter.visit();
                    this.frames.pop();
                    this.ready = true;
                    return true;
                }
            }
            return false;
        }

        /**
         * Returns one node after all its children.
         *
         * @return the next postorder node
         * @throws NoSuchElementException if iteration is exhausted
         * @throws CancelledException if cancellation is observed during preparation
         */
        @NotNull
        @Override
        public N next() {
            if (!this.hasNext()) {
                throw new NoSuchElementException();
            }
            final N result = Objects.requireNonNull(this.nextValue, "nextValue");
            this.nextValue = null;
            this.ready = false;
            return result;
        }
    }

    /**
     * Produces breadth-first nodes from an explicit queue.
     *
     * @param <N> the node type
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class LevelOrderIterator<N> implements Iterator<N> {

        /**
         * Supplies stable ordered children.
         */
        @NotNull
        private final TreeShape<N> shape;

        /**
         * Holds queued nodes in level and document order.
         */
        @NotNull
        private final ArrayDeque<N> queue = new ArrayDeque<>();

        /**
         * Tracks cancellation per dequeued node.
         */
        @NotNull
        private final CancellationCounter counter;

        /**
         * Creates a queue containing only the root without consulting its shape.
         *
         * @param shape the child provider
         * @param cancellation the cancellation token
         * @param root the traversal root
         */
        private LevelOrderIterator(@NotNull final TreeShape<N> shape,
                @NotNull final Cancellation cancellation,
                @NotNull final N root) {
            this.shape = shape;
            this.counter = new CancellationCounter(cancellation);
            this.queue.add(root);
        }

        /**
         * Reports whether a queued node remains.
         *
         * @return {@code true} when the queue is non-empty
         */
        @Override
        public boolean hasNext() {
            return !this.queue.isEmpty();
        }

        /**
         * Returns one queued node and appends its children.
         *
         * @return the next breadth-first node
         * @throws NoSuchElementException if iteration is exhausted
         * @throws CancelledException if cancellation is observed
         */
        @NotNull
        @Override
        public N next() {
            if (this.queue.isEmpty()) {
                throw new NoSuchElementException();
            }
            final N node = this.queue.removeFirst();
            this.counter.visit();
            final List<? extends N> children = checkedChildren(this.shape, node);
            for (int index = 0; index < children.size(); index++) {
                this.queue.addLast(checkedChild(this.shape, node, children, index));
            }
            return node;
        }
    }

    /**
     * Produces balanced enter and leave events from one frame stack.
     *
     * @param <N> the node type
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class EventIterator<N> implements Iterator<WalkEvent<N>> {

        /**
         * Supplies stable ordered children.
         */
        @NotNull
        private final TreeShape<N> shape;

        /**
         * Retains the root until its entry event.
         */
        @NotNull
        private final N root;

        /**
         * Stores entered nodes until their leave event.
         */
        @NotNull
        private final WalkFrames<N> frames = new WalkFrames<>();

        /**
         * Tracks cancellation for entry and leave event production.
         */
        @NotNull
        private final CancellationCounter counter;

        /**
         * Distinguishes the pending root entry from exhaustion.
         */
        private boolean started;

        /**
         * Creates a lazy independent event iterator.
         *
         * @param shape the child provider
         * @param cancellation the cancellation token
         * @param root the traversal root
         */
        private EventIterator(@NotNull final TreeShape<N> shape,
                @NotNull final Cancellation cancellation,
                @NotNull final N root) {
            this.shape = shape;
            this.root = root;
            this.counter = new CancellationCounter(cancellation);
        }

        /**
         * Reports whether a root entry or active-frame event remains.
         *
         * @return {@code true} when another event can be returned
         */
        @Override
        public boolean hasNext() {
            return !this.started || !this.frames.isEmpty();
        }

        /**
         * Returns the next depth-first entry or departure.
         *
         * @return the next correctly nested event
         * @throws NoSuchElementException if iteration is exhausted
         * @throws CancelledException if cancellation is observed before an event
         */
        @NotNull
        @Override
        public WalkEvent<N> next() {
            if (!this.started) {
                this.started = true;
                this.counter.visit();
                this.frames.push(this.root, checkedChildren(this.shape, this.root));
                return new WalkEvent.Enter<>(this.root);
            }
            if (this.frames.isEmpty()) {
                throw new NoSuchElementException();
            }
            final int level = this.frames.depth() - 1;
            final List<? extends N> children = this.frames.children(level);
            final int childIndex = this.frames.cursor(level);
            if (childIndex < children.size()) {
                final N parent = this.frames.node(level);
                final N child = checkedChild(this.shape, parent, children, childIndex);
                this.frames.advance(level);
                this.counter.visit();
                this.frames.push(child, checkedChildren(this.shape, child));
                return new WalkEvent.Enter<>(child);
            }
            final N node = this.frames.node(level);
            this.counter.visit();
            this.frames.pop();
            return new WalkEvent.Leave<>(node);
        }
    }

    /**
     * Accumulates compact parent arrays while detecting identity reuse.
     *
     * @param <N> the node type
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class ParentBuilder<N> {

        /**
         * Maps node identities to their array order.
         */
        @NotNull
        private final IdentityTable index = new IdentityTable(16);

        /**
         * Stores nodes in preorder.
         */
        @NotNull
        private Object[] nodes = new Object[16];

        /**
         * Stores parent orders parallel to {@link #nodes}.
         */
        @NotNull
        private int[] parentOrders = new int[16];

        /**
         * Stores child indices parallel to {@link #nodes}.
         */
        @NotNull
        private int[] childIndices = new int[16];

        /**
         * Counts populated array elements.
         */
        private int size;

        /**
         * Adds one new node identity and its position.
         *
         * @param node the node identity
         * @param parentOrder its parent array order, or minus one
         * @param childIndex its parent-list index, or minus one
         * @return {@code false} when the identity is already present
         */
        private boolean add(@NotNull final N node, final int parentOrder, final int childIndex) {
            if (this.index.orderOf(node) != IdentityTable.ABSENT) {
                return false;
            }
            this.ensureCapacity(this.size + 1);
            this.index.add(node, null);
            this.nodes[this.size] = node;
            this.parentOrders[this.size] = parentOrder;
            this.childIndices[this.size] = childIndex;
            this.size++;
            return true;
        }

        /**
         * Returns the array order of a node already added by the traversal.
         *
         * @param node the present node
         * @return its preorder array order
         * @throws IllegalStateException if the traversal asks for an unknown parent
         */
        private int orderOf(@NotNull final N node) {
            final int order = this.index.orderOf(node);
            if (order == IdentityTable.ABSENT) {
                throw new IllegalStateException("parent builder lost an entered node");
            }
            return order;
        }

        /**
         * Transfers right-sized arrays into an immutable parent map.
         *
         * @param root the tree root
         * @return the completed parent map
         */
        @NotNull
        private ParentMap<N> build(@NotNull final N root) {
            return new ParentMap<>(
                    root,
                    this.index.compacted(),
                    Arrays.copyOf(this.nodes, this.size),
                    Arrays.copyOf(this.parentOrders, this.size),
                    Arrays.copyOf(this.childIndices, this.size));
        }

        /**
         * Grows all arrays together while preserving their populated prefix.
         *
         * @param required the required element capacity
         */
        private void ensureCapacity(final int required) {
            if (required <= this.nodes.length) {
                return;
            }
            final int capacity = Math.max(required, this.nodes.length << 1);
            this.nodes = Arrays.copyOf(this.nodes, capacity);
            this.parentOrders = Arrays.copyOf(this.parentOrders, capacity);
            this.childIndices = Arrays.copyOf(this.childIndices, capacity);
        }
    }
}
