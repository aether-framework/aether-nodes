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

package de.splatgames.aether.nodes.driver.build.internal;

import de.splatgames.aether.nodes.driver.build.UnitResolver;
import de.splatgames.aether.nodes.driver.input.SourceRoot;
import de.splatgames.aether.nodes.driver.input.UnitId;
import de.splatgames.aether.nodes.source.SourceId;
import de.splatgames.aether.nodes.source.SourceUnit;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/**
 * Resolves relative source references over an immutable planned-unit set and declared root order.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class DefaultUnitResolver implements UnitResolver {

    /**
     * Planned units used for exact candidate membership.
     */
    @NotNull
    private final Set<UnitId> units;

    /**
     * Root ids in declaration order.
     */
    @NotNull
    private final List<String> roots;

    /**
     * Planned unit identities by their registered source ids.
     */
    @NotNull
    private final Map<SourceId, UnitId> sources;

    /**
     * Snapshots planned ids and root declaration order.
     *
     * @param units planned unit identities
     * @param roots declared source roots
     * @throws NullPointerException if an argument or element is {@code null}
     */
    DefaultUnitResolver(@NotNull final Set<UnitId> units,
            @NotNull final List<SourceRoot> roots) {
        this(units, roots, Map.of());
    }

    /**
     * Snapshots planned ids, root declaration order, and scanner-source associations.
     *
     * @param units planned unit identities
     * @param roots declared source roots
     * @param sources planned unit identities by registered source id
     * @throws NullPointerException if an argument or element is {@code null}
     */
    DefaultUnitResolver(@NotNull final Set<UnitId> units,
            @NotNull final List<SourceRoot> roots,
            @NotNull final Map<SourceId, UnitId> sources) {
        this.units = Set.copyOf(Objects.requireNonNull(units, "units"));
        Objects.requireNonNull(roots, "roots");
        final List<String> rootIds = new ArrayList<>(roots.size());
        for (final SourceRoot root : roots) {
            rootIds.add(Objects.requireNonNull(root, "root").id());
        }
        this.roots = List.copyOf(rootIds);
        this.sources = Map.copyOf(Objects.requireNonNull(sources, "sources"));
    }

    /**
     * Resolves from the planned identity associated with one scanner source.
     *
     * @param from source supplied by the planner
     * @param reference relative reference
     * @return first matching planned unit, or {@code null}
     * @throws NullPointerException if an argument is {@code null}
     * @throws IllegalArgumentException if the source is not a planned scanner source
     */
    @Nullable
    @Override
    public UnitId resolve(@NotNull final SourceUnit from, @NotNull final String reference) {
        Objects.requireNonNull(from, "from");
        Objects.requireNonNull(reference, "reference");
        final UnitId unit = this.sources.get(from.id());
        if (unit == null) {
            throw new IllegalArgumentException("unknown source unit " + from.name());
        }
        return this.resolve(unit, reference);
    }

    /**
     * Resolves against the source directory, source root, then every other root.
     *
     * @param from known source unit
     * @param reference relative reference
     * @return first planned candidate, or {@code null}
     * @throws NullPointerException if an argument is {@code null}
     * @throws IllegalArgumentException if {@code from} is not planned
     */
    @Nullable
    @Override
    public UnitId resolve(@NotNull final UnitId from, @NotNull final String reference) {
        Objects.requireNonNull(from, "from");
        Objects.requireNonNull(reference, "reference");
        if (!this.units.contains(from)) {
            throw new IllegalArgumentException("unknown source unit " + from);
        }
        if (reference.isEmpty() || reference.charAt(0) == '/' || reference.indexOf('\\') >= 0
                || reference.indexOf('\0') >= 0) {
            return null;
        }
        final String directory = directory(from.path());
        final UnitId relative = this.candidate(from.root(), directory, reference);
        if (relative != null && this.units.contains(relative)) {
            return relative;
        }
        final UnitId atRoot = this.candidate(from.root(), "", reference);
        if (atRoot != null && this.units.contains(atRoot)) {
            return atRoot;
        }
        for (final String root : this.roots) {
            if (root.equals(from.root())) {
                continue;
            }
            final UnitId other = this.candidate(root, "", reference);
            if (other != null && this.units.contains(other)) {
                return other;
            }
        }
        return null;
    }

    /**
     * Normalizes one candidate without allowing traversal above its logical root.
     *
     * @param root candidate root id
     * @param base base path below that root, possibly empty
     * @param reference relative reference
     * @return normalized candidate, or {@code null} when traversal escapes or the path becomes empty
     */
    @Nullable
    private UnitId candidate(@NotNull final String root,
            @NotNull final String base,
            @NotNull final String reference) {
        final ArrayDeque<String> segments = new ArrayDeque<>();
        appendBase(segments, base);
        final String[] parts = reference.split("/", -1);
        for (final String part : parts) {
            if (part.isEmpty() || part.equals(".")) {
                continue;
            }
            if (part.equals("..")) {
                if (segments.isEmpty()) {
                    return null;
                }
                segments.removeLast();
            } else {
                segments.addLast(part);
            }
        }
        if (segments.isEmpty()) {
            return null;
        }
        try {
            return new UnitId(root, String.join("/", segments));
        } catch (final IllegalArgumentException _) {
            return null;
        }
    }

    /**
     * Adds canonical base segments to a candidate deque.
     *
     * @param segments destination deque
     * @param base canonical base path
     */
    private static void appendBase(@NotNull final ArrayDeque<String> segments, @NotNull final String base) {
        if (!base.isEmpty()) {
            for (final String part : base.split("/")) {
                segments.addLast(part);
            }
        }
    }

    /**
     * Returns the parent path of a canonical unit path.
     *
     * @param path canonical unit path
     * @return parent path or the empty root path
     */
    @NotNull
    private static String directory(@NotNull final String path) {
        final int separator = path.lastIndexOf('/');
        return separator < 0 ? "" : path.substring(0, separator);
    }
}
