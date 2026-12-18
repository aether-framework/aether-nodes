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

package de.splatgames.aether.nodes.source;

import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Range;

/**
 * Defines finite limits for one source-map lineage.
 *
 * <p>Every limit is positive; include and expansion depths are at most {@code 4096}. The component list is closed
 * forever. Exceeding a limit during an addition throws {@link SourceLimitException} before the map changes.
 *
 * <h2>Usage</h2>
 * <!-- @formatter:off -->
 * {@snippet lang=java id=limits :
 * final SourceMap sources = SourceMap.create(SourceLimits.defaults().withMaxUnits(1));
 * sources.addRoot(SourceText.of("a", "1"));
 * try {
 *     sources.addRoot(SourceText.of("b", "2"));
 * } catch (final SourceLimitException exception) {
 *     return exception.limit();
 * }
 * throw new IllegalStateException("the configured source limit was not enforced");
 * }
 * <!-- @formatter:on -->
 *
 * <h2>Thread safety</h2>
 * The record is immutable and thread-safe. {@link #defaults()} always returns the same immutable instance.
 *
 * @param maxUnits maximum live units; default {@code 1048576}; an attempted additional live unit exceeds the limit
 * @param maxAllocatedIds maximum ids ever allocated, including removed ids; default {@code 1073741824}
 * @param maxUnitLength maximum UTF-16 code units in one unit; default {@code 134217728}
 * @param maxTotalLength maximum sum of UTF-16 lengths of all live units; default {@code 1073741824}
 * @param maxIncludeDepth maximum included origins on a parent chain, including the included unit; default {@code 200}
 * @param maxExpansionDepth maximum consecutive expanded origins ending at one unit; default {@code 256}
 * @author Erik Pförtner
 * @since 0.1.0
 * @see SourceMap#create(SourceLimits)
 * @see SourceLimit
 */
