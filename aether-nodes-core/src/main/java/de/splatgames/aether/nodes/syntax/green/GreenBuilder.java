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

package de.splatgames.aether.nodes.syntax.green;

import de.splatgames.aether.nodes.kind.SyntaxKind;
import org.jetbrains.annotations.CheckReturnValue;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;

import java.lang.ref.ReferenceQueue;
import java.lang.ref.WeakReference;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.NavigableMap;
import java.util.Objects;
import java.util.TreeMap;

/**
 * Builds one immutable green tree by receiving nodes, tokens and subtrees in document order.
 *
 * <p>Open nodes are represented by parallel heap arrays rather than the Java call stack, so nesting is bounded by
 * available heap instead of thread-stack depth. {@link #create()} owns a fresh {@link GreenCache};
 * {@link #create(GreenCache)} allows one caller-confined cache to be reused deliberately.
 *
 * <!-- @formatter:off -->
 * {@snippet lang=java id=greenBuildTree :
 * final GreenBuilder builder = GreenBuilder.create();
 * builder.startNode(BINARY);
 * builder.token(NUMBER, "1");
 * builder.token(
 *         PLUS,
 *         "+",
 *         List.of(new GreenTrivia(WHITESPACE, " ")),
 *         List.of(new GreenTrivia(WHITESPACE, " ")));
 * builder.token(NUMBER, "2");
 * builder.finishNode();
 * final GreenNode root = builder.finish();
 * final List<Object> result = List.of(root.text(), root.childCount());
 * // ["1 + 2", 3]
 * return result;
 * }
 * <!-- @formatter:on -->
 *
 * <h2>Lifecycle</h2>
 * A builder is confined to one thread and is single-use. {@link #finish()} requires exactly one root node and no open
 * nodes. After it succeeds, every construction operation rejects further use. The bounded {@link #toString()}
 * representation remains available for diagnostics and reports the finished state.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see GreenCache
 * @see Checkpoint
 */
public final class GreenBuilder {

    /**
     * Sets the initial capacity of child and parent storage.
     */
    private static final int INITIAL_CAPACITY = 16;

    /**
     * Selects the greatest practical growable array length.
     */
    private static final int MAX_ARRAY_SIZE = Integer.MAX_VALUE - 8;

    /**
     * Interns every token and every eligible completed node.
     */
    @NotNull
    private final GreenCache cache;

    /**
     * Stores root-level and open-node children in document order.
     */
    @NotNull
    private GreenElement[] children;

    /**
     * Counts live entries in {@link #children}.
     */
    private int size;

    /**
     * Stores the child-buffer start for each open node.
     */
    @NotNull
    private int[] parentStart;

    /**
     * Stores the kind parallel to each open node start.
     */
    @NotNull
    private SyntaxKind[] parentKind;

    /**
     * Counts currently open nodes.
     */
    private int depth;

    /**
     * Advances whenever a node closes at a corresponding nesting depth.
     */
    @NotNull
    private int[] generations;

    /**
     * Indexes weak checkpoint registrations by their captured depth and child-buffer position.
     *
     * <p>Closing a node invalidates every live checkpoint after its replacement position. The index never keeps a
     * discarded checkpoint reachable, and creates a depth index only when that depth captures a checkpoint.
     */
    @NotNull
    private final NavigableMap<Integer, NavigableMap<Integer, List<CheckpointReference>>> checkpointsByDepth =
            new TreeMap<>();

    /**
     * Receives registrations whose checkpoint handles have become unreachable to the caller.
     */
    @NotNull
    private final ReferenceQueue<Checkpoint> discardedCheckpoints = new ReferenceQueue<>();

    /**
     * Records successful terminal completion.
     */
    private boolean finished;

    /**
     * Creates an empty builder around one caller-confined cache.
     *
     * @param cache the cache used for every token and completed node
     * @throws NullPointerException if {@code cache} is {@code null}
     */
    private GreenBuilder(@NotNull final GreenCache cache) {
        this.cache = Objects.requireNonNull(cache, "cache");
        this.children = new GreenElement[INITIAL_CAPACITY];
        this.parentStart = new int[INITIAL_CAPACITY];
        this.parentKind = new SyntaxKind[INITIAL_CAPACITY];
        this.generations = new int[INITIAL_CAPACITY];
    }

