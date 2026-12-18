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

package de.splatgames.aether.nodes.json;

import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Range;

import java.util.Objects;

/**
 * Configures finite resource bounds and duplicate-name handling for JSON reading.
 *
 * <h2>Usage</h2>
 * <!-- @formatter:off -->
 * {@snippet lang=java id=jsonLimits :
 * final JsonLimits limits = JsonLimits.defaults()
 *         .withMaxDepth(128)
 *         .withMaxLength(1_048_576)
 *         .withDuplicateKeys(DuplicateKeyPolicy.LAST_WINS);
 * final JsonValue value = Json.read("{\"mode\":\"fast\",\"mode\":\"safe\"}", limits).valueOrThrow();
 * return Json.write(value);
 * }
 * <!-- @formatter:on -->
 *
 * <h2>Defaults</h2>
 * Text is limited to {@value #DEFAULT_MAX_LENGTH} UTF-16 units, nesting to {@value #DEFAULT_MAX_DEPTH} open arrays and
 * objects, and one number lexeme to {@value #DEFAULT_MAX_NUMBER_LENGTH} characters. Duplicate decoded names are
 * rejected.
 * Text and number overflow report {@code AN0927}; nesting overflow reports {@code AN0926}; a duplicate reports
 * {@code AN0924}. Scalar documents have depth zero.
 *
 * <h2>Cost and thread safety</h2>
 * A string has no separate bound because the total-text limit bounds its decoded work. The reader rejects an oversized
 * Java string in constant time and scans at most one unit beyond a number limit. Instances are immutable and
 * thread-safe;
 * each wither returns a new instance except {@link #defaults()}, which returns a shared value.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see JsonReader
 */
public final class JsonLimits {

    /**
     * Default maximum open-container depth.
     */
    public static final int DEFAULT_MAX_DEPTH = 512;

    /**
     * Default maximum JSON text length in UTF-16 units.
     */
    public static final int DEFAULT_MAX_LENGTH = 67_108_864;

    /**
     * Default maximum number lexeme length.
     */
    public static final int DEFAULT_MAX_NUMBER_LENGTH = 1_024;

    /**
     * Hard maximum configurable nesting depth.
     */
    public static final int MAX_DEPTH = 100_000;

    /**
     * Hard maximum configurable number lexeme length.
     */
    public static final int MAX_NUMBER_LENGTH = 100_000;

    /**
     * Shared default configuration.
     */
    private static final JsonLimits DEFAULTS = new JsonLimits(
            DEFAULT_MAX_DEPTH,
            DEFAULT_MAX_LENGTH,
            DEFAULT_MAX_NUMBER_LENGTH,
            DuplicateKeyPolicy.REJECT);

    /**
     * Configured nesting depth.
     */
    private final int maxDepth;

    /**
     * Configured UTF-16 text length.
     */
    private final int maxLength;

    /**
     * Configured number-run length.
     */
    private final int maxNumberLength;

    /**
     * Configured decoded-name policy.
     */
    @NotNull
    private final DuplicateKeyPolicy duplicateKeys;

    /**
     * Creates one already validated immutable configuration.
     *
     * @param maxDepth maximum open-container depth
     * @param maxLength maximum text length
     * @param maxNumberLength maximum one-number run length
     * @param duplicateKeys decoded duplicate-name policy
     */
    private JsonLimits(final int maxDepth,
            final int maxLength,
            final int maxNumberLength,
            @NotNull final DuplicateKeyPolicy duplicateKeys) {
        this.maxDepth = maxDepth;
        this.maxLength = maxLength;
        this.maxNumberLength = maxNumberLength;
        this.duplicateKeys = duplicateKeys;
    }

    /**
     * Returns the shared default limits.
     *
     * @return the default immutable configuration by identity
     */
    @NotNull
    @Contract(pure = true)
    public static JsonLimits defaults() {
        return DEFAULTS;
    }

    /**
     * Returns a copy with a different open-container depth bound.
     *
     * @param depth the maximum depth from 1 through {@value #MAX_DEPTH}
     * @return a new immutable configuration
     * @throws IllegalArgumentException if {@code depth} lies outside the documented range
     */
    @NotNull
    @Contract(value = "_ -> new", pure = true)
    public JsonLimits withMaxDepth(@Range(from = 1, to = MAX_DEPTH) final int depth) {
        requireRange("depth", depth, 1, MAX_DEPTH);
        return new JsonLimits(depth, this.maxLength, this.maxNumberLength, this.duplicateKeys);
    }

