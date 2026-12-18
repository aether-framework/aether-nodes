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

import de.splatgames.aether.nodes.driver.cache.CacheStats;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Unmodifiable;

import java.time.Duration;
import java.util.List;
import java.util.Objects;

/**
 * Summarizes one completed build execution.
 *
 * <p>Unit reports follow compile-job plan order and group-member order, with exactly one report for every planned unit.
 * The elapsed duration is informational and does not affect deterministic outputs. Values are immutable and
 * thread-safe.
 *
 * @param plan executed build plan
 * @param units unit reports in plan order
 * @param elapsed non-negative build wall time
 * @param cache raw counters accumulated by the supplied cache since its creation, including action and rebuild-index
 *              operations, snapshotted at completion
 * @author Erik Pförtner
 * @since 0.1.0
 */
public record BuildReport(@NotNull BuildPlan plan,
        @NotNull @Unmodifiable List<UnitReport> units,
        @NotNull Duration elapsed,
        @NotNull CacheStats cache) {

    /**
     * Validates required values and snapshots the unit reports.
     *
     * @throws NullPointerException if a component or unit report is {@code null}
     * @throws IllegalArgumentException if {@code elapsed} is negative
     */
    @SuppressWarnings("RequireJavadocComplete")
    public BuildReport {
        Objects.requireNonNull(plan, "plan");
        units = List.copyOf(Objects.requireNonNull(units, "units"));
        Objects.requireNonNull(elapsed, "elapsed");
        Objects.requireNonNull(cache, "cache");
        if (elapsed.isNegative()) {
            throw new IllegalArgumentException("elapsed must not be negative: " + elapsed);
        }
    }

    /**
     * Returns a bounded summary without rendering jobs or unit details.
     *
     * @return job count, unit count, elapsed duration, and cache counters
     */
    @NotNull
    @Override
    public String toString() {
        return "BuildReport[jobs=" + this.plan.jobs().size() + ", units=" + this.units.size()
                + ", elapsed=" + this.elapsed + ", cache=" + this.cache + ']';
    }
}
