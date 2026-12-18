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

package de.splatgames.aether.nodes.kit.config;

import de.splatgames.aether.nodes.kit.config.internal.ResolvedConfigAccess;
import de.splatgames.aether.nodes.kit.config.value.BooleanValue;
import de.splatgames.aether.nodes.kit.config.value.ConfigValue;
import de.splatgames.aether.nodes.kit.config.value.IntegerValue;
import de.splatgames.aether.nodes.kit.config.value.StringValue;
import de.splatgames.aether.nodes.kit.config.value.TableValue;
import de.splatgames.aether.nodes.source.Span;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.Debug;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Range;
import org.jetbrains.annotations.Unmodifiable;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.Deque;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.function.Predicate;

/**
 * Provides immutable lookup and table views over resolved configuration leaves.
 *
 * <p>Every lookup path is normalized with {@link #normalizer()} before it is matched. Entries retain the
 * first-definition
 * order in which leaf paths appeared during flattening. Empty surviving table markers do not appear as entries but are
 * preserved by {@link #table(ConfigPath)}.
 *
 * <p>{@link #entriesUnder(ConfigPath)} performs a segment-aware prefix query and restores first-definition order.
 * {@link #table(ConfigPath)} reconstructs nested tables iteratively. When malformed input leaves both a value and
 * descendants at one node, the descendants form the table and take precedence in that view.
 *
 * <p>Resolved configurations are immutable and thread-safe. Exact lookup is constant-time. A prefix query costs
 * {@code O(log n + k log k)} for {@code k} matches, and table reconstruction visits only the requested subtree in
 * {@code O(k * depth)} time.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see ConfigResolution
 * @see ResolvedEntry
 */
@Debug.Renderer(text = "toString()", childrenArray = "entries().toArray()")
public final class ResolvedConfig {

    /**
     * Shared empty exact configuration.
     */
    @NotNull
    private static final ResolvedConfig EMPTY = new ResolvedConfig(
            KeyNormalizer.exact(), List.of(), List.of(), Map.of(), Map.of());

    static {
        ResolvedConfigAccess.install(new ResolvedConfigAccess.Accessor() {
            /**
             * Reads the package-private marker list.
             *
             * @param config the resolved configuration
             * @return the immutable marker list
             */
            @NotNull
            @Override
            public List<Definition> markers(@NotNull final ResolvedConfig config) {
                return config.markers();
            }

            /**
             * Delegates path retention inside the owning package.
             *
             * @param config the resolved configuration
             * @param keep the path predicate
             * @return a new immutable configuration
             */
            @NotNull
            @Override
            public ResolvedConfig retain(@NotNull final ResolvedConfig config,
                    @NotNull final Predicate<? super ConfigPath> keep
            ) {
                return config.retain(keep);
            }
        });
    }

    /**
     * Normalizer used by all public lookup operations.
     */
    @NotNull
    private final KeyNormalizer normalizer;

    /**
     * Leaves in first-definition order.
     */
    @NotNull
    private final List<ResolvedEntry> entries;

    /**
     * Surviving table markers in flattening order.
     */
    @NotNull
    private final List<Definition> markers;

    /**
     * Greatest clears for fully removed candidate paths.
     */
    @NotNull
    private final Map<ConfigPath, Definition> cleared;

    /**
     * Constant-time exact leaf index.
     */
    @NotNull
    private final Map<ConfigPath, ResolvedEntry> entriesByPath;

    /**
     * Entry positions in first-definition order.
     */
    @NotNull
    private final Map<ConfigPath, Integer> entryOrders;

    /**
     * Entries sorted by segment-wise path ordering for prefix lookup.
     */
    @NotNull
    private final List<ResolvedEntry> sortedEntries;

    /**
     * Prefix index for reconstructing tables without scanning unrelated paths.
     */
    @NotNull
    private final TableIndexNode tableIndex;

