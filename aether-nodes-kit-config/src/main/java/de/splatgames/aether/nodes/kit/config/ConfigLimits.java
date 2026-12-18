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

import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Range;

/**
 * Bounds the amount and depth of work performed while resolving layered configuration.
 *
 * <p>The definition limit applies both while a {@link LayeredConfig.Builder} retains definitions and when a resolution
 * selects definitions from an already built configuration. Path depth counts normalized path segments after tables are
 * flattened. Value nesting counts list and table containers inside one leaf value; tables converted into paths consume
 * path depth instead. The list-element limit applies after an append or an additional accumulation contribution; a
 * whole initial list remains valid at any size. The force-depth limit bounds nested deferred computations whenever a
 * winner, merge comparison, append, or lookup forces a value. Exceeding it reports {@code AN1024} and poisons the
 * evaluation chain.
 *
 * <p>Limits are immutable and thread-safe. Every component is positive. The default instance permits 1,000,000
 * definitions and accumulated list elements, 64 path segments, 256 nested value containers, and 128 nested deferred
 * computations. On JDK 25 Linux x86-64, the deepest shipped forcing chain needs 336 KiB on a platform thread, leaving
 * the required 1.5x margin on a 512 KiB test stack; a force-depth limit above the default requires a correspondingly
 * larger platform-thread stack.
 *
 * @param maxDefinitions maximum number of definitions retained or used by one resolution
 * @param maxPathDepth maximum number of segments in a flattened normalized path
 * @param maxValueNesting maximum container nesting inside one leaf value
 * @param maxForceDepth maximum nesting of deferred computations forced during one resolution
 * @param maxListElements maximum number of elements in a list built by accumulation
 * @author Erik Pförtner
 * @since 0.1.0
 * @see ResolveOptions
 */
public record ConfigLimits(@Range(from = 1, to = Integer.MAX_VALUE) int maxDefinitions,
        @Range(from = 1, to = 1024) int maxPathDepth,
        @Range(from = 1, to = 65_536) int maxValueNesting,
        @Range(from = 1, to = 4096) int maxForceDepth,
        @Range(from = 1, to = Integer.MAX_VALUE) int maxListElements
) {

    /**
     * Shared default limits.
     */
    @NotNull
    private static final ConfigLimits DEFAULTS = new ConfigLimits(1_000_000, 64, 256, 128, 1_000_000);

    /**
     * Validates and creates configuration limits.
     *
     * @throws IllegalArgumentException if a component lies outside its documented range
     */
    @SuppressWarnings("RequireJavadocComplete")
    public ConfigLimits {
        requireRange("maxDefinitions", maxDefinitions, 1, Integer.MAX_VALUE);
        requireRange("maxPathDepth", maxPathDepth, 1, 1024);
        requireRange("maxValueNesting", maxValueNesting, 1, 65_536);
        requireRange("maxForceDepth", maxForceDepth, 1, 4096);
        requireRange("maxListElements", maxListElements, 1, Integer.MAX_VALUE);
    }

    /**
     * Returns the shared default limits.
     *
     * @return the immutable default instance
     */
    @Contract(pure = true)
    @NotNull
    public static ConfigLimits defaults() {
        return DEFAULTS;
    }

    /**
     * Copies these limits with another definition limit.
     *
     * @param value the positive maximum number of definitions
     * @return a new limits value
     * @throws IllegalArgumentException if {@code value} is less than one
     */
    @Contract(value = "_ -> new", pure = true)
    @NotNull
    public ConfigLimits withMaxDefinitions(final int value) {
        return new ConfigLimits(value, this.maxPathDepth, this.maxValueNesting, this.maxForceDepth,
                this.maxListElements);
    }

    /**
     * Copies these limits with another path-depth limit.
     *
     * @param value the maximum path depth from 1 through 1,024
     * @return a new limits value
     * @throws IllegalArgumentException if {@code value} lies outside the documented range
     */
    @Contract(value = "_ -> new", pure = true)
    @NotNull
    public ConfigLimits withMaxPathDepth(final int value) {
        return new ConfigLimits(this.maxDefinitions, value, this.maxValueNesting, this.maxForceDepth,
                this.maxListElements);
    }

    /**
     * Copies these limits with another leaf-value nesting limit.
     *
     * @param value the maximum nesting from 1 through 65,536
     * @return a new limits value
     * @throws IllegalArgumentException if {@code value} lies outside the documented range
     */
    @Contract(value = "_ -> new", pure = true)
    @NotNull
    public ConfigLimits withMaxValueNesting(final int value) {
        return new ConfigLimits(this.maxDefinitions, this.maxPathDepth, value, this.maxForceDepth,
                this.maxListElements);
    }

    /**
     * Copies these limits with another deferred-computation depth limit.
     *
     * @param value the maximum force depth from 1 through 4,096
     * @return a new limits value
     * @throws IllegalArgumentException if {@code value} lies outside the documented range
     */
    @Contract(value = "_ -> new", pure = true)
    @NotNull
    public ConfigLimits withMaxForceDepth(final int value) {
        return new ConfigLimits(this.maxDefinitions, this.maxPathDepth, this.maxValueNesting, value,
                this.maxListElements);
    }

    /**
     * Copies these limits with another accumulated-list element limit.
     *
     * @param value the positive maximum number of accumulated elements
     * @return a new limits value
     * @throws IllegalArgumentException if {@code value} is less than one
     */
    @Contract(value = "_ -> new", pure = true)
    @NotNull
    public ConfigLimits withMaxListElements(final int value) {
        return new ConfigLimits(
                this.maxDefinitions, this.maxPathDepth, this.maxValueNesting, this.maxForceDepth, value);
    }

    /**
     * Rejects a value outside an inclusive component range.
     *
     * @param name the component name used in the exception
     * @param value the supplied value
     * @param minimum the inclusive minimum
     * @param maximum the inclusive maximum
     * @throws IllegalArgumentException if {@code value} is outside the range
     */
    private static void requireRange(@NotNull final String name,
            final int value,
            final int minimum,
            final int maximum
    ) {
        if (value < minimum || value > maximum) {
            throw new IllegalArgumentException(
                    name + " must be between " + minimum + " and " + maximum + ", got " + value);
        }
    }
}
