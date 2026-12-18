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

package de.splatgames.aether.nodes.preprocess;

import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Range;

/**
 * Defines the finite resource limits of one preprocessing run.
 *
 * <h2>Contract</h2>
 * Every limit is positive; no component has an unlimited sentinel. Steps count macro expansions, directive executions,
 * and include entries. Output is counted once at the final sink: tokens for token preprocessing and UTF-16 characters
 * for text preprocessing. The per-invocation output limit applies to output in an expansion's own source unit.
 * Expansion depth includes argument pre-expansion nesting. Include depth counts entered resources, and conditional
 * nesting counts active and inactive conditional levels. An engine reports step, total-output, per-invocation-output,
 * and expansion-depth limits as {@code AN0480}, {@code AN0481}, {@code AN0482}, and {@code AN0483}, respectively.
 * Conditional nesting uses {@code AN0424}, reported once per run; nested groups beyond the limit are skipped until
 * balanced.
 *
 * <h2>Thread safety</h2>
 * Instances are immutable and thread-safe.
 *
 * @param maxSteps the maximum expansion, directive, and include-entry steps
 * @param maxOutputTokens the maximum tokens accepted by the final token output sink
 * @param maxOutputChars the maximum UTF-16 characters accepted by the final text output sink
 * @param maxOutputPerInvocation the maximum output produced by one macro invocation
 * @param maxExpansionDepth the maximum nested expansion depth
 * @param maxIncludeDepth the maximum entered include depth
 * @param maxConditionalNesting the maximum conditional nesting depth
 * @author Erik Pförtner
 * @since 0.1.0
 */
