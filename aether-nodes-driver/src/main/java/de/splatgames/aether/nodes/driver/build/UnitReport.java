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

package de.splatgames.aether.nodes.driver.build;

import de.splatgames.aether.nodes.driver.input.UnitId;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Unmodifiable;

import java.time.Duration;
import java.util.List;
import java.util.Objects;

/**
 * Reports the final status and rebuild explanation of one compilation unit.
 *
 * <p>Cached units have no rebuild reasons. Compiled or failed units carry the ordered reasons that prevented cache
 * replay; units skipped, cancelled, or rejected during source loading have none. The driver republishes outputs from
 * cache blobs, so this build engine never produces {@link RebuildReason.OutputMissing}.
 *
 * <p>A diagnostic error from any member prevents the group's shared outputs from being committed and reports every
 * member as failed. Interfaces produced by error-free members remain available to compile dependents because dependency
 * state is per member. The duration is wall time measured on the worker with {@link System#nanoTime()} and is shared by
 * all members of a compile group. Units whose job did not run use {@link Duration#ZERO}. Values are immutable and
 * thread-safe.
 *
 * @param unit planned unit
 * @param status final status
 * @param reasons ordered immutable rebuild reasons
 * @param duration non-negative job wall time
 * @author Erik Pförtner
 * @since 0.1.0
 */
public record UnitReport(@NotNull UnitId unit,
        @NotNull UnitStatus status,
        @NotNull @Unmodifiable List<RebuildReason> reasons,
        @NotNull Duration duration) {

    /**
     * Validates required values and snapshots the reason list.
     *
     * @throws NullPointerException if a component or reason is {@code null}
     * @throws IllegalArgumentException if {@code duration} is negative
     */
    @SuppressWarnings("RequireJavadocComplete")
    public UnitReport {
        Objects.requireNonNull(unit, "unit");
        Objects.requireNonNull(status, "status");
        reasons = List.copyOf(Objects.requireNonNull(reasons, "reasons"));
        Objects.requireNonNull(duration, "duration");
        if (duration.isNegative()) {
            throw new IllegalArgumentException("duration must not be negative: " + duration);
        }
    }
}
