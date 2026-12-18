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

import de.splatgames.aether.nodes.tree.internal.WalkFrames;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/**
 * Projects a frame stack as one reusable live tree path.
 *
 * <p>The frame immediately above a node has already advanced past that node, so its cursor minus one is the child's
 * index. Visitor walks expire their instance in a {@code finally} block; cursor paths intentionally remain live.
 *
 * @param <N> the node type
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class FramePath<N> implements TreePath<N> {

    /**
     * Supplies the current root-to-node frame sequence.
     */
    @NotNull
    private final WalkFrames<N> frames;

    /**
     * Marks a callback-scoped path whose owning walk has returned.
     */
    private boolean expired;

    /**
     * Wraps a non-empty frame stack.
     *
     * @param frames the live frame stack
     * @throws NullPointerException if {@code frames} is {@code null}
     */
    FramePath(@NotNull final WalkFrames<N> frames) {
        this.frames = Objects.requireNonNull(frames, "frames");
    }

    /**
     * Prevents subsequent access after a visitor walk completes.
     */
    void expire() {
        this.expired = true;
    }

    /**
     * Returns the edge count represented by the active frames.
     *
     * @return one less than the active frame count
     * @throws IllegalStateException if the owning visitor walk has returned
     */
    @Override
    public int depth() {
        this.requireActive();
        return this.frames.depth() - 1;
    }

    /**
     * Returns the node in the deepest active frame.
     *
     * @return the current node
     * @throws IllegalStateException if the owning visitor walk has returned
     */
    @NotNull
    @Override
    public N node() {
        this.requireActive();
        return this.frames.node(this.frames.depth() - 1);
    }

    /**
     * Returns the next shallower frame's node when present.
     *
     * @return the current parent, or {@code null} at the root
     * @throws IllegalStateException if the owning visitor walk has returned
     */
    @Nullable
    @Override
    public N parent() {
        this.requireActive();
        return this.frames.depth() == 1 ? null : this.frames.node(this.frames.depth() - 2);
    }

    /**
     * Selects an active frame relative to the deepest one.
     *
     * @param levelsUp the number of levels to move toward the root
     * @return the selected ancestor
     * @throws IllegalArgumentException if {@code levelsUp} is outside the active path
     * @throws IllegalStateException if the owning visitor walk has returned
     */
    @NotNull
    @Override
    public N ancestor(final int levelsUp) {
        this.requireActive();
        final int depth = this.frames.depth() - 1;
        if (levelsUp < 0 || levelsUp > depth) {
            throw new IllegalArgumentException("levelsUp " + levelsUp + " is outside 0.." + depth);
        }
        return this.frames.node(depth - levelsUp);
    }

    /**
     * Derives the current child index from the parent frame cursor.
     *
     * @return {@code -1} at the root, otherwise the current child index
     * @throws IllegalStateException if the owning visitor walk has returned
     */
    @Override
    public int indexInParent() {
        this.requireActive();
        return this.frames.depth() == 1 ? -1 : this.frames.cursor(this.frames.depth() - 2) - 1;
    }

    /**
     * Returns the node in frame zero.
     *
     * @return the path root
     * @throws IllegalStateException if the owning visitor walk has returned
     */
    @NotNull
    @Override
    public N root() {
        this.requireActive();
        return this.frames.node(0);
    }

    /**
     * Copies active frame nodes into an immutable snapshot.
     *
     * @return a fresh root-to-current snapshot
     * @throws IllegalStateException if the owning visitor walk has returned
     */
    @NotNull
    @Unmodifiable
    @Override
    public List<N> toList() {
        this.requireActive();
        final List<N> result = new ArrayList<>(this.frames.depth());
        for (int level = 0; level < this.frames.depth(); level++) {
            result.add(this.frames.node(level));
        }
        return List.copyOf(result);
    }

    /**
     * Rejects access after a callback-scoped path has expired.
     *
     * @throws IllegalStateException if the owning visitor walk has returned
     */
    private void requireActive() {
        if (this.expired) {
            throw new IllegalStateException("the walk path is valid only during the visitor callback");
        }
    }
}
