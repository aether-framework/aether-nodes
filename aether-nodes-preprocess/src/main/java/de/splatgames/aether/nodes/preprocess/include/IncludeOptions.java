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

package de.splatgames.aether.nodes.preprocess.include;

import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.Objects;

/**
 * Groups the include mode and textual include policies selected for a preprocessing run.
 *
 * <p>Every component combination is valid. In {@link IncludeMode#STRUCTURAL} mode, {@link #cyclePolicy()},
 * {@link #detectGuards()}, and {@link #onceByDefault()} are ignored because structural resolution always rejects cycles
 * and caches canonical resources. Instances are immutable and thread-safe.
 *
 * @param mode the structural or textual include model
 * @param cyclePolicy the active-stack policy used only by textual processing
 * @param detectGuards whether textual processing detects include guards
 * @param onceByDefault whether textual resources are processed at most once by default
 * @author Erik Pförtner
 * @since 0.1.0
 */
public record IncludeOptions(@NotNull IncludeMode mode,
        @NotNull TextualCyclePolicy cyclePolicy,
        boolean detectGuards,
        boolean onceByDefault) {

    /**
     * Stores the shared textual defaults.
     */
    private static final IncludeOptions TEXTUAL = new IncludeOptions(
            IncludeMode.TEXTUAL, TextualCyclePolicy.ERROR_ON_ACTIVE_STACK, true, false);

    /**
     * Stores the shared structural defaults.
     */
    private static final IncludeOptions STRUCTURAL = new IncludeOptions(
            IncludeMode.STRUCTURAL, TextualCyclePolicy.ERROR_ON_ACTIVE_STACK, false, false);

    /**
     * Validates the required enum components.
     *
     * @throws NullPointerException if {@code mode} or {@code cyclePolicy} is {@code null}
     */
    @SuppressWarnings("RequireJavadocComplete")
    public IncludeOptions {
        Objects.requireNonNull(mode, "mode");
        Objects.requireNonNull(cyclePolicy, "cyclePolicy");
    }

    /**
     * Returns the shared textual defaults.
     *
     * @return textual mode, active-stack cycle errors, guard detection enabled, and once-by-default disabled
     */
    @NotNull
    @Contract(pure = true)
    public static IncludeOptions textual() {
        return TEXTUAL;
    }

    /**
     * Returns the shared structural defaults.
     *
     * @return structural mode with ignored textual policies set to deterministic neutral values
     */
    @NotNull
    @Contract(pure = true)
    public static IncludeOptions structural() {
        return STRUCTURAL;
    }

    /**
     * Compares all record components structurally.
     *
     * @param other the candidate value
     * @return {@code true} when every option is equal
     */
    @Override
    public boolean equals(@Nullable final Object other) {
        if (!(other instanceof IncludeOptions options)) {
            return false;
        }
        return this.mode == options.mode
                && this.cyclePolicy == options.cyclePolicy
                && this.detectGuards == options.detectGuards
                && this.onceByDefault == options.onceByDefault;
    }

    /**
     * Computes a deterministic hash from frozen enum ordinals and booleans.
     *
     * @return a hash stable across JVM runs
     */
    @Override
    public int hashCode() {
        return ((this.mode.ordinal() * 31 + this.cyclePolicy.ordinal()) * 31
                + Boolean.hashCode(this.detectGuards)) * 31 + Boolean.hashCode(this.onceByDefault);
    }
}
