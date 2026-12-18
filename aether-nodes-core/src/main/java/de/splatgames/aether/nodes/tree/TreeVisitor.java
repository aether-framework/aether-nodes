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

/**
 * Receives preorder entry and postorder departure callbacks from {@link Traversal#walk(Object, TreeVisitor)}.
 *
 * <h2>Usage</h2>
 * Entry selects whether the walk visits children, skips them or stops. Departure still runs after
 * {@link WalkControl#SKIP_CHILDREN}, but never runs for a node or ancestor after {@link WalkControl#STOP}. The path is
 * a live callback-scoped view; a visitor that retains a position copies it with {@link TreePath#toList()}.
 *
 * <!-- @formatter:off -->
 * {@snippet lang=java id=walkWithControl :
 * final List<String> names = new ArrayList<>();
 * traversal.walk(root, (entry, path) -> {
 *     names.add(entry.name());
 *     return entry.name().equals("docs") ? WalkControl.SKIP_CHILDREN : WalkControl.CONTINUE;
 * });
 * return List.copyOf(names);
 * }
 * <!-- @formatter:on -->
 *
 * <p>Exceptions from either callback propagate unchanged. Visitor instances and their paths are confined to the thread
 * running the walk. Future callback operations are added only as default methods.
 *
 * @param <N> the node type
 * @author Erik Pförtner
 * @since 0.1.0
 * @see WalkControl
 * @see TreePath
 */
@ApiStatus.OverrideOnly
public interface TreeVisitor<N> {

    /**
     * Handles a node before any of its children.
     *
     * @param node the entered node
     * @param path the live path ending at {@code node}
     * @return the non-null instruction controlling the remainder of the walk
     * @throws NullPointerException if {@code node} or {@code path} is {@code null}
     */
    @NotNull
    WalkControl enter(@NotNull final N node, @NotNull final TreePath<N> path);

    /**
     * Handles a node after all selected children have been left.
     *
     * @param node the node being left
     * @param path the live path ending at {@code node}
     * @throws NullPointerException if {@code node} or {@code path} is {@code null}
     */
    default void leave(@NotNull final N node, @NotNull final TreePath<N> path) {
    }
}