    /**
     * Copies one complete engine result and builds immutable lookup indexes.
     *
     * @param normalizer the configuration's key normalizer
     * @param entries leaves in first-definition order
     * @param markers surviving table markers in flattening order
     * @param cleared greatest clears for fully removed leaves
     * @param appearances first surviving flat-record index for each path
     * @throws NullPointerException if a required argument, collection key, value, or element is {@code null}
     * @throws IllegalArgumentException if two entries have the same normalized path
     */
    ResolvedConfig(@NotNull final KeyNormalizer normalizer,
            @NotNull final List<ResolvedEntry> entries,
            @NotNull final List<Definition> markers,
            @NotNull final Map<ConfigPath, Definition> cleared,
            @NotNull final Map<ConfigPath, Long> appearances
    ) {
        this.normalizer = Objects.requireNonNull(normalizer, "normalizer");
        this.entries = copyEntries(entries);
        this.markers = copyDefinitions(markers, "markers");
        this.cleared = copyCleared(cleared);
        final Map<ConfigPath, ResolvedEntry> byPath = new HashMap<>();
        final Map<ConfigPath, Integer> orders = new HashMap<>();
        for (int index = 0; index < this.entries.size(); index++) {
            final ResolvedEntry entry = this.entries.get(index);
            if (byPath.put(entry.path(), entry) != null) {
                throw new IllegalArgumentException("duplicate resolved path " + entry.path());
            }
            orders.put(entry.path(), index);
        }
        this.entriesByPath = Map.copyOf(byPath);
        this.entryOrders = Map.copyOf(orders);
        final List<ResolvedEntry> sorted = new ArrayList<>(this.entries);
        sorted.sort(Comparator.comparing(ResolvedEntry::path));
        this.sortedEntries = List.copyOf(sorted);
        this.tableIndex = buildTableIndex(appearances, this.entries, this.markers);
    }

    /**
     * Returns the shared empty configuration using exact key identity.
     *
     * @return the immutable empty instance
     */
    @Contract(pure = true)
    @NotNull
    public static ResolvedConfig empty() {
        return EMPTY;
    }

    /**
     * Finds a resolved leaf after normalizing the supplied path.
     *
     * @param path the spelled lookup path
     * @return the matching entry, or {@code null} when absent
     * @throws NullPointerException if {@code path} is {@code null}
     * @throws IllegalStateException if the normalizer returns an invalid segment
     */
    @Contract(pure = true)
    @Nullable
    public ResolvedEntry find(@NotNull final ConfigPath path) {
        final ConfigPath normalized = this.normalizer.normalizePath(Objects.requireNonNull(path, "path"));
        return this.entriesByPath.get(normalized);
    }

    /**
     * Finds a resolved value after normalizing the supplied path.
     *
     * @param path the spelled lookup path
     * @return the matching value, or {@code null} when absent
     * @throws NullPointerException if {@code path} is {@code null}
     * @throws IllegalStateException if the normalizer returns an invalid segment
     */
    @Contract(pure = true)
    @Nullable
    public ConfigValue value(@NotNull final ConfigPath path) {
        final ResolvedEntry entry = this.find(path);
        return entry == null ? null : entry.value();
    }

    /**
     * Finds a string leaf by spelled segments.
     *
     * @param path one or more non-empty path segments
     * @return the string payload, or {@code null} when absent or of another type
     * @throws NullPointerException if {@code path} or a segment is {@code null}
     * @throws IllegalArgumentException if no segments are supplied or one is empty
     * @throws IllegalStateException if the normalizer returns an invalid segment
     */
    @Contract(pure = true)
    @Nullable
    public String string(@NotNull final String... path) {
        final ConfigValue value = this.value(ConfigPath.of(path));
        return value instanceof final StringValue stringValue ? stringValue.value() : null;
    }

