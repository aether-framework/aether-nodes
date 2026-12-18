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

import de.splatgames.aether.nodes.tree.Attribute;
import de.splatgames.aether.nodes.tree.AttributeCycleException;
import de.splatgames.aether.nodes.tree.ParentMap;
import de.splatgames.aether.nodes.tree.Traversal;
import de.splatgames.aether.nodes.examples.snippets.core.TreeSnippets.Entry;
import org.jetbrains.annotations.NotNull;

import java.util.List;
import java.util.Map;

/**
 * Supplies complete memoized-attribute examples included from public API JavaDoc.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class AttributeSnippets {

    /**
     * Prevents construction of the snippet container.
     */
    private AttributeSnippets() {
    }

    /**
     * Primes and reads a synthesized total-size attribute.
     *
     * @return {@code 500}
     */
    public static long attributeMemoize() {
        final TreeSnippets.Entry root = root();
        // @formatter:off
        // @start region="attributeMemoize"
        @SuppressWarnings({"rawtypes", "unchecked"})
        final Attribute<Entry, Long>[] holder = new Attribute[1];
        final Attribute<Entry, Long> totalSize = Attribute.of("totalSize", entry -> {
            long size = entry.size();
            for (final Entry child : entry.children()) {
                size += holder[0].get(child);
            }
            return size;
        });
        holder[0] = totalSize;
        totalSize.computeBottomUp(root, Entry::children);
        return totalSize.get(root);
        // @end
        // @formatter:on
    }

    /**
     * Propagates a qualified path from the directory root.
     *
     * @return {@code "/docs/guide.md"}
     */
    @NotNull
    public static String attributeInherited() {
        final TreeSnippets.Entry root = root();
        final TreeSnippets.Entry guide = root.children().get(1).children().getFirst();
        // @formatter:off
        // @start region="attributeInherited"
        final Traversal<Entry> traversal = Traversal.over(Entry::children);
        final ParentMap<Entry> parents = traversal.parents(root);
        final Attribute<Entry, String> path = Attribute.inherited(
                "path", parents::parent, Entry::name,
                (parentPath, child) -> parentPath + "/" + child.name());
        return path.get(guide);
        // @end
        // @formatter:on
    }

    /**
     * Computes the maximum seed over a three-node ring.
     *
     * @return {@code 5}
     */
    public static int attributeCircular() {
        // @formatter:off
        // @start region="attributeCircular"
        final Map<String, String> next = Map.of("A", "B", "B", "C", "C", "A");
        final Map<String, Integer> seed = Map.of("A", 1, "B", 5, "C", 3);
        final Attribute<String, Integer> maximum = Attribute.circular(
                "maximum", 0,
                (self, node) -> Math.max(seed.get(node), self.get(next.get(node))));
        return maximum.get("A");
        // @end
        // @formatter:on
    }

    /**
     * Converts a self-dependency into its stable diagnostic code.
     *
     * @return {@code "AN0310"}
     * @throws IllegalStateException if the expected cycle is not detected
     */
    @NotNull
    public static String attributeCycleReport() {
        // @formatter:off
        // @start region="attributeCycleReport"
        final Object node = new Object();
        @SuppressWarnings({"rawtypes", "unchecked"})
        final Attribute<Object, Integer>[] holder = new Attribute[1];
        holder[0] = Attribute.of("depth", current -> holder[0].get(current));
        try {
            holder[0].get(node);
        } catch (final AttributeCycleException exception) {
            return exception.toDiagnostic().code().id();
        }
        throw new IllegalStateException("the cycle was not detected");
        // @end
        // @formatter:on
    }

    /**
     * Builds the immutable directory fixture shared by attribute examples.
     *
     * @return the root with source and documentation subtrees
     */
    @NotNull
    private static TreeSnippets.Entry root() {
        final TreeSnippets.Entry main = new TreeSnippets.Entry("Main.java", 120L, List.of());
        final TreeSnippets.Entry util = new TreeSnippets.Entry("Util.java", 80L, List.of());
        final TreeSnippets.Entry guide = new TreeSnippets.Entry("guide.md", 300L, List.of());
        final TreeSnippets.Entry source = new TreeSnippets.Entry("src", 0L, List.of(main, util));
        final TreeSnippets.Entry docs = new TreeSnippets.Entry("docs", 0L, List.of(guide));
        return new TreeSnippets.Entry("", 0L, List.of(source, docs));
    }

}
