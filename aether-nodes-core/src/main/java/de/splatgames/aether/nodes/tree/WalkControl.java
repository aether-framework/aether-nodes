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

/**
 * Selects how a visitor walk proceeds after entering one node.
 *
 * <h2>Usage</h2>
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
 * <p>The constant set may grow in a compatible release. Switches outside the framework use a {@code default} branch so
 * that a later control value receives explicit handling.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see TreeVisitor
 * @see Traversal#walk(Object, TreeVisitor)
 */
public enum WalkControl {

    /**
     * Visits the entered node's children before leaving it.
     */
    CONTINUE,

    /**
     * Leaves the entered node without consulting its children.
     */
    SKIP_CHILDREN,

    /**
     * Ends the walk without leaving the current node or any ancestor.
     */
    STOP
}