    /**
     * Finds an integer leaf by spelled segments.
     *
     * @param path one or more non-empty path segments
     * @return the boxed integer payload, or {@code null} when absent or of another type
     * @throws NullPointerException if {@code path} or a segment is {@code null}
     * @throws IllegalArgumentException if no segments are supplied or one is empty
     * @throws IllegalStateException if the normalizer returns an invalid segment
     */
    @Contract(pure = true)
    @Nullable
    public Long integer(@NotNull final String... path) {
        final ConfigValue value = this.value(ConfigPath.of(path));
        return value instanceof final IntegerValue integerValue ? integerValue.value() : null;
    }

    /**
     * Finds a Boolean leaf by spelled segments.
     *
     * @param path one or more non-empty path segments
     * @return the boxed Boolean payload, or {@code null} when absent or of another type
     * @throws NullPointerException if {@code path} or a segment is {@code null}
     * @throws IllegalArgumentException if no segments are supplied or one is empty
     * @throws IllegalStateException if the normalizer returns an invalid segment
     */
    @Contract(pure = true)
    @Nullable
    public Boolean bool(@NotNull final String... path) {
        final ConfigValue value = this.value(ConfigPath.of(path));
        return value instanceof final BooleanValue booleanValue ? booleanValue.value() : null;
    }

    /**
     * Returns all present leaves in first-definition order.
     *
     * @return the unmodifiable ordered entry list
     */
    @Contract(pure = true)
    @NotNull
    public @Unmodifiable List<ResolvedEntry> entries() {
        return this.entries;
    }

    /**
     * Returns surviving table markers for internal consumers that need to distinguish empty tables from absent paths.
     *
     * @return the immutable marker list in flattening order
     */
    @NotNull
    @Unmodifiable
    List<Definition> markers() {
        return this.markers;
    }

    /**
     * Retains entries, table markers, and clear records whose normalized path satisfies a predicate.
     *
     * <p>Entry and marker order is preserved. Reconstructed table child order is recalculated from the first appearance
     * among retained paths rather than from a removed descendant.
     *
     * @param keep the synchronous path predicate
     * @return a new resolved configuration using the same normalizer
     * @throws NullPointerException if {@code keep} is {@code null}
     */
    @NotNull
    ResolvedConfig retain(@NotNull final Predicate<? super ConfigPath> keep) {
        Objects.requireNonNull(keep, "keep");
        final List<ResolvedEntry> retainedEntries = new ArrayList<>();
        final List<Definition> retainedMarkers = new ArrayList<>();
        final Map<ConfigPath, Definition> retainedCleared = new LinkedHashMap<>();
        final Map<ConfigPath, Long> retainedAppearances = new LinkedHashMap<>();
        for (final ResolvedEntry entry : this.entries) {
            if (keep.test(entry.path())) {
                retainedEntries.add(entry);
                retainedAppearances.put(entry.path(), this.appearanceOf(entry.path()));
            }
        }
        for (final Definition marker : this.markers) {
            if (keep.test(marker.path())) {
                retainedMarkers.add(marker);
                retainedAppearances.putIfAbsent(marker.path(), this.appearanceOf(marker.path()));
            }
        }
        for (final Map.Entry<ConfigPath, Definition> entry : this.cleared.entrySet()) {
            if (keep.test(entry.getKey())) {
                retainedCleared.put(entry.getKey(), entry.getValue());
            }
        }
        return new ResolvedConfig(
                this.normalizer, retainedEntries, retainedMarkers, retainedCleared, retainedAppearances);
    }