public record SourceLimits(@Range(from = 1, to = Integer.MAX_VALUE) int maxUnits,
                           @Range(from = 1, to = Integer.MAX_VALUE) int maxAllocatedIds,
                           @Range(from = 1, to = Integer.MAX_VALUE) int maxUnitLength,
                           @Range(from = 1, to = Long.MAX_VALUE) long maxTotalLength,
                           @Range(from = 1, to = 4_096) int maxIncludeDepth,
                           @Range(from = 1, to = 4_096) int maxExpansionDepth) {

    /**
     * Shared framework defaults for source lineages.
     */
    @NotNull
    private static final SourceLimits DEFAULTS = new SourceLimits(
            1_048_576, 1_073_741_824, 134_217_728, 1_073_741_824L, 200, 256);

    /**
     * Validates and creates a finite limit set.
     *
     * @throws IllegalArgumentException if any maximum is less than one or either depth exceeds {@code 4096}
     */
    @SuppressWarnings("RequireJavadocComplete")
    public SourceLimits {
        requirePositive("maxUnits", maxUnits);
        requirePositive("maxAllocatedIds", maxAllocatedIds);
        requirePositive("maxUnitLength", maxUnitLength);
        requirePositive("maxTotalLength", maxTotalLength);
        requireDepth("maxIncludeDepth", maxIncludeDepth);
        requireDepth("maxExpansionDepth", maxExpansionDepth);
    }

    /**
     * Returns the framework's shared default limits.
     *
     * @return the immutable default instance
     */
    @NotNull
    @Contract(pure = true)
    public static SourceLimits defaults() {
        return DEFAULTS;
    }

    /**
     * Returns a copy with a different live-unit maximum.
     *
     * @param maxUnits the new positive live-unit maximum
     * @return a new validated limit set
     * @throws IllegalArgumentException if {@code maxUnits} is less than one
     */
    @NotNull
    @Contract(value = "_ -> new", pure = true)
    public SourceLimits withMaxUnits(@Range(from = 1, to = Integer.MAX_VALUE) final int maxUnits) {
        return new SourceLimits(maxUnits, this.maxAllocatedIds, this.maxUnitLength, this.maxTotalLength,
                this.maxIncludeDepth, this.maxExpansionDepth);
    }

    /**
     * Returns a copy with a different allocated-id maximum.
     *
     * @param maxAllocatedIds the new positive allocated-id maximum
     * @return a new validated limit set
     * @throws IllegalArgumentException if {@code maxAllocatedIds} is less than one
     */
    @NotNull
    @Contract(value = "_ -> new", pure = true)
    public SourceLimits withMaxAllocatedIds(
            @Range(from = 1, to = Integer.MAX_VALUE) final int maxAllocatedIds) {
        return new SourceLimits(this.maxUnits, maxAllocatedIds, this.maxUnitLength, this.maxTotalLength,
                this.maxIncludeDepth, this.maxExpansionDepth);
    }

    /**
     * Returns a copy with a different per-unit length maximum.
     *
     * @param maxUnitLength the new positive UTF-16 unit-length maximum
     * @return a new validated limit set
     * @throws IllegalArgumentException if {@code maxUnitLength} is less than one
     */
    @NotNull
    @Contract(value = "_ -> new", pure = true)
    public SourceLimits withMaxUnitLength(@Range(from = 1, to = Integer.MAX_VALUE) final int maxUnitLength) {
        return new SourceLimits(this.maxUnits, this.maxAllocatedIds, maxUnitLength, this.maxTotalLength,
                this.maxIncludeDepth, this.maxExpansionDepth);
    }

    /**
     * Returns a copy with a different total live-text maximum.
     *
     * @param maxTotalLength the new positive total UTF-16 length maximum
     * @return a new validated limit set
     * @throws IllegalArgumentException if {@code maxTotalLength} is less than one
     */
    @NotNull
    @Contract(value = "_ -> new", pure = true)
    public SourceLimits withMaxTotalLength(@Range(from = 1, to = Long.MAX_VALUE) final long maxTotalLength) {
        return new SourceLimits(this.maxUnits, this.maxAllocatedIds, this.maxUnitLength, maxTotalLength,
                this.maxIncludeDepth, this.maxExpansionDepth);
    }

    /**
     * Returns a copy with a different include-depth maximum.
     *
     * @param maxIncludeDepth the new maximum in {@code [1, 4096]}
     * @return a new validated limit set
     * @throws IllegalArgumentException if {@code maxIncludeDepth} lies outside {@code [1, 4096]}
     */
    @NotNull
    @Contract(value = "_ -> new", pure = true)
    public SourceLimits withMaxIncludeDepth(@Range(from = 1, to = 4_096) final int maxIncludeDepth) {
        return new SourceLimits(this.maxUnits, this.maxAllocatedIds, this.maxUnitLength, this.maxTotalLength,
                maxIncludeDepth, this.maxExpansionDepth);
    }

    /**
     * Returns a copy with a different expansion-depth maximum.
     *
     * @param maxExpansionDepth the new maximum in {@code [1, 4096]}
     * @return a new validated limit set
     * @throws IllegalArgumentException if {@code maxExpansionDepth} lies outside {@code [1, 4096]}
     */
    @NotNull
    @Contract(value = "_ -> new", pure = true)
    public SourceLimits withMaxExpansionDepth(@Range(from = 1, to = 4_096) final int maxExpansionDepth) {
        return new SourceLimits(this.maxUnits, this.maxAllocatedIds, this.maxUnitLength, this.maxTotalLength,
                this.maxIncludeDepth, maxExpansionDepth);
    }

    /**
     * Rejects a non-positive integer component with its stable component name.
     *
     * @param name the record component name
     * @param value the proposed value
     * @throws IllegalArgumentException if {@code value} is less than one
     */
    private static void requirePositive(@NotNull final String name, final int value) {
        if (value < 1) {
            throw new IllegalArgumentException(name + " must be at least 1: " + value);
        }
    }

    /**
     * Rejects a non-positive long component with its stable component name.
     *
     * @param name the record component name
     * @param value the proposed value
     * @throws IllegalArgumentException if {@code value} is less than one
     */
    private static void requirePositive(@NotNull final String name, final long value) {
        if (value < 1L) {
            throw new IllegalArgumentException(name + " must be at least 1: " + value);
        }
    }

    /**
     * Enforces the finite depth range used by iterative ancestry operations.
     *
     * @param name the record component name
     * @param value the proposed depth
     * @throws IllegalArgumentException if {@code value} lies outside {@code [1, 4096]}
     */
    private static void requireDepth(@NotNull final String name, final int value) {
        if (value < 1 || value > 4_096) {
            throw new IllegalArgumentException(name + " must be in [1, 4096]: " + value);
        }
    }
}
