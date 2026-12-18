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

import java.util.concurrent.atomic.AtomicInteger;

/**
 * Reads one configured dependency through the active analysis context.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class DependentAnalysis implements Analysis<TestUnit, String> {

    /**
     * Stable display name.
     */
    @NotNull
    private final String name;

    /**
     * Analysis read during every computation.
     */
    @NotNull
    private final Analysis<TestUnit, ?> dependency;

    /**
     * Computation counter used by invalidation assertions.
     */
    @NotNull
    private final AtomicInteger count = new AtomicInteger();

    /**
     * Creates a dependent analysis.
     *
     * @param name stable display name
     * @param dependency nested analysis to read
     */
    DependentAnalysis(@NotNull final String name,
            @NotNull final Analysis<TestUnit, ?> dependency) {
        this.name = name;
        this.dependency = dependency;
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
     * Reads the dependency and encodes it with this computation sequence.
     *
     * @param context active context
     * @param unit current unit
     * @return a fresh deterministic description
     */
    @NotNull
    @Override
    public String compute(@NotNull final AnalysisContext<TestUnit> context,
            @NotNull final TestUnit unit) {
        final Object value = context.get(this.dependency, unit);
        return this.count.incrementAndGet() + ":" + value;
    }

    /**
     * Returns how often the dependent computation ran.
     *
     * @return the non-negative count
     */
    int count() {
        return this.count.get();
    }
}