    /**
     * Creates an empty single-use builder owning a fresh cache.
     *
     * @return a new builder
     */
    @NotNull
    @Contract(value = "-> new", pure = true)
    public static GreenBuilder create() {
        return new GreenBuilder(GreenCache.create());
    }

    /**
     * Creates an empty single-use builder using a supplied caller-confined cache.
     *
     * @param cache the cache used for every token and completed node
     * @return a new builder
     * @throws NullPointerException if {@code cache} is {@code null}
     */
    @NotNull
    @Contract(value = "_ -> new", pure = true)
    public static GreenBuilder create(@NotNull final GreenCache cache) {
        return new GreenBuilder(Objects.requireNonNull(cache, "cache"));
    }

    /**
     * Opens a node whose children begin at the current document position.
     *
     * @param kind the node kind
     * @throws NullPointerException if {@code kind} is {@code null}
     * @throws IllegalArgumentException if {@code kind} is not a node kind
     * @throws IllegalStateException if the builder is finished or its nesting storage cannot grow
     */
    public void startNode(@NotNull final SyntaxKind kind) {
        this.requireActive();
        Objects.requireNonNull(kind, "kind");
        GreenNode.requireNodeKind(kind);
        this.pushNode(this.size, kind);
    }

    /**
     * Closes the innermost open node, interns it when eligible and appends it to its parent level.
     *
     * <p>The operation is linear in the completed node's direct child count.
     *
     * @throws IllegalStateException if no node is open, the builder is finished or storage cannot grow
     * @throws IllegalArgumentException if the completed node's full text length exceeds {@link Integer#MAX_VALUE}
     */
    public void finishNode() {
        this.requireActive();
        if (this.depth == 0) {
            throw new IllegalStateException("finishNode without an open node");
        }
        final int closingDepth = this.depth;
        final int parentIndex = closingDepth - 1;
        final int childStart = this.parentStart[parentIndex];
        final SyntaxKind kind = this.parentKind[parentIndex];
        final GreenNode node = this.cache.node(kind, this.children, childStart, this.size);
        this.generations[closingDepth]++;
        this.invalidateCheckpointsAtDepth(closingDepth);
        Arrays.fill(this.children, childStart, this.size, null);
        this.size = childStart;
        this.depth = parentIndex;
        this.parentKind[parentIndex] = null;
        this.append(node);
        this.invalidateCheckpointsAfter(parentIndex, childStart);
    }

    /**
     * Appends a token without trivia through the builder's cache.
     *
     * @param kind the non-trivia token kind
     * @param text exact token text, which may be empty
     * @throws NullPointerException if {@code kind} or {@code text} is {@code null}
     * @throws IllegalArgumentException if the kind category is invalid or the total text length overflows
     * @throws IllegalStateException if the builder is finished or child storage cannot grow
     */
    public void token(@NotNull final SyntaxKind kind, @NotNull final String text) {
        this.token(kind, text, List.of(), List.of());
    }

    /**
     * Appends a token with exact trivia through the builder's cache.
     *
     * @param kind the non-trivia token kind
     * @param text exact token text, which may be empty
     * @param leading leading trivia in document order
     * @param trailing trailing trivia in document order
     * @throws NullPointerException if an argument or trivia element is {@code null}
     * @throws IllegalArgumentException if the kind category is invalid or the total text length overflows
     * @throws IllegalStateException if the builder is finished or child storage cannot grow
     */
    public void token(@NotNull final SyntaxKind kind, @NotNull final String text,
                      @NotNull final List<GreenTrivia> leading,
                      @NotNull final List<GreenTrivia> trailing) {
        this.requireActive();
        final GreenToken token = this.cache.token(kind, text, leading, trailing);
        this.append(token);
    }

    /**
     * Appends a prebuilt immutable subtree at the current document position without changing its identity.
     *
     * @param element the token or node to append
     * @throws NullPointerException if {@code element} is {@code null}
     * @throws IllegalStateException if the builder is finished or child storage cannot grow
     */
    public void element(@NotNull final GreenElement element) {
        this.requireActive();
        this.append(Objects.requireNonNull(element, "element"));
    }