    /**
     * Returns a copy with a different complete-text bound.
     *
     * @param chars the maximum UTF-16 unit count from zero through {@link Integer#MAX_VALUE}
     * @return a new immutable configuration
     * @throws IllegalArgumentException if {@code chars} is negative
     */
    @NotNull
    @Contract(value = "_ -> new", pure = true)
    public JsonLimits withMaxLength(@Range(from = 0, to = Integer.MAX_VALUE) final int chars) {
        requireRange("chars", chars, 0, Integer.MAX_VALUE);
        return new JsonLimits(this.maxDepth, chars, this.maxNumberLength, this.duplicateKeys);
    }

    /**
     * Returns a copy with a different one-number character bound.
     *
     * @param chars the maximum run length from 1 through {@value #MAX_NUMBER_LENGTH}
     * @return a new immutable configuration
     * @throws IllegalArgumentException if {@code chars} lies outside the documented range
     */
    @NotNull
    @Contract(value = "_ -> new", pure = true)
    public JsonLimits withMaxNumberLength(@Range(from = 1, to = MAX_NUMBER_LENGTH) final int chars) {
        requireRange("chars", chars, 1, MAX_NUMBER_LENGTH);
        return new JsonLimits(this.maxDepth, this.maxLength, chars, this.duplicateKeys);
    }

    /**
     * Returns a copy with a different decoded duplicate-name policy.
     *
     * @param policy the policy applied independently to each object
     * @return a new immutable configuration
     * @throws NullPointerException if {@code policy} is {@code null}
     */
    @NotNull
    @Contract(value = "_ -> new", pure = true)
    public JsonLimits withDuplicateKeys(@NotNull final DuplicateKeyPolicy policy) {
        return new JsonLimits(
                this.maxDepth,
                this.maxLength,
                this.maxNumberLength,
                Objects.requireNonNull(policy, "policy"));
    }

    /**
     * Returns the maximum number of simultaneously open arrays and objects.
     *
     * @return a value from 1 through {@value #MAX_DEPTH}
     */
    @Contract(pure = true)
    public int maxDepth() {
        return this.maxDepth;
    }

    /**
     * Returns the maximum complete input length in UTF-16 units.
     *
     * @return a non-negative character bound
     */
    @Contract(pure = true)
    public int maxLength() {
        return this.maxLength;
    }

    /**
     * Returns the maximum maximal number-character run length.
     *
     * @return a value from 1 through {@value #MAX_NUMBER_LENGTH}
     */
    @Contract(pure = true)
    public int maxNumberLength() {
        return this.maxNumberLength;
    }

    /**
     * Returns the decoded duplicate-name policy.
     *
     * @return the non-null policy applied to every object
     */
    @NotNull
    @Contract(pure = true)
    public DuplicateKeyPolicy duplicateKeys() {
        return this.duplicateKeys;
    }

    /**
     * Compares every configured limit and duplicate policy.
     *
     * @param other the candidate value
     * @return {@code true} for identical configurations
     */
    @Override
    public boolean equals(@Nullable final Object other) {
        return this == other || other instanceof JsonLimits limits
                && this.maxDepth == limits.maxDepth
                && this.maxLength == limits.maxLength
                && this.maxNumberLength == limits.maxNumberLength
                && this.duplicateKeys == limits.duplicateKeys;
    }

    /**
     * Computes a deterministic hash without the enum's identity hash.
     *
     * @return a hash of all configured values
     */
    @Override
    public int hashCode() {
        return Objects.hash(this.maxDepth, this.maxLength, this.maxNumberLength, this.duplicateKeys.ordinal());
    }

    /**
     * Returns a bounded field-by-field configuration description.
     *
     * @return the stable configuration text
     */
    @NotNull
    @Override
    public String toString() {
        return "JsonLimits[maxDepth=" + this.maxDepth + ", maxLength=" + this.maxLength + ", maxNumberLength="
                + this.maxNumberLength + ", duplicateKeys=" + this.duplicateKeys + ']';
    }

    /**
     * Validates one inclusive integer range with an actionable parameter name.
     *
     * @param name the public parameter name
     * @param value the candidate value
     * @param minimum the inclusive minimum
     * @param maximum the inclusive maximum
     * @throws IllegalArgumentException if {@code value} lies outside the range
     */
    private static void requireRange(@NotNull final String name,
            final int value,
            final int minimum,
            final int maximum) {
        if (value < minimum || value > maximum) {
            throw new IllegalArgumentException(
                    name + " must be between " + minimum + " and " + maximum + ", but was " + value);
        }
    }
}
