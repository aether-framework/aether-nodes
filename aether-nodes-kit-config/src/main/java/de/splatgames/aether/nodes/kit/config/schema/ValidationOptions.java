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

package de.splatgames.aether.nodes.kit.config.schema;

import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.Objects;

/**
 * Configures unknown-path handling and unavailable-value reporting for one schema-validation run.
 *
 * <p>The exhaustive and partial factories accept unknown or unforced deferred values silently. A copy with
 * {@link UnknownValues#REPORT} emits informational diagnostic {@code AN1045} for each unpoisoned value that could not
 * be type-checked. Poisoned unknown values remain silent because an earlier error already explains them.
 *
 * <p>Instances are immutable and thread-safe. Both copy methods always create a distinct object, including when the
 * selected setting is unchanged.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see ConfigSchema#validate(de.splatgames.aether.nodes.kit.config.ResolvedConfig, ValidationOptions)
 */
public final class ValidationOptions {

    /**
     * Shared exhaustive options accepting unknown values silently.
     */
    @NotNull
    private static final ValidationOptions EXHAUSTIVE =
            new ValidationOptions(ValidationMode.EXHAUSTIVE, UnknownValues.ACCEPT);

    /**
     * Shared partial options accepting unknown values silently.
     */
    @NotNull
    private static final ValidationOptions PARTIAL =
            new ValidationOptions(ValidationMode.PARTIAL, UnknownValues.ACCEPT);

    /**
     * Path-handling mode.
     */
    @NotNull
    private final ValidationMode mode;

    /**
     * Unavailable-value reporting policy.
     */
    @NotNull
    private final UnknownValues unknownValues;

    /**
     * Creates one validated immutable option set.
     *
     * @param mode path-handling mode
     * @param unknownValues unavailable-value policy
     */
    private ValidationOptions(@NotNull final ValidationMode mode,
            @NotNull final UnknownValues unknownValues
    ) {
        this.mode = mode;
        this.unknownValues = unknownValues;
    }

    /**
     * Returns shared exhaustive options that accept unavailable values silently.
     *
     * @return the shared {@code EXHAUSTIVE, ACCEPT} options
     */
    @Contract(pure = true)
    @NotNull
    public static ValidationOptions exhaustive() {
        return EXHAUSTIVE;
    }

    /**
     * Returns shared partial options that preserve undescribed paths and accept unavailable values silently.
     *
     * @return the shared {@code PARTIAL, ACCEPT} options
     */
    @Contract(pure = true)
    @NotNull
    public static ValidationOptions partial() {
        return PARTIAL;
    }

    /**
     * Copies the options with another unavailable-value policy.
     *
     * @param policy the replacement policy
     * @return a distinct immutable option set
     * @throws NullPointerException if {@code policy} is {@code null}
     */
    @Contract(value = "_ -> new", pure = true)
    @NotNull
    public ValidationOptions withUnknownValues(@NotNull final UnknownValues policy) {
        return new ValidationOptions(this.mode, Objects.requireNonNull(policy, "policy"));
    }

    /**
     * Copies the options with another path-handling mode.
     *
     * @param mode the replacement mode
     * @return a distinct immutable option set
     * @throws NullPointerException if {@code mode} is {@code null}
     */
    @Contract(value = "_ -> new", pure = true)
    @NotNull
    public ValidationOptions withMode(@NotNull final ValidationMode mode) {
        return new ValidationOptions(Objects.requireNonNull(mode, "mode"), this.unknownValues);
    }

    /**
     * Returns how undescribed resolved paths are handled.
     *
     * @return the exhaustive or partial mode
     */
    @Contract(pure = true)
    @NotNull
    public ValidationMode mode() {
        return this.mode;
    }

    /**
     * Returns how unavailable values are reported.
     *
     * @return the accept or report policy
     */
    @Contract(pure = true)
    @NotNull
    public UnknownValues unknownValues() {
        return this.unknownValues;
    }

    /**
     * Compares both frozen option values.
     *
     * @param other the candidate value
     * @return {@code true} when both settings are equal
     */
    @Override
    @Contract(value = "null -> false", pure = true)
    public boolean equals(@Nullable final Object other) {
        return this == other || other instanceof final ValidationOptions options
                && this.mode == options.mode && this.unknownValues == options.unknownValues;
    }

    /**
     * Returns a deterministic hash based on enum declaration order.
     *
     * @return the structural options hash
     */
    @Override
    @Contract(pure = true)
    public int hashCode() {
        return 31 * this.mode.ordinal() + this.unknownValues.ordinal();
    }

    /**
     * Returns both selected settings in declaration form.
     *
     * @return text such as {@code ValidationOptions[EXHAUSTIVE, ACCEPT]}
     */
    @Override
    @Contract(pure = true)
    @NotNull
    public String toString() {
        return "ValidationOptions[" + this.mode + ", " + this.unknownValues + "]";
    }

    /**
     * Selects whether unavailable values are accepted silently or noted without failing validation.
     *
     * <p>The constant set is frozen; callers may use an exhaustive switch without a {@code default} branch. Constants
     * are immutable and thread-safe.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public enum UnknownValues {
        /**
         * Accepts unknown and deferred values without a diagnostic.
         */
        ACCEPT,
        /**
         * Emits informational diagnostic {@code AN1045} for each unpoisoned unavailable value.
         */
        REPORT
    }
}