    /**
     * Selects entries at or below a normalized path prefix.
     *
     * @param prefix the spelled prefix, included when it is itself a leaf
     * @return a new unmodifiable list in first-definition order
     * @throws NullPointerException if {@code prefix} is {@code null}
     * @throws IllegalStateException if the normalizer returns an invalid segment
     */
    @NotNull
    public @Unmodifiable List<ResolvedEntry> entriesUnder(@NotNull final ConfigPath prefix) {
        final ConfigPath normalized = this.normalizer.normalizePath(Objects.requireNonNull(prefix, "prefix"));
        int low = 0;
        int high = this.sortedEntries.size();
        while (low < high) {
            final int middle = low + (high - low) / 2;
            if (this.sortedEntries.get(middle).path().compareTo(normalized) < 0) {
                low = middle + 1;
            } else {
                high = middle;
            }
        }
        final List<ResolvedEntry> selected = new ArrayList<>();
        for (int index = low; index < this.sortedEntries.size(); index++) {
            final ResolvedEntry entry = this.sortedEntries.get(index);
            if (!entry.path().startsWith(normalized)) {
                break;
            }
            selected.add(entry);
        }
        selected.sort(Comparator.comparingInt(entry -> this.entryOrders.get(entry.path())));
        return List.copyOf(selected);
    }

    /**
     * Rebuilds a nested table from leaves and surviving table markers at or below a prefix.
     *
     * <p>The prefix itself is not included as an entry. Leaf entries retain their winning definition's key and value
     * sites. Intermediate tables carry no sites. A surviving marker without leaves becomes an empty table. Child keys
     * follow the first appearance of a surviving leaf or marker; cleared records do not affect that order.
     *
     * @param prefix the spelled table prefix
     * @return the reconstructed table, a direct table-valued leaf, or {@code null} when no table exists
     * @throws NullPointerException if {@code prefix} is {@code null}
     * @throws IllegalStateException if the normalizer returns an invalid segment
     */
    @Nullable
    public TableValue table(@NotNull final ConfigPath prefix) {
        return this.tableNormalized(this.normalizer.normalizePath(Objects.requireNonNull(prefix, "prefix")));
    }

    /**
     * Rebuilds a nested table below a path that was normalized by the owning configuration.
     *
     * <p>This package-private form lets resolution reuse its normalized lookup prefix without invoking a non-idempotent
     * key normalizer again.
     *
     * @param prefix the normalized table prefix
     * @return the reconstructed table, a direct table-valued leaf, or {@code null} when no table exists
     * @throws NullPointerException if {@code prefix} is {@code null}
     */
    @Nullable
    TableValue tableNormalized(@NotNull final ConfigPath prefix) {
        final ConfigPath normalized = Objects.requireNonNull(prefix, "prefix");
        final TableIndexNode indexed = findTableIndexNode(normalized);
        if (indexed == null) {
            return null;
        }
        if (!indexed.marker && indexed.children.isEmpty()) {
            return indexed.leaf != null && indexed.leaf.value() instanceof final TableValue table ? table : null;
        }
        final TableNode root = copyTableTree(indexed);
        final List<TableNode> order = new ArrayList<>();
        final Deque<TableNode> pending = new ArrayDeque<>();
        pending.push(root);
        while (!pending.isEmpty()) {
            final TableNode node = pending.pop();
            order.add(node);
            for (final TableNode child : node.children.values()) {
                pending.push(child);
            }
        }
        for (int index = order.size() - 1; index >= 0; index--) {
            final TableNode node = order.get(index);
            if (node.marker || !node.children.isEmpty()) {
                final List<TableValue.Entry> tableEntries = new ArrayList<>(node.children.size());
                for (final Map.Entry<String, TableNode> childEntry : node.children.entrySet()) {
                    final TableNode child = childEntry.getValue();
                    final boolean directLeaf = !child.marker && child.children.isEmpty() && child.leaf != null;
                    final Definition winner = directLeaf ? child.leaf.provenance().winner() : null;
                    final Span keySite = winner == null ? null : winner.keySite();
                    final Span valueSite = winner == null ? null : winner.valueSite();
                    tableEntries.add(new TableValue.Entry(
                            childEntry.getKey(), Objects.requireNonNull(child.built), keySite, valueSite));
                }
                node.built = new TableValue(tableEntries);
            } else if (node.leaf != null) {
                node.built = node.leaf.value();
            }
        }
        return (TableValue) root.built;
    }