    /**
     * Captures the current child position, nesting depth and generation as an opaque handle.
     *
     * @return a new checkpoint owned by this builder
     * @throws IllegalStateException if the builder is finished
     */
    @NotNull
    @CheckReturnValue
    public Checkpoint checkpoint() {
        this.requireActive();
        final Checkpoint checkpoint = new Checkpoint(this, this.size, this.depth, this.generations[this.depth]);
        final NavigableMap<Integer, List<CheckpointReference>> checkpoints = this.checkpointsAtDepth(this.depth);
        final List<CheckpointReference> atPosition = checkpoints.computeIfAbsent(this.size, _ -> new ArrayList<>());
        atPosition.add(new CheckpointReference(
                checkpoint, this.discardedCheckpoints, checkpoints, atPosition, this.size));
        return checkpoint;
    }

    /**
     * Opens a node around every element appended since a valid checkpoint at the current depth.
     *
     * <!-- @formatter:off -->
     * {@snippet lang=java id=greenPrecede :
     * final GreenBuilder builder = GreenBuilder.create();
     * final GreenBuilder.Checkpoint left = builder.checkpoint();
     * builder.token(NUMBER, "1");
     * builder.token(PLUS, "+");
     * builder.startNodeAt(left, BINARY);
     * builder.token(NUMBER, "2");
     * builder.finishNode();
     * final GreenNode root = builder.finish();
     * final List<Object> result = List.of(root.text(), root.childCount());
     * // ["1+2", 3]
     * return result;
     * }
     * <!-- @formatter:on -->
     *
     * <p>A checkpoint may be reused after the node it opened is closed, allowing left-deep wrapping. It becomes stale
     * when a node closes at the checkpoint's own depth or when wrapping removes the position it names.
     *
     * @param checkpoint the opaque handle to an earlier position in this builder
     * @param kind the node kind to open
     * @throws NullPointerException if {@code checkpoint} or {@code kind} is {@code null}
     * @throws IllegalArgumentException if {@code kind} is not a node kind
     * @throws IllegalStateException if the builder is finished, the checkpoint belongs to another builder, has another
     *         depth, is stale, or nesting storage cannot grow
     */
    public void startNodeAt(@NotNull final Checkpoint checkpoint, @NotNull final SyntaxKind kind) {
        this.requireActive();
        Objects.requireNonNull(checkpoint, "checkpoint");
        Objects.requireNonNull(kind, "kind");
        GreenNode.requireNodeKind(kind);
        if (checkpoint.owner != this) {
            throw new IllegalStateException("checkpoint belongs to another builder");
        }
        if (checkpoint.depth != this.depth) {
            throw new IllegalStateException(
                    "checkpoint was taken at depth " + checkpoint.depth + ", the builder is at depth " + this.depth);
        }
        final int childStart = this.depth == 0 ? 0 : this.parentStart[this.depth - 1];
        if (checkpoint.stale || checkpoint.generation != this.generations[this.depth]
                || checkpoint.position > this.size || checkpoint.position < childStart) {
            throw new IllegalStateException("checkpoint is stale");
        }
        this.pushNode(checkpoint.position, kind);
    }

    /**
     * Completes the single root node and permanently closes the builder.
     *
     * <p>The checks are constant-time; all child work occurs while nodes are closed. A successful result is immutable
     * and independent of the builder's later reachability.
     *
     * @return the only root node
     * @throws IllegalStateException if the builder is finished, a node remains open, the root count is not one, or the
     *         single root element is a token
     */
    @NotNull
    public GreenNode finish() {
        this.requireActive();
        if (this.depth > 0) {
            throw new IllegalStateException("finish with " + this.depth + " open nodes");
        }
        if (this.size != 1) {
            throw new IllegalStateException(
                    "the tree root must be exactly one node, found " + this.size + " elements");
        }
        final GreenElement root = this.children[0];
        if (root instanceof GreenToken token) {
            throw new IllegalStateException(
                    "the tree root must be a node, found token " + token.kind().qualifiedName());
        }
        this.finished = true;
        return (GreenNode) root;
    }

    /**
     * Returns bounded mutable-state information without walking appended subtrees.
     *
     * @return the finished marker or current open depth and child-buffer size
     */
    @NotNull
    @Override
    public String toString() {
        if (this.finished) {
            return "GreenBuilder finished";
        }
        return "GreenBuilder depth=" + this.depth + " children=" + this.size;
    }

    /**
     * Returns the weak checkpoint index for one depth, creating it only when a checkpoint uses that depth.
     *
     * @param targetDepth the non-negative nesting depth
     * @return the mutable position index for that depth
     */
    @NotNull
    private NavigableMap<Integer, List<CheckpointReference>> checkpointsAtDepth(final int targetDepth) {
        return this.checkpointsByDepth.computeIfAbsent(targetDepth, _ -> new TreeMap<>());
    }