public record PreprocessLimits(@Range(from = 1, to = Long.MAX_VALUE) long maxSteps,
        @Range(from = 1, to = Long.MAX_VALUE) long maxOutputTokens,
        @Range(from = 1, to = Integer.MAX_VALUE) int maxOutputChars,
        @Range(from = 1, to = Integer.MAX_VALUE) int maxOutputPerInvocation,
        @Range(from = 1, to = 4_096) int maxExpansionDepth,
        @Range(from = 1, to = 4_096) int maxIncludeDepth,
        @Range(from = 1, to = 65_536) int maxConditionalNesting) {

    /**
     * The largest expansion depth accepted by the constructor.
     */
    public static final int MAX_EXPANSION_DEPTH = 4_096;

    /**
     * The largest include depth accepted by the constructor.
     */
    public static final int MAX_INCLUDE_DEPTH = 4_096;

    /**
     * The largest conditional nesting depth accepted by the constructor.
     */
    public static final int MAX_CONDITIONAL_NESTING = 65_536;

    /**
     * Stores the shared finite defaults.
     */
    private static final PreprocessLimits DEFAULTS = new PreprocessLimits(
            10_000_000L,
            16_777_216L,
            67_108_864,
            2_097_152,
            256,
            200,
            512);

    /**
     * Validates that every limit is positive and that bounded depth values remain within their hard maxima.
     *
     * @throws IllegalArgumentException if any component is outside its documented range
     */
    @SuppressWarnings("RequireJavadocComplete")
    public PreprocessLimits {
        requireBetween("maxSteps", maxSteps, Long.MAX_VALUE);
        requireBetween("maxOutputTokens", maxOutputTokens, Long.MAX_VALUE);
        requireBetween("maxOutputChars", maxOutputChars, Integer.MAX_VALUE);
        requireBetween("maxOutputPerInvocation", maxOutputPerInvocation, Integer.MAX_VALUE);
        requireBetween("maxExpansionDepth", maxExpansionDepth, MAX_EXPANSION_DEPTH);
        requireBetween("maxIncludeDepth", maxIncludeDepth, MAX_INCLUDE_DEPTH);
        requireBetween("maxConditionalNesting", maxConditionalNesting, MAX_CONDITIONAL_NESTING);
    }

    /**
     * Returns the shared finite defaults.
     *
     * @return limits of 10,000,000 steps, 16,777,216 tokens, 67,108,864 characters, 2,097,152 output units per
     *         invocation, expansion depth 256, include depth 200, and conditional nesting 512
     */
    @NotNull
    @Contract(pure = true)
    public static PreprocessLimits defaults() {
        return DEFAULTS;
    }

    /**
     * Returns an independent value with a different step limit.
     *
     * @param value the positive maximum number of steps
     * @return a new limit value
     * @throws IllegalArgumentException if {@code value} is less than one
     */
    @NotNull
    @Contract(value = "_ -> new", pure = true)
    public PreprocessLimits withMaxSteps(@Range(from = 1, to = Long.MAX_VALUE) final long value) {
        return new PreprocessLimits(value, this.maxOutputTokens, this.maxOutputChars, this.maxOutputPerInvocation,
                this.maxExpansionDepth, this.maxIncludeDepth, this.maxConditionalNesting);
    }

    /**
     * Returns an independent value with a different token-output limit.
     *
     * @param value the positive maximum token count
     * @return a new limit value
     * @throws IllegalArgumentException if {@code value} is less than one
     */
    @NotNull
    @Contract(value = "_ -> new", pure = true)
    public PreprocessLimits withMaxOutputTokens(@Range(from = 1, to = Long.MAX_VALUE) final long value) {
        return new PreprocessLimits(this.maxSteps, value, this.maxOutputChars, this.maxOutputPerInvocation,
                this.maxExpansionDepth, this.maxIncludeDepth, this.maxConditionalNesting);
    }

    /**
     * Returns an independent value with a different character-output limit.
     *
     * @param value the positive maximum UTF-16 character count
     * @return a new limit value
     * @throws IllegalArgumentException if {@code value} is less than one
     */
    @NotNull
    @Contract(value = "_ -> new", pure = true)
    public PreprocessLimits withMaxOutputChars(@Range(from = 1, to = Integer.MAX_VALUE) final int value) {
        return new PreprocessLimits(this.maxSteps, this.maxOutputTokens, value, this.maxOutputPerInvocation,
                this.maxExpansionDepth, this.maxIncludeDepth, this.maxConditionalNesting);
    }

    /**
     * Returns an independent value with a different per-invocation output limit.
     *
     * @param value the positive maximum output count of one invocation
     * @return a new limit value
     * @throws IllegalArgumentException if {@code value} is less than one
     */
    @NotNull
    @Contract(value = "_ -> new", pure = true)
    public PreprocessLimits withMaxOutputPerInvocation(
            @Range(from = 1, to = Integer.MAX_VALUE) final int value) {
        return new PreprocessLimits(this.maxSteps, this.maxOutputTokens, this.maxOutputChars, value,
                this.maxExpansionDepth, this.maxIncludeDepth, this.maxConditionalNesting);
    }

    /**
     * Returns an independent value with a different expansion-depth limit.
     *
     * @param value the maximum depth from one through {@link #MAX_EXPANSION_DEPTH}
     * @return a new limit value
     * @throws IllegalArgumentException if {@code value} is outside the documented range
     */
    @NotNull
    @Contract(value = "_ -> new", pure = true)
    public PreprocessLimits withMaxExpansionDepth(
            @Range(from = 1, to = MAX_EXPANSION_DEPTH) final int value) {
        return new PreprocessLimits(this.maxSteps, this.maxOutputTokens, this.maxOutputChars,
                this.maxOutputPerInvocation, value, this.maxIncludeDepth, this.maxConditionalNesting);
    }

    /**
     * Returns an independent value with a different include-depth limit.
     *
     * @param value the maximum depth from one through {@link #MAX_INCLUDE_DEPTH}
     * @return a new limit value
     * @throws IllegalArgumentException if {@code value} is outside the documented range
     */
    @NotNull
    @Contract(value = "_ -> new", pure = true)
    public PreprocessLimits withMaxIncludeDepth(@Range(from = 1, to = MAX_INCLUDE_DEPTH) final int value) {
        return new PreprocessLimits(this.maxSteps, this.maxOutputTokens, this.maxOutputChars,
                this.maxOutputPerInvocation, this.maxExpansionDepth, value, this.maxConditionalNesting);
    }

    /**
     * Returns an independent value with a different conditional-nesting limit.
     *
     * @param value the maximum depth from one through {@link #MAX_CONDITIONAL_NESTING}
     * @return a new limit value
     * @throws IllegalArgumentException if {@code value} is outside the documented range
     */
    @NotNull
    @Contract(value = "_ -> new", pure = true)
    public PreprocessLimits withMaxConditionalNesting(
            @Range(from = 1, to = MAX_CONDITIONAL_NESTING) final int value) {
        return new PreprocessLimits(this.maxSteps, this.maxOutputTokens, this.maxOutputChars,
                this.maxOutputPerInvocation, this.maxExpansionDepth, this.maxIncludeDepth, value);
    }

    /**
     * Rejects a non-positive value or one above its hard maximum.
     *
     * @param name the component name used in the failure message
     * @param value the proposed value
     * @param maximum the inclusive hard maximum
     * @throws IllegalArgumentException if {@code value} is outside {@code 1..maximum}
     */
    private static void requireBetween(@NotNull final String name, final long value, final long maximum) {
        if (value < 1L || value > maximum) {
            throw new IllegalArgumentException(name + " must be between 1 and " + maximum + ", got " + value);
        }
    }
}
