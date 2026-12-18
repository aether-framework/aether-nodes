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
import org.jetbrains.annotations.Debug;
import org.jetbrains.annotations.NotNull;

import java.util.List;
import java.util.Objects;

/**
 * Navigates one tree through a mutable root-to-current zipper.
 *
 * <h2>Navigation</h2>
 * An impossible move returns {@code false} and leaves the current node and entire path unchanged. Child moves consult
 * the shape once; sibling and parent moves use retained frames in constant time. {@link #reset()} returns to the
 * original root and permits navigation to begin again.
 *
 * <!-- @formatter:off -->
 * {@snippet lang=java id=cursorNavigation :
 * final TreeCursor<Entry> cursor = traversal.cursor(root);
 * final List<String> visited = new ArrayList<>();
 * visited.add(cursor.current().name());
 * cursor.moveToFirstChild();
 * visited.add(cursor.current().name());
 * cursor.moveToNextSibling();
 * visited.add(cursor.current().name());
 * cursor.moveToParent();
 * cursor.reset();
 * return List.copyOf(visited);
 * }
 * <!-- @formatter:on -->
 *
 * <h2>Lifetime and thread safety</h2>
 * {@link #path()} always returns the same live object, which reflects the cursor's current position and never expires.
 * A cursor and its path are confined to one thread and are not thread-safe. Individual moves are bounded by at most
 * one child-list lookup and therefore do not poll traversal cancellation. Equality and hashing remain object identity
 * operations; the bounded string form never converts a node.
 *
 * @param <N> the node type
 * @author Erik Pförtner
 * @since 0.1.0
 * @see Traversal#cursor(Object)
 * @see TreePath
 */
@Debug.Renderer(text = "toString()")
public final class TreeCursor<N> {

    /**
     * Supplies children for downward movement.
     */
    @NotNull
    private final TreeShape<N> shape;

    /**
     * Retains the root used by {@link #reset()}.
     */
    @NotNull
    private final N root;

    /**
     * Stores the current zipper frames.
     */
    @NotNull
    private final WalkFrames<N> frames;

    /**
     * Exposes {@link #frames} as one stable path object.
     */
    @NotNull
    private final FramePath<N> path;

    /**
     * Creates a cursor positioned at a non-null root without consulting the shape.
     *
     * @param shape the stable child provider
     * @param root the initial and reset node
     * @throws NullPointerException if {@code shape} or {@code root} is {@code null}
     */
    TreeCursor(@NotNull final TreeShape<N> shape, @NotNull final N root) {
        this.shape = Objects.requireNonNull(shape, "shape");
        this.root = Objects.requireNonNull(root, "root");
        this.frames = new WalkFrames<>();
        this.frames.push(root, List.of());
        this.path = new FramePath<>(this.frames);
    }

    /**
     * Returns the current node.
     *
     * @return the deepest node in the live path
     */
    @NotNull
    public N current() {
        return this.frames.node(this.frames.depth() - 1);
    }

    /**
     * Returns the stable live cursor path.
     *
     * @return the same path instance for the cursor's lifetime
     */
    @NotNull
    public TreePath<N> path() {
        return this.path;
    }

    /**
     * Moves to the current node's first child.
     *
     * @return {@code true} after a move, or {@code false} at a leaf
     * @throws NullPointerException if the shape violates its non-null child-list contract
     */
    public boolean moveToFirstChild() {
        final N parent = this.current();
        final List<? extends N> children = Traversal.checkedChildren(this.shape, parent);
        if (children.isEmpty()) {
            return false;
        }
        final N child = Traversal.checkedChild(this.shape, parent, children, 0);
        this.replaceTopChildren(parent, children, 1);
        this.frames.push(child, List.of());
        return true;
    }

    /**
     * Moves to the current node's last child.
     *
     * @return {@code true} after a move, or {@code false} at a leaf
     * @throws NullPointerException if the shape violates its non-null child-list contract
     */
    public boolean moveToLastChild() {
        final N parent = this.current();
        final List<? extends N> children = Traversal.checkedChildren(this.shape, parent);
        if (children.isEmpty()) {
            return false;
        }
        final int index = children.size() - 1;
        final N child = Traversal.checkedChild(this.shape, parent, children, index);
        this.replaceTopChildren(parent, children, children.size());
        this.frames.push(child, List.of());
        return true;
    }

    /**
     * Moves to the next child in the retained parent frame.
     *
     * @return {@code true} after a move, or {@code false} at the root or last sibling
     * @throws NullPointerException if the retained child list contains null at the selected index
     */
    public boolean moveToNextSibling() {
        if (this.frames.depth() == 1) {
            return false;
        }
        final int parentLevel = this.frames.depth() - 2;
        final List<? extends N> siblings = this.frames.children(parentLevel);
        final int index = this.frames.cursor(parentLevel);
        if (index >= siblings.size()) {
            return false;
        }
        final N parent = this.frames.node(parentLevel);
        final N sibling = Traversal.checkedChild(this.shape, parent, siblings, index);
        this.frames.pop();
        this.frames.advance(parentLevel);
        this.frames.push(sibling, List.of());
        return true;
    }

    /**
     * Moves to the previous child in the retained parent frame.
     *
     * @return {@code true} after a move, or {@code false} at the root or first sibling
     * @throws NullPointerException if the retained child list contains null at the selected index
     */
    public boolean moveToPreviousSibling() {
        if (this.frames.depth() == 1) {
            return false;
        }
        final int parentLevel = this.frames.depth() - 2;
        final int currentIndex = this.frames.cursor(parentLevel) - 1;
        if (currentIndex == 0) {
            return false;
        }
        final int previousIndex = currentIndex - 1;
        final List<? extends N> siblings = this.frames.children(parentLevel);
        final N parent = this.frames.node(parentLevel);
        final N sibling = Traversal.checkedChild(this.shape, parent, siblings, previousIndex);
        this.frames.pop();
        this.frames.setCursor(parentLevel, currentIndex);
        this.frames.push(sibling, List.of());
        return true;
    }

    /**
     * Moves to the current node's parent.
     *
     * @return {@code true} after a move, or {@code false} at the root
     */
    public boolean moveToParent() {
        if (this.frames.depth() == 1) {
            return false;
        }
        this.frames.pop();
        return true;
    }

    /**
     * Returns to the root from which the cursor was created.
     */
    public void reset() {
        this.frames.clear();
        this.frames.push(this.root, List.of());
    }

    /**
     * Returns a bounded summary without converting the current node.
     *
     * @return the current depth and fully qualified node class name
     */
    @NotNull
    @Override
    public String toString() {
        return "TreeCursor[depth=" + this.path.depth() + ", node="
                + this.current().getClass().getName() + "]";
    }

    /**
     * Replaces the top placeholder or stale child list while preserving ancestor cursor state.
     *
     * @param node the unchanged current node
     * @param children the freshly consulted child list
     * @param cursor the next-child cursor that represents the selected child
     */
    private void replaceTopChildren(@NotNull final N node,
            @NotNull final List<? extends N> children,
            final int cursor) {
        this.frames.pop();
        this.frames.push(node, children);
        this.frames.setCursor(this.frames.depth() - 1, cursor);
    }
}