    /**
     * Marks and releases every checkpoint captured inside a node that has just closed.
     *
     * @param targetDepth the depth that has just closed
     */
    private void invalidateCheckpointsAtDepth(final int targetDepth) {
        final NavigableMap<Integer, List<CheckpointReference>> checkpoints =
                this.checkpointsByDepth.remove(targetDepth);
        if (checkpoints != null) {
            markStale(checkpoints);
        }
    }

    /**
     * Marks and releases checkpoints whose named positions were replaced by one completed child node.
     *
     * @param targetDepth the parent depth that receives the completed child
     * @param replacementStart the retained position of the completed child
     */
    private void invalidateCheckpointsAfter(final int targetDepth, final int replacementStart) {
        final NavigableMap<Integer, List<CheckpointReference>> checkpoints =
                this.checkpointsByDepth.get(targetDepth);
        if (checkpoints == null) {
            return;
        }
        final NavigableMap<Integer, List<CheckpointReference>> afterReplacement =
                checkpoints.tailMap(replacementStart, false);
        markStale(afterReplacement);
        afterReplacement.clear();
        if (checkpoints.isEmpty()) {
            this.checkpointsByDepth.remove(targetDepth);
        }
    }

    /**
     * Marks every still-reachable checkpoint represented by one position index stale.
     *
     * @param checkpoints the position index whose live handles become stale
     */
    private static void markStale(@NotNull final NavigableMap<Integer, List<CheckpointReference>> checkpoints) {
        for (final List<CheckpointReference> samePosition : checkpoints.values()) {
            for (final CheckpointReference reference : samePosition) {
                final Checkpoint checkpoint = reference.get();
                if (checkpoint != null) {
                    checkpoint.markStale();
                }
            }
        }
    }

    /**
     * Releases registrations for checkpoint handles that callers have discarded.
     */
    private void removeDiscardedCheckpoints() {
        for (CheckpointReference discarded = (CheckpointReference) this.discardedCheckpoints.poll();
             discarded != null;
             discarded = (CheckpointReference) this.discardedCheckpoints.poll()) {
            discarded.remove();
        }
    }

    /**
     * Pushes one validated open-node frame at the current depth.
     *
     * @param childStart the first child position belonging to the new node
     * @param kind the validated node kind
     * @throws IllegalStateException if nesting storage cannot grow
     */
    private void pushNode(final int childStart, @NotNull final SyntaxKind kind) {
        this.ensureDepthCapacity(this.depth + 1);
        this.parentStart[this.depth] = childStart;
        this.parentKind[this.depth] = kind;
        this.depth++;
    }

    /**
     * Appends one non-null element after growing the shared child buffer when required.
     *
     * @param element the immutable element
     * @throws IllegalStateException if child storage cannot grow
     */
    private void append(@NotNull final GreenElement element) {
        this.ensureChildCapacity(this.size + 1);
        this.children[this.size] = element;
        this.size++;
    }

    /**
     * Grows the child buffer by doubling while preserving the live prefix.
     *
     * @param required the required live capacity
     * @throws IllegalStateException if the buffer cannot grow far enough
     */
    private void ensureChildCapacity(final int required) {
        if (required <= this.children.length) {
            return;
        }
        final int capacity = grownCapacity(this.children.length, required);
        this.children = Arrays.copyOf(this.children, capacity);
    }

    /**
     * Grows all parallel nesting arrays together, including one generation slot for the resulting depth.
     *
     * @param requiredDepth the depth after the pending push
     * @throws IllegalStateException if the arrays cannot grow far enough
     */
    private void ensureDepthCapacity(final int requiredDepth) {
        final int required = requiredDepth + 1;
        if (required <= this.generations.length) {
            return;
        }
        final int capacity = grownCapacity(this.generations.length, required);
        this.parentStart = Arrays.copyOf(this.parentStart, capacity);
        this.parentKind = Arrays.copyOf(this.parentKind, capacity);
        this.generations = Arrays.copyOf(this.generations, capacity);
    }

