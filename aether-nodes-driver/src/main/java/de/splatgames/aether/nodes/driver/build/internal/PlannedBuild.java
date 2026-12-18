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

import de.splatgames.aether.nodes.driver.ExitCode;
import de.splatgames.aether.nodes.driver.build.BuildPlan;
import de.splatgames.aether.nodes.driver.input.SourceRoot;
import de.splatgames.aether.nodes.driver.input.UnitId;
import de.splatgames.aether.nodes.source.SourceMap;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Unmodifiable;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * Carries a printable build plan and the internal loaded-unit state required to execute it.
 *
 * <p>Public access exposes only stable plan results. The remaining package state binds the value to one session and one
 * source map. Instances are immutable and thread-safe after planning returns.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@ApiStatus.Internal
public final class PlannedBuild {

    /**
     * Owning session identity.
     */
    @NotNull
    private final Object owner;

    /**
     * Printable deterministic plan.
     */
    @NotNull
    private final BuildPlan plan;

    /**
     * Whether planning ended through cancellation.
     */
    private final boolean cancelled;

    /**
     * Worst status produced during planning.
     */
    @NotNull
    private final ExitCode exitCode;

    /**
     * Units in scan order.
     */
    @NotNull
    private final List<LoadedUnit> units;

    /**
     * Units indexed by portable identity.
     */
    @NotNull
    private final Map<UnitId, LoadedUnit> unitsById;

    /**
     * Source roots in declaration order.
     */
    @NotNull
    private final List<SourceRoot> roots;

    /**
     * Source map into which loaded roots were registered.
     */
    @NotNull
    private final SourceMap sources;

    /**
     * Stores completed planning state.
     *
     * @param owner owning session identity
     * @param plan printable plan
     * @param cancelled cancellation flag
     * @param exitCode worst planning exit code
     * @param units loaded units in scan order
     * @param roots source roots in declaration order
     * @param sources source map containing loaded roots
     * @throws NullPointerException if a required argument or unit is {@code null}
     * @throws IllegalStateException if unit identities are duplicated
     */
    PlannedBuild(@NotNull final Object owner,
            @NotNull final BuildPlan plan,
            final boolean cancelled,
            @NotNull final ExitCode exitCode,
            @NotNull final List<LoadedUnit> units,
            @NotNull final List<SourceRoot> roots,
            @NotNull final SourceMap sources) {
        this.owner = Objects.requireNonNull(owner, "owner");
        this.plan = Objects.requireNonNull(plan, "plan");
        this.cancelled = cancelled;
        this.exitCode = Objects.requireNonNull(exitCode, "exitCode");
        this.units = List.copyOf(Objects.requireNonNull(units, "units"));
        final Map<UnitId, LoadedUnit> index = new LinkedHashMap<>();
        for (final LoadedUnit unit : this.units) {
            final LoadedUnit previous = index.put(Objects.requireNonNull(unit, "unit").id(), unit);
            if (previous != null) {
                throw new IllegalStateException("duplicate planned unit " + unit.id());
            }
        }
        this.unitsById = Collections.unmodifiableMap(index);
        this.roots = List.copyOf(Objects.requireNonNull(roots, "roots"));
        this.sources = Objects.requireNonNull(sources, "sources");
    }

    /**
     * Returns the printable deterministic plan.
     *
     * @return validated build plan
     */
    @NotNull
    public BuildPlan plan() {
        return this.plan;
    }

    /**
     * Indicates whether planning ended through cancellation.
     *
     * @return cancellation flag
     */
    public boolean cancelled() {
        return this.cancelled;
    }

    /**
     * Returns the worst status produced while planning.
     *
     * @return planning exit code
     */
    @NotNull
    public ExitCode exitCode() {
        return this.exitCode;
    }

    /**
     * Tests whether the supplied session owns the plan.
     *
     * @param candidate session identity
     * @return whether the identities are identical
     * @throws NullPointerException if {@code candidate} is {@code null}
     */
    boolean ownedBy(@NotNull final Object candidate) {
        return this.owner == Objects.requireNonNull(candidate, "candidate");
    }

    /**
     * Returns units in scan order.
     *
     * @return immutable loaded-unit list
     */
    @NotNull
    @Unmodifiable
    List<LoadedUnit> units() {
        return this.units;
    }

    /**
     * Returns loaded units by id.
     *
     * @return immutable identity index
     */
    @NotNull
    @Unmodifiable
    Map<UnitId, LoadedUnit> unitsById() {
        return this.unitsById;
    }

    /**
     * Returns source roots in declaration order.
     *
     * @return immutable roots
     */
    @NotNull
    @Unmodifiable
    List<SourceRoot> roots() {
        return this.roots;
    }

    /**
     * Returns the source map supplied to planning.
     *
     * @return source map containing loaded roots
     */
    @NotNull
    SourceMap sources() {
        return this.sources;
    }

    /**
     * Returns a bounded state summary.
     *
     * @return job and unit counts plus cancellation state
     */
    @NotNull
    @Override
    public String toString() {
        return "PlannedBuild[jobs=" + this.plan.jobs().size() + ", units=" + this.units.size()
                + ", cancelled=" + this.cancelled + ']';
    }
}