    /**
     * Finds the greatest clear that removed every candidate of a leaf.
     *
     * @param path the spelled leaf path
     * @return the removing clear, or {@code null} when the leaf survived or never had candidates
     * @throws NullPointerException if {@code path} is {@code null}
     * @throws IllegalStateException if the normalizer returns an invalid segment
     */
    @Contract(pure = true)
    @Nullable
    public Definition clearedBy(@NotNull final ConfigPath path) {
        final ConfigPath normalized = this.normalizer.normalizePath(Objects.requireNonNull(path, "path"));
        return this.cleared.get(normalized);
    }

    /**
     * Returns the key normalizer used for lookups.
     *
     * @return the configuration's normalizer
     */
    @Contract(pure = true)
    @NotNull
    public KeyNormalizer normalizer() {
        return this.normalizer;
    }

    /**
     * Returns the number of present leaf entries.
     *
     * @return a non-negative entry count
     */
    @Contract(pure = true)
    public @Range(from = 0, to = Integer.MAX_VALUE) int size() {
        return this.entries.size();
    }

    /**
     * Compares ordered entries, surviving markers, clears, and normalizer equality.
     *
     * @param other the candidate value
     * @return {@code true} when all externally observable resolution state is equal
     */
    @Override
    @Contract(value = "null -> false", pure = true)
    public boolean equals(@Nullable final Object other) {
        return this == other || (other instanceof final ResolvedConfig config
                && this.normalizer.equals(config.normalizer)
                && this.entries.equals(config.entries)
                && this.markers.equals(config.markers)
                && this.cleared.equals(config.cleared));
    }

    /**
     * Returns a deterministic entry-order hash consistent with equality.
     *
     * @return the ordered entry-list hash
     */
    @Override
    @Contract(pure = true)
    public int hashCode() {
        return this.entries.hashCode();
    }

    /**
     * Returns a bounded entry-count summary.
     *
     * @return text such as {@code ResolvedConfig[1 entry]} or {@code ResolvedConfig[42 entries]}
     */
    @Override
    @Contract(pure = true)
    @NotNull
    public String toString() {
        return "ResolvedConfig[" + this.entries.size() + (this.entries.size() == 1 ? " entry]" : " entries]");
    }

    /**
     * Copies and validates resolved entries by iteration.
     *
     * @param entries the source entries
     * @return an unmodifiable snapshot
     * @throws NullPointerException if the list or an element is {@code null}
     */
    @NotNull
    private static List<ResolvedEntry> copyEntries(@NotNull final List<ResolvedEntry> entries) {
        Objects.requireNonNull(entries, "entries");
        final List<ResolvedEntry> copy = new ArrayList<>();
        int index = 0;
        for (final ResolvedEntry entry : entries) {
            copy.add(Objects.requireNonNull(entry, "entries contains null at index " + index));
            index++;
        }
        return List.copyOf(copy);
    }

    /**
     * Copies and validates definitions by iteration.
     *
     * @param definitions the source definitions
     * @param name the parameter name used in failures
     * @return an unmodifiable snapshot
     * @throws NullPointerException if the list or an element is {@code null}
     */
    @NotNull
    private static List<Definition> copyDefinitions(@NotNull final List<Definition> definitions,
            @NotNull final String name
    ) {
        Objects.requireNonNull(definitions, name);
        final List<Definition> copy = new ArrayList<>();
        int index = 0;
        for (final Definition definition : definitions) {
            copy.add(Objects.requireNonNull(definition, name + " contains null at index " + index));
            index++;
        }
        return List.copyOf(copy);
    }

