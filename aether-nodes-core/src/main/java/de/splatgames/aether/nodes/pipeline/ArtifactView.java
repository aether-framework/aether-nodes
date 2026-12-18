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

package de.splatgames.aether.nodes.pipeline;

import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;

/**
 * Resolves one phase's declared inputs before falling back to run-wide seeds.
 *
 * <p>Both maps are immutable snapshots, so the same view can be published safely to all children of a fan-out. The
 * phase-local map is copied for each view; run machinery may retain its already immutable seed snapshot. Values are
 * non-null by construction, making a null lookup equivalent to absence.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class ArtifactView {

    /**
     * Values resolved from the phase's declared requirements.
     */
    @NotNull
    private final Map<ArtifactKey<?>, Object> resolved;

    /**
     * Run-wide seeds visible after declared requirements.
     */
    @NotNull
    private final Map<ArtifactKey<?>, Object> seeds;

    /**
     * Creates a seed-only view for a linear phase.
     *
     * @param seeds the run-wide immutable seed snapshot
     * @return a new immutable seed-only view
     * @throws NullPointerException if {@code seeds} is {@code null}
     */
    @NotNull
    @Contract(value = "_ -> new", pure = true)
    static ArtifactView of(@NotNull final Map<ArtifactKey<?>, Object> seeds) {
        return ArtifactView.fromSnapshots(Map.of(), Objects.requireNonNull(seeds, "seeds"));
    }

    /**
     * Creates a view from a phase-local map and an already immutable run seed snapshot.
     *
     * @param resolved the phase-local requirement values
     * @param seeds the immutable run-wide seed snapshot
     * @return a new view that copies only the phase-local requirements
     * @throws NullPointerException if either map is {@code null}
     */
    @NotNull
    @Contract(value = "_, _ -> new", pure = true)
    static ArtifactView fromSnapshots(@NotNull final Map<ArtifactKey<?>, Object> resolved,
                                      @NotNull final Map<ArtifactKey<?>, Object> seeds) {
        return new ArtifactView(resolved, seeds);
    }

    /**
     * Stores one copied requirement map and one trusted immutable seed snapshot.
     *
     * @param resolved the phase-local requirement values
     * @param seeds the immutable run-wide seed snapshot
     * @throws NullPointerException if either map is {@code null}
     */
    private ArtifactView(@NotNull final Map<ArtifactKey<?>, Object> resolved,
                         @NotNull final Map<ArtifactKey<?>, Object> seeds) {
        this.resolved = Collections.unmodifiableMap(new LinkedHashMap<>(Objects.requireNonNull(resolved, "resolved")));
        this.seeds = Objects.requireNonNull(seeds, "seeds");
    }

    /**
     * Finds a requirement before consulting seeds.
     *
     * @param key the shared artifact identity
     * @return the resolved value, seed value, or {@code null}
     * @throws NullPointerException if {@code key} is {@code null}
     */
    @Nullable
    @Contract(pure = true)
    Object find(@NotNull final ArtifactKey<?> key) {
        Objects.requireNonNull(key, "key");
        final Object required = this.resolved.get(key);
        return required == null ? this.seeds.get(key) : required;
    }
}