    /**
     * Computes a doubled array capacity without overflowing the implementation ceiling.
     *
     * @param current the current positive capacity
     * @param required the required minimum capacity
     * @return a valid new capacity
     * @throws IllegalStateException if {@code required} exceeds the implementation ceiling
     */
    private static int grownCapacity(final int current, final int required) {
        if (required < 0 || required > MAX_ARRAY_SIZE) {
            throw new IllegalStateException("green builder capacity exhausted");
        }
        final int doubled = current >= MAX_ARRAY_SIZE / 2 ? MAX_ARRAY_SIZE : current * 2;
        final int result = Math.max(doubled, required);
        if (result < required) {
            throw new IllegalStateException("green builder capacity exhausted");
        }
        return result;
    }

    /**
     * Rejects every construction operation after successful terminal completion.
     *
     * @throws IllegalStateException if the builder is already finished
     */
    private void requireActive() {
        if (this.finished) {
            throw new IllegalStateException("builder already finished");
        }
        this.removeDiscardedCheckpoints();
    }

    /**
     * Weakly indexes one checkpoint handle at one depth and child-buffer position.
     *
     * <p>The registration keeps only the metadata needed to unlink itself after the handle becomes unreachable. It does
     * not keep the checkpoint, its builder or any caller-owned state alive.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class CheckpointReference extends WeakReference<Checkpoint> {

        /**
         * Identifies position lists at the registration's captured depth.
         */
        @NotNull
        private final NavigableMap<Integer, List<CheckpointReference>> checkpoints;

        /**
         * Holds every registration captured at the same position.
         */
        @NotNull
        private final List<CheckpointReference> atPosition;

        /**
         * Stores the key under which {@link #atPosition} is registered.
         */
        private final int position;

        /**
         * Registers one checkpoint for later stale marking and automatic unlinking.
         *
         * @param checkpoint the checkpoint weakly indexed by this registration
         * @param queue the queue notified when {@code checkpoint} becomes unreachable
         * @param checkpoints the depth-local position index
         * @param atPosition registrations at {@code position}
         * @param position the captured child-buffer position
         */
        private CheckpointReference(@NotNull final Checkpoint checkpoint,
                                    @NotNull final ReferenceQueue<Checkpoint> queue,
                                    @NotNull final NavigableMap<Integer, List<CheckpointReference>> checkpoints,
                                    @NotNull final List<CheckpointReference> atPosition,
                                    final int position) {
            super(checkpoint, queue);
            this.checkpoints = checkpoints;
            this.atPosition = atPosition;
            this.position = position;
        }

        /**
         * Unlinks this registration and removes its empty position list when it remains current.
         */
        private void remove() {
            this.atPosition.remove(this);
            if (this.atPosition.isEmpty() && Objects.equals(this.checkpoints.get(this.position), this.atPosition)) {
                this.checkpoints.remove(this.position);
            }
        }
    }

    /**
     * Identifies one child position and generation at one nesting level of one builder.
     *
     * <p>A checkpoint belongs permanently to its creating builder and nesting level. It becomes stale when that level
     * closes a node or wrapping removes its position. The builder tracks it weakly, so discarded handles do not remain
     * reachable through an active builder. Equality is identity. A similarly named parser checkpoint is an unrelated
     * concept.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     * @see GreenBuilder#checkpoint()
     * @see GreenBuilder#startNodeAt(Checkpoint, SyntaxKind)
     */
    public static final class Checkpoint {

        /**
         * Retains the only builder allowed to consume the handle.
         */
        @NotNull
        private final GreenBuilder owner;

        /**
         * Stores the child-buffer position at capture time.
         */
        private final int position;

        /**
         * Stores the open-node depth at capture time.
         */
        private final int depth;

        /**
         * Stores the closing generation at the captured depth.
         */
        private final int generation;

        /**
         * Records whether a later wrap removed the named child-buffer boundary.
         */
        private boolean stale;

        /**
         * Captures one complete opaque builder position.
         *
         * @param owner the creating builder
         * @param position the live child-buffer position
         * @param depth the open-node depth
         * @param generation the current generation at that depth
         */
        Checkpoint(@NotNull final GreenBuilder owner, final int position, final int depth, final int generation) {
            this.owner = owner;
            this.position = position;
            this.depth = depth;
            this.generation = generation;
        }

        /**
         * Marks this opaque handle unusable after its named position no longer exists.
         */
        private void markStale() {
            this.stale = true;
        }

        /**
         * Returns bounded nesting and child-position information without exposing the owner or generation.
         *
         * @return the checkpoint depth and position
         */
        @NotNull
        @Override
        public String toString() {
            return "checkpoint(depth=" + this.depth + ", position=" + this.position + ")";
        }
    }
}
