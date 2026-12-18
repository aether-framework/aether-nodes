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

package de.splatgames.aether.nodes.tree.internal;

import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Range;

import java.util.Arrays;
import java.util.List;
import java.util.Objects;

/**
 * Stores an iterative walk's node, child list and child cursor per depth level.
 *
 * <p>Parallel arrays avoid allocating a frame and boxed cursor for every visited node. Child lists are retained by
 * reference because a tree shape guarantees their stability for the duration of an operation. Instances are mutable,
 * confined to one thread and not thread-safe.
 *
 * @param <N> the node type
 * @author Erik Pförtner
 * @since 0.1.0
 */
@ApiStatus.Internal
public final class WalkFrames<N> {

    /**
     * Provides enough levels for ordinary shallow trees before the first growth.
     */
    private static final int INITIAL_CAPACITY = 16;

    /**
     * Stores the node at each active level.
     */
    @NotNull
    private Object[] nodes;

    /**
     * Stores the stable child list at each active level.
     */
    @NotNull
    private Object[] children;

    /**
     * Stores the next child index at each active level.
     */
    @NotNull
    private int[] cursors;

    /**
     * Counts active levels in the parallel arrays.
     */
    private int depth;

    /**
     * Creates an empty frame stack.
     */
    public WalkFrames() {
        this.nodes = new Object[INITIAL_CAPACITY];
        this.children = new Object[INITIAL_CAPACITY];
        this.cursors = new int[INITIAL_CAPACITY];
    }

    /**
     * Returns the number of active levels.
     *
     * @return zero when empty, otherwise one plus the highest valid level
     */
    @Range(from = 0, to = Integer.MAX_VALUE)
    public int depth() {
        return this.depth;
    }

    /**
     * Reports whether no frame is active.
     *
     * @return {@code true} when {@link #depth()} is zero
     */
    public boolean isEmpty() {
        return this.depth == 0;
    }

    /**
     * Appends a frame whose child cursor starts at zero.
     *
     * @param node the frame node
     * @param children the stable ordered child list
     * @throws NullPointerException if {@code node} or {@code children} is {@code null}
     */
    public void push(@NotNull final N node, @NotNull final List<? extends N> children) {
        Objects.requireNonNull(node, "node");
        Objects.requireNonNull(children, "children");
        this.ensureCapacity(this.depth + 1);
        this.nodes[this.depth] = node;
        this.children[this.depth] = children;
        this.cursors[this.depth] = 0;
        this.depth++;
    }

    /**
     * Removes the deepest frame and clears its references.
     *
     * @throws IllegalStateException if the stack is empty
     */
    public void pop() {
        if (this.depth == 0) {
            throw new IllegalStateException("cannot pop an empty walk frame stack");
        }
        this.depth--;
        this.nodes[this.depth] = null;
        this.children[this.depth] = null;
        this.cursors[this.depth] = 0;
    }

    /**
     * Removes every frame and clears all retained references.
     */
    public void clear() {
        Arrays.fill(this.nodes, 0, this.depth, null);
        Arrays.fill(this.children, 0, this.depth, null);
        Arrays.fill(this.cursors, 0, this.depth, 0);
        this.depth = 0;
    }

    /**
     * Returns the node held at an active level.
     *
     * @param level the zero-based frame level
     * @return the node stored at {@code level}
     * @throws IllegalArgumentException if {@code level} is outside the active range
     */
    @NotNull
    @SuppressWarnings("unchecked")
    public N node(final int level) {
        this.requireLevel(level);
        // Every value enters through push with the stack's node type.
        return (N) this.nodes[level];
    }

    /**
     * Returns the child list held at an active level.
     *
     * @param level the zero-based frame level
     * @return the list stored at {@code level}
     * @throws IllegalArgumentException if {@code level} is outside the active range
     */
    @NotNull
    @SuppressWarnings("unchecked")
    public List<? extends N> children(final int level) {
        this.requireLevel(level);
        // Every value enters through push with the stack's node type.
        return (List<? extends N>) this.children[level];
    }

    /**
     * Returns the next child index of an active level.
     *
     * @param level the zero-based frame level
     * @return the stored child cursor
     * @throws IllegalArgumentException if {@code level} is outside the active range
     */
    public int cursor(final int level) {
        this.requireLevel(level);
        return this.cursors[level];
    }

    /**
     * Advances an active level's child cursor by one.
     *
     * @param level the zero-based frame level
     * @throws IllegalArgumentException if {@code level} is outside the active range
     */
    public void advance(final int level) {
        this.requireLevel(level);
        this.cursors[level]++;
    }

    /**
     * Replaces an active level's child cursor.
     *
     * @param level the zero-based frame level
     * @param cursor the cursor value used by the owning algorithm
     * @throws IllegalArgumentException if {@code level} is outside the active range
     */
    public void setCursor(final int level, final int cursor) {
        this.requireLevel(level);
        this.cursors[level] = cursor;
    }

    /**
     * Enlarges all arrays together while preserving their active prefix.
     *
     * @param required the minimum capacity
     */
    private void ensureCapacity(final int required) {
        if (required <= this.nodes.length) {
            return;
        }
        final int capacity = Math.max(required, this.nodes.length << 1);
        this.nodes = Arrays.copyOf(this.nodes, capacity);
        this.children = Arrays.copyOf(this.children, capacity);
        this.cursors = Arrays.copyOf(this.cursors, capacity);
    }

    /**
     * Rejects an index that does not name an active frame.
     *
     * @param level the candidate frame level
     * @throws IllegalArgumentException if the level is outside the active range
     */
    private void requireLevel(final int level) {
        if (level < 0 || level >= this.depth) {
            throw new IllegalArgumentException("level " + level + " is outside 0.." + (this.depth - 1));
        }
    }
}
