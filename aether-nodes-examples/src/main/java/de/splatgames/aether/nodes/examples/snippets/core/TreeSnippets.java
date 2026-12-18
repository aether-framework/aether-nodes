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

package de.splatgames.aether.nodes.examples.snippets.core;

import de.splatgames.aether.nodes.control.CancelledException;
import de.splatgames.aether.nodes.control.CancellationSource;
import de.splatgames.aether.nodes.tree.NodeMap;
import de.splatgames.aether.nodes.tree.ParentMap;
import de.splatgames.aether.nodes.tree.Traversal;
import de.splatgames.aether.nodes.tree.TreeCursor;
import de.splatgames.aether.nodes.tree.TreeShape;
import de.splatgames.aether.nodes.tree.WalkControl;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Unmodifiable;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/**
 * Supplies complete tree traversal examples included from public API JavaDoc.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class TreeSnippets {

    /**
     * Prevents construction of the snippet container.
     */
    private TreeSnippets() {
    }

    /**
     * Folds file sizes through a shape supplied as a record method reference.
     *
     * @return {@code 500}
     */
    public static long treeShapeFold() {
        final Entry root = root();
        // @formatter:off
        // @start region="treeShapeFold"
        final Traversal<Entry> traversal = Traversal.over(Entry::children);
        final long total = traversal.fold(root, (entry, childTotals) -> {
            long sum = entry.size();
            for (final long childTotal : childTotals) {
                sum += childTotal;
            }
            return sum;
        });
        return total;
        // @end
        // @formatter:on
    }

    /**
     * Skips the documentation subtree while retaining its directory entry.
     *
     * @return {@code ["", "src", "Main.java", "Util.java", "docs"]}
     */
    @NotNull
    public static @Unmodifiable List<String> walkWithControl() {
        final Entry root = root();
        final Traversal<Entry> traversal = Traversal.over(Entry::children);
        // @formatter:off
        // @start region="walkWithControl"
        final List<String> names = new ArrayList<>();
        traversal.walk(root, (entry, path) -> {
            names.add(entry.name());
            return entry.name().equals("docs") ? WalkControl.SKIP_CHILDREN : WalkControl.CONTINUE;
        });
        return List.copyOf(names);
        // @end
        // @formatter:on
    }

    /**
     * Captures the depth of every non-root entry in a frozen identity side table.
     *
     * @return five entries in descendant preorder
     */
    @NotNull
    public static NodeMap<Entry, Integer> nodeSideTable() {
        final Entry root = root();
        final Traversal<Entry> traversal = Traversal.over(Entry::children);
        // @formatter:off
        // @start region="nodeSideTable"
        final NodeMap<Entry, Integer> depths = NodeMap.create();
        traversal.walk(root, (entry, path) -> {
            if (path.depth() > 0) {
                depths.put(entry, path.depth());
            }
            return WalkControl.CONTINUE;
        });
        return depths.freeze();
        // @end
        // @formatter:on
    }

    /**
     * Resolves the strict ancestor names of the guide file.
     *
     * @return {@code ["docs", ""]}
     */
    @NotNull
    public static @Unmodifiable List<String> ancestorChain() {
        final Entry root = root();
        final Entry guide = root.children().get(1).children().getFirst();
        final Traversal<Entry> traversal = Traversal.over(Entry::children);
        // @formatter:off
        // @start region="ancestorChain"
        final ParentMap<Entry> parents = traversal.parents(root);
        final List<String> names = new ArrayList<>();
        for (final Entry ancestor : parents.ancestors(guide)) {
            names.add(ancestor.name());
        }
        return List.copyOf(names);
        // @end
        // @formatter:on
    }

    /**
     * Navigates between the root directories and back to the root.
     *
     * @return {@code ["", "src", "docs"]}
     */
    @NotNull
    public static @Unmodifiable List<String> cursorNavigation() {
        final Entry root = root();
        final Traversal<Entry> traversal = Traversal.over(Entry::children);
        // @formatter:off
        // @start region="cursorNavigation"
        final TreeCursor<Entry> cursor = traversal.cursor(root);
        final List<String> visited = new ArrayList<>();
        visited.add(cursor.current().name());
        cursor.moveToFirstChild();
        visited.add(cursor.current().name());
        cursor.moveToNextSibling();
        visited.add(cursor.current().name());
        cursor.moveToParent();
        cursor.reset();
        return List.copyOf(visited);
        // @end
        // @formatter:on
    }

    /**
     * Counts values yielded before the first bounded poll observes cancellation.
     *
     * @return {@code 1023}
     */
    public static int cancellableTraversal() {
        // @formatter:off
        // @start region="cancellableTraversal"
        try (CancellationSource source = CancellationSource.create()) {
            source.cancel();
            final TreeShape<Integer> chain = value -> value < 2_000 ? List.of(value + 1) : List.of();
            final Traversal<Integer> cancellable = Traversal.over(chain).withCancellation(source.token());
            int seen = 0;
            try {
                for (final int ignored : cancellable.preorder(0)) {
                    seen++;
                }
            } catch (final CancelledException ignored) {
                return seen;
            }
            return seen;
        }
        // @end
        // @formatter:on
    }

    /**
     * Builds the immutable directory fixture shared by all examples.
     *
     * @return the root with source and documentation subtrees
     */
    @NotNull
    private static Entry root() {
        final Entry main = new Entry("Main.java", 120L, List.of());
        final Entry util = new Entry("Util.java", 80L, List.of());
        final Entry guide = new Entry("guide.md", 300L, List.of());
        final Entry source = new Entry("src", 0L, List.of(main, util));
        final Entry docs = new Entry("docs", 0L, List.of(guide));
        return new Entry("", 0L, List.of(source, docs));
    }

    /**
     * Represents one immutable directory or file entry.
     *
     * @param name the entry name, with an empty string for the root
     * @param size the file size, or zero for a directory
     * @param children child entries in document order
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public record Entry(@NotNull String name, long size, @NotNull List<Entry> children) {

        /**
         * Validates and snapshots the entry components.
         *
         * @throws NullPointerException if {@code name}, {@code children} or a child is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        public Entry {
            Objects.requireNonNull(name, "name");
            children = List.copyOf(Objects.requireNonNull(children, "children"));
        }
    }
}