    /**
     * Copies the clear index without depending on caller iteration after construction.
     *
     * @param cleared the source clear map
     * @return an immutable copy
     * @throws NullPointerException if the map, a key, or a value is {@code null}
     */
    @NotNull
    private static Map<ConfigPath, Definition> copyCleared(@NotNull final Map<ConfigPath, Definition> cleared) {
        Objects.requireNonNull(cleared, "cleared");
        final Map<ConfigPath, Definition> copy = new LinkedHashMap<>();
        for (final Map.Entry<ConfigPath, Definition> entry : cleared.entrySet()) {
            copy.put(
                    Objects.requireNonNull(entry.getKey(), "cleared contains a null path"),
                    Objects.requireNonNull(entry.getValue(), "cleared contains a null definition"));
        }
        return Map.copyOf(copy);
    }

    /**
     * Produces stable path order from surviving-appearance counters with safe fallbacks for direct construction in
     * tests.
     *
     * @param appearances first surviving flat-record indexes
     * @param entries leaf entries in first-definition order
     * @param markers table markers in flattening order
     * @return every relevant path once in first-surviving-appearance order
     * @throws NullPointerException if the appearance map contains a null key or value
     */
    @NotNull
    private static List<ConfigPath> buildTableOrder(@NotNull final Map<ConfigPath, Long> appearances,
            @NotNull final List<ResolvedEntry> entries,
            @NotNull final List<Definition> markers
    ) {
        Objects.requireNonNull(appearances, "appearances");
        final Map<ConfigPath, Long> copy = new LinkedHashMap<>();
        for (final Map.Entry<ConfigPath, Long> entry : appearances.entrySet()) {
            copy.put(
                    Objects.requireNonNull(entry.getKey(), "appearances contains a null path"),
                    Objects.requireNonNull(entry.getValue(), "appearances contains a null index"));
        }
        final List<ConfigPath> order = new ArrayList<>();
        final Set<ConfigPath> seen = new HashSet<>();
        for (final ResolvedEntry entry : entries) {
            if (seen.add(entry.path())) {
                order.add(entry.path());
            }
        }
        for (final Definition marker : markers) {
            if (seen.add(marker.path())) {
                order.add(marker.path());
            }
        }
        order.sort(Comparator.comparingLong(path -> copy.getOrDefault(path, Long.MAX_VALUE)));
        return List.copyOf(order);
    }

    /**
     * Builds a first-surviving-appearance-ordered prefix index from leaves and markers.
     *
     * @param appearances first surviving flat-record indexes of relevant paths
     * @param entries leaves in first-definition order
     * @param markers surviving table markers in flattening order
     * @return an owned root index
     * @throws NullPointerException if an argument, appearance key, or appearance value is {@code null}
     */
    @NotNull
    private static TableIndexNode buildTableIndex(@NotNull final Map<ConfigPath, Long> appearances,
            @NotNull final List<ResolvedEntry> entries,
            @NotNull final List<Definition> markers
    ) {
        final List<ConfigPath> order = buildTableOrder(appearances, entries, markers);
        final Map<ConfigPath, ResolvedEntry> leaves = new HashMap<>();
        for (final ResolvedEntry entry : entries) {
            leaves.put(entry.path(), entry);
        }
        final Set<ConfigPath> markerPaths = new HashSet<>();
        for (final Definition marker : markers) {
            markerPaths.add(marker.path());
        }
        final TableIndexNode root = new TableIndexNode();
        long appearance = 0;
        for (final ConfigPath path : order) {
            final TableIndexNode node = insertTableIndexNode(root, path);
            node.leaf = leaves.get(path);
            node.marker = markerPaths.contains(path);
            node.appearance = appearance;
            appearance++;
        }
        return root;
    }

    /**
     * Inserts or finds one path in an owned table index.
     *
     * @param root the index root
     * @param path the non-empty normalized path
     * @return the indexed path node
     */
    @NotNull
    private static TableIndexNode insertTableIndexNode(@NotNull final TableIndexNode root,
            @NotNull final ConfigPath path
    ) {
        TableIndexNode node = root;
        for (final String segment : path.segments()) {
            TableIndexNode child = node.children.get(segment);
            if (child == null) {
                child = new TableIndexNode();
                node.children.put(segment, child);
            }
            node = child;
        }
        return node;
    }

