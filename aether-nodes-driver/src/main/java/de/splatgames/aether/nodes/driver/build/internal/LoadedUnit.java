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

import de.splatgames.aether.nodes.driver.cache.Digest;
import de.splatgames.aether.nodes.driver.input.ScannedUnit;
import de.splatgames.aether.nodes.driver.input.UnitId;
import de.splatgames.aether.nodes.source.SourceUnit;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

import java.util.Collections;
import java.util.Objects;
import java.util.SortedSet;
import java.util.TreeSet;

/**
 * Retains one unit's deterministic planning state between load, scan, graph, and execution phases.
 *
 * <p>The planner mutates values only on its joiner thread after worker handoff. Execution receives the completed
 * state as
 * effectively immutable data.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class LoadedUnit {

    /**
     * Input scan record.
     */
    @NotNull
    private final ScannedUnit scanned;

    /**
     * Registered source root, absent after loading failed.
     */
    @Nullable
    private SourceUnit source;

    /**
     * Lossless decoded-text digest, absent after loading failed.
     */
    @Nullable
    private Digest textDigest;

    /**
     * Planned dependencies in natural order.
     */
    @NotNull
    private SortedSet<UnitId> dependencies = Collections.unmodifiableSortedSet(new TreeSet<>());

    /**
     * Creates empty load state for one scanned unit.
     *
     * @param scanned scan record
     * @throws NullPointerException if {@code scanned} is {@code null}
     */
    LoadedUnit(@NotNull final ScannedUnit scanned) {
        this.scanned = Objects.requireNonNull(scanned, "scanned");
    }

    /**
     * Returns the portable identity.
     *
     * @return scanned unit id
     */
    @NotNull
    UnitId id() {
        return this.scanned.id();
    }

    /**
     * Returns the scan record and absolute file path.
     *
     * @return scan record
     */
    @NotNull
    ScannedUnit scanned() {
        return this.scanned;
    }

    /**
     * Returns the registered source, or {@code null} after load failure.
     *
     * @return registered source or {@code null}
     */
    @Nullable
    SourceUnit source() {
        return this.source;
    }

    /**
     * Returns the text digest, or {@code null} after load failure.
     *
     * @return decoded-text digest or {@code null}
     */
    @Nullable
    Digest textDigest() {
        return this.textDigest;
    }

    /**
     * Stores successful loading and source-map registration.
     *
     * @param source registered source
     * @param textDigest decoded-text digest
     * @throws NullPointerException if an argument is {@code null}
     */
    void loaded(@NotNull final SourceUnit source, @NotNull final Digest textDigest) {
        this.source = Objects.requireNonNull(source, "source");
        this.textDigest = Objects.requireNonNull(textDigest, "textDigest");
    }

    /**
     * Returns planned dependencies in natural order.
     *
     * @return immutable sorted dependencies
     */
    @NotNull
    @Unmodifiable
    SortedSet<UnitId> dependencies() {
        return this.dependencies;
    }

    /**
     * Snapshots filtered dependencies in natural order.
     *
     * @param dependencies filtered dependencies
     * @throws NullPointerException if the set or an element is {@code null}
     */
    void dependencies(@NotNull final SortedSet<UnitId> dependencies) {
        final TreeSet<UnitId> copy = new TreeSet<>();
        for (final UnitId dependency : Objects.requireNonNull(dependencies, "dependencies")) {
            copy.add(Objects.requireNonNull(dependency, "dependency"));
        }
        this.dependencies = Collections.unmodifiableSortedSet(copy);
    }
}
