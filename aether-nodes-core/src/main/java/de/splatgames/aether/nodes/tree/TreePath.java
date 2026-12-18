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

import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Range;
import org.jetbrains.annotations.Unmodifiable;

import java.util.List;

/**
 * Describes a live root-to-node path during a visitor walk or cursor navigation.
 *
 * <h2>Usage</h2>
 * <!-- @formatter:off -->
 * {@snippet lang=java id=ancestorChain :
 * final ParentMap<Entry> parents = traversal.parents(root);
 * final List<String> names = new ArrayList<>();
 * for (final Entry ancestor : parents.ancestors(guide)) {
 *     names.add(ancestor.name());
 * }
 * return List.copyOf(names);
 * }
 * <!-- @formatter:on -->
 *
 * <h2>Lifetime</h2>
 * A visitor receives the same live path object for the whole walk. It reflects only the current callback and every
 * method throws {@link IllegalStateException} after the walk returns. Code that keeps a position uses {@link #toList()}
 * during the callback. A cursor path remains valid while its cursor is in use and changes as the cursor moves.
 *
 * <p>Paths are confined to the thread running their walk or cursor and are not thread-safe.
 *
 * @param <N> the node type
 * @author Erik Pförtner
 * @since 0.1.0
 * @see TreeVisitor
 * @see TreeCursor#path()
 */
@ApiStatus.NonExtendable
public interface TreePath<N> {

    /**
     * Returns the number of edges from the root to the current node.
     *
     * @return zero at the root, otherwise the current path depth
     * @throws IllegalStateException if a visitor walk that supplied the path has returned
     */
    @Range(from = 0, to = Integer.MAX_VALUE)
    int depth();

    /**
     * Returns the current node.
     *
     * @return the last element of the path
     * @throws IllegalStateException if a visitor walk that supplied the path has returned
     */
    @NotNull
    N node();

    /**
     * Returns the current node's parent, when one exists.
     *
     * @return the parent, or {@code null} at the root
     * @throws IllegalStateException if a visitor walk that supplied the path has returned
     */
    @Nullable
    N parent();

    /**
     * Returns an ancestor a fixed number of levels above the current node.
     *
     * <p>Zero returns {@link #node()}, and {@link #depth()} returns {@link #root()}.
     *
     * @param levelsUp the number of parent links to follow
     * @return the selected node on the current path
     * @throws IllegalArgumentException if {@code levelsUp} is negative or greater than {@link #depth()}
     * @throws IllegalStateException if a visitor walk that supplied the path has returned
     */
    @NotNull
    N ancestor(@Range(from = 0, to = Integer.MAX_VALUE) final int levelsUp);

    /**
     * Returns the current node's zero-based child index in its parent.
     *
     * @return {@code -1} at the root, otherwise the index in the parent's child list
     * @throws IllegalStateException if a visitor walk that supplied the path has returned
     */
    int indexInParent();

    /**
     * Returns the first node of the path.
     *
     * @return the traversal or cursor root
     * @throws IllegalStateException if a visitor walk that supplied the path has returned
     */
    @NotNull
    N root();

    /**
     * Copies the path from root to current node.
     *
     * @return a fresh unmodifiable list with {@link #depth()} plus one elements
     * @throws IllegalStateException if a visitor walk that supplied the path has returned
     */
    @NotNull
    @Unmodifiable
    List<N> toList();
}