    /**
     * Finds one prefix in the immutable table index.
     *
     * @param prefix the normalized prefix
     * @return the exact index node, or {@code null} when no relevant path has the prefix
     */
    @Nullable
    private TableIndexNode findTableIndexNode(@NotNull final ConfigPath prefix) {
        TableIndexNode node = this.tableIndex;
        for (final String segment : prefix.segments()) {
            node = node.children.get(segment);
            if (node == null) {
                return null;
            }
        }
        return node;
    }

    /**
     * Returns the stable appearance rank assigned to one indexed leaf or marker path.
     *
     * @param path an exact path retained by the index
     * @return the non-negative rank used to rebuild retained table order
     * @throws IllegalStateException if internal state lacks the expected path
     */
    private long appearanceOf(@NotNull final ConfigPath path) {
        final TableIndexNode node = this.findTableIndexNode(path);
        if (node == null || node.appearance < 0) {
            throw new IllegalStateException("resolved path is absent from its table index: " + path);
        }
        return node.appearance;
    }

    /**
     * Copies one indexed subtree into mutable reconstruction nodes in first-appearance child order.
     *
     * @param indexed the subtree to copy
     * @return the mutable root of the copied table tree
     */
    @NotNull
    private static TableNode copyTableTree(@NotNull final TableIndexNode indexed) {
        final TableNode root = new TableNode();
        root.leaf = indexed.leaf;
        root.marker = indexed.marker;
        final Deque<TableCopy> pending = new ArrayDeque<>();
        pending.push(new TableCopy(indexed, root));
        while (!pending.isEmpty()) {
            final TableCopy copy = pending.pop();
            for (final Map.Entry<String, TableIndexNode> entry : copy.indexed().children.entrySet()) {
                final TableIndexNode indexedChild = entry.getValue();
                final TableNode child = new TableNode();
                child.leaf = indexedChild.leaf;
                child.marker = indexedChild.marker;
                copy.target().children.put(entry.getKey(), child);
                pending.push(new TableCopy(indexedChild, child));
            }
        }
        return root;
    }

    /**
     * Stores an immutable-resolution path tree in first-surviving-appearance child order.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class TableIndexNode {

        /**
         * Relevant descendants by first appearance.
         */
        @NotNull
        private final LinkedHashMap<String, TableIndexNode> children = new LinkedHashMap<>();

        /**
         * Direct surviving leaf, or {@code null}.
         */
        @Nullable
        private ResolvedEntry leaf;

        /**
         * Whether a surviving table marker exists here.
         */
        private boolean marker;

        /**
         * Exact-path appearance rank, or {@code -1} for an ancestor-only node.
         */
        private long appearance = -1;

        /**
         * Creates an empty index node.
         */
        private TableIndexNode() {
        }
    }

    /**
     * Associates an indexed node with its mutable reconstruction copy.
     *
     * @param indexed source index node
     * @param target mutable reconstruction node
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record TableCopy(@NotNull TableIndexNode indexed, @NotNull TableNode target) {

        /**
         * Validates one table-copy work item.
         *
         * @throws NullPointerException if a component is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        private TableCopy {
            Objects.requireNonNull(indexed, "indexed");
            Objects.requireNonNull(target, "target");
        }
    }

    /**
     * Holds mutable state only during one iterative table reconstruction.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class TableNode {

        /**
         * Children in their first flattened appearance order.
         */
        @NotNull
        private final LinkedHashMap<String, TableNode> children = new LinkedHashMap<>();

        /**
         * Direct leaf at this node, or {@code null}.
         */
        @Nullable
        private ResolvedEntry leaf;

        /**
         * Whether a surviving table marker exists at this node.
         */
        private boolean marker;

        /**
         * Bottom-up built value.
         */
        @Nullable
        private ConfigValue built;

        /**
         * Creates an empty reconstruction node.
         */
        private TableNode() {
        }
    }
}
