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

package de.splatgames.aether.nodes.ir.pass;

import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Unmodifiable;

import java.util.Set;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Produces a fresh structurally comparable result and records every computation.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class CountingAnalysis implements Analysis<TestUnit, CountingAnalysis.Value> {

    /**
     * Stable display name.
     */
    @NotNull
    private final String name;

    /**
     * Declared preservation sets.
     */
    @NotNull
    private final Set<AnalysisSet> sets;

    /**
     * Thread-safe computation counter.
     */
    @NotNull
    private final AtomicInteger count = new AtomicInteger();

    /**
     * Creates an analysis with no determining sets.
     *
     * @param name stable display name
     */
    CountingAnalysis(@NotNull final String name) {
        this(name, Set.of());
    }

    /**
     * Creates an analysis with explicit determining sets.
     *
     * @param name stable display name
     * @param sets immutable set declaration
     */
    CountingAnalysis(@NotNull final String name, @NotNull final Set<AnalysisSet> sets) {
        this.name = name;
        this.sets = Set.copyOf(sets);
    }

    /**
     * Returns the configured display name.
     *
     * @return the stable name
     */
    @NotNull
    @Override
    public String name() {
        return this.name;
    }

    /**
     * Produces a fresh result containing call count and current CFG version.
     *
     * @param context active context
     * @param unit unit to inspect
     * @return a new structural result
     */
    @NotNull
    @Override
    public Value compute(@NotNull final AnalysisContext<TestUnit> context,
            @NotNull final TestUnit unit) {
        context.cancellation().checkCancelled();
        return new Value(this.count.incrementAndGet(), unit.cfg().version());
    }

    /**
     * Returns the configured determining sets.
     *
     * @return the immutable set declaration
     */
    @NotNull
    @Unmodifiable
    @Override
    public Set<AnalysisSet> sets() {
        return this.sets;
    }

    /**
     * Returns how often computation ran.
     *
     * @return the non-negative count
     */
    int count() {
        return this.count.get();
    }

    /**
     * Carries one fresh computation sequence and observed CFG version.
     *
     * @param computation one-based call sequence
     * @param version CFG version observed by the computation
     * @author Erik Pförtner
     * @since 0.1.0
     */
    record Value(int computation, long version) {
    }
}
