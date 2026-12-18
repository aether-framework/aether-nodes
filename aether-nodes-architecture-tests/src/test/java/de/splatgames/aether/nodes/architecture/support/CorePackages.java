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

package de.splatgames.aether.nodes.architecture.support;

import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/**
 * Defines the direct package dependency graph inside the core module.
 *
 * <p>An {@code internal} package and its descendants belong to the nearest public package node. Other subpackages do
 * not acquire ownership implicitly. Returned graph data is immutable and thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class CorePackages {

    /**
     * Core package nodes in stable architectural order.
     */
    private static final List<String> NODES = List.of(
            name(""),
            name("source"),
            name("source.resource"),
            name("control"),
            name("diagnostic"),
            name("diagnostic.render"),
            name("kind"),
            name("lex"),
            name("lex.literal"),
            name("parse"),
            name("syntax"),
            name("tree"),
            name("pipeline"));

    /**
     * Allowed direct targets for each node.
     */
    private static final Map<String, Set<String>> TARGETS = createTargets();

    /**
     * Prevents utility-class instantiation.
     *
     * @throws AssertionError always
     */
    private CorePackages() {
        throw new AssertionError("no instances");
    }

    /**
     * Returns core package nodes in stable order.
     *
     * @return immutable complete node list
     */
    @NotNull
    public static @Unmodifiable List<String> nodes() {
        return NODES;
    }

    /**
     * Finds the package node owning a package or any of its descendants.
     *
     * <p>A node owns every package below it, so an area may divide itself into as many packages as its types
     * call for; the graph stays a statement about the areas rather than about every package inside one. The
     * longest node wins, which is why a package that is itself a node keeps its own edges. The root package is
     * the exception: it owns only itself and its internal descendants, so a package that belongs to no area is
     * still reported rather than silently absorbed.
     *
     * @param packageName package to classify
     * @return nearest package node, or {@code null} when the package is not mapped
     * @throws NullPointerException if {@code packageName} is {@code null}
     */
    @Nullable
    @Contract(pure = true)
    public static String nodeOf(@NotNull final String packageName) {
        Objects.requireNonNull(packageName, "packageName");
        String best = null;
        for (final String node : NODES) {
            final boolean root = node.equals(ModuleMap.NODES_PACKAGE);
            final boolean owns = packageName.equals(node)
                    || (root
                    ? packageName.equals(node + ".internal") || packageName.startsWith(node + ".internal.")
                    : packageName.startsWith(node + "."));
            if (owns && (best == null || node.length() > best.length())) {
                best = node;
            }
        }
        return best;
    }

    /**
     * Returns direct cross-node targets allowed for a package node.
     *
     * <p>The node itself is intentionally absent; callers permit same-node references separately.
     *
     * @param node exact core package node
     * @return immutable set of direct allowed targets
     * @throws NullPointerException if {@code node} is {@code null}
     * @throws IllegalArgumentException if {@code node} is not in the graph
     */
    @NotNull
    public static @Unmodifiable Set<String> allowedTargets(@NotNull final String node) {
        Objects.requireNonNull(node, "node");
        final Set<String> targets = TARGETS.get(node);
        if (targets == null) {
            throw new IllegalArgumentException("not a core package node: " + node);
        }
        return targets;
    }

    /**
     * Qualifies a core-relative package suffix.
     *
     * @param suffix relative package, empty for the root
     * @return fully qualified package name
     */
    @NotNull
    private static String name(@NotNull final String suffix) {
        return suffix.isEmpty() ? ModuleMap.NODES_PACKAGE : ModuleMap.NODES_PACKAGE + "." + suffix;
    }

    /**
     * Builds the immutable direct-edge map.
     *
     * @return complete direct-edge map
     */
    @NotNull
    private static Map<String, Set<String>> createTargets() {
        final Map<String, Set<String>> result = new LinkedHashMap<>();
        result.put(name("source"), Set.of());
        result.put(name("kind"), Set.of());
        result.put(name("lex.literal"), Set.of());
        result.put(name("diagnostic"), targets("source"));
        result.put(name("diagnostic.render"), targets("diagnostic", "source"));
        result.put(name("control"), targets("diagnostic"));
        result.put(name("source.resource"), targets("source", "control", "diagnostic"));
        result.put(name("lex"), targets("kind", "source", "diagnostic", "control"));
        result.put(name("parse"), targets("kind", "lex", "lex.literal", "source", "diagnostic", "control"));
        result.put(name("tree"), targets("control", "diagnostic"));
        result.put(name("syntax"), targets("tree", "kind", "source", "lex", "parse", "control", "diagnostic"));
        result.put(name("pipeline"), targets("diagnostic", "control", "source"));
        result.put(name(""), Set.copyOf(NODES.subList(1, NODES.size())));
        return Map.copyOf(result);
    }

    /**
     * Qualifies target suffixes and returns an immutable set.
     *
     * @param suffixes core-relative package suffixes
     * @return immutable fully qualified target set
     */
    @NotNull
    private static Set<String> targets(@NotNull final String... suffixes) {
        final String[] qualified = new String[suffixes.length];
        for (int index = 0; index < suffixes.length; index++) {
            qualified[index] = name(suffixes[index]);
        }
        return Set.of(qualified);
    }
}
