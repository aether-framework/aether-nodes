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

import de.splatgames.aether.nodes.diagnostic.DiagnosticList;
import de.splatgames.aether.nodes.kit.config.ResolvedConfig;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Range;

import java.util.Objects;

/**
 * Holds diagnostics, undescribed remainder state, and the number of entries checked by one validation run.
 *
 * <p>Exhaustive validation always returns an empty remainder using the input configuration's normalizer. Partial
 * validation returns every entry, surviving table marker, and clear record whose path stopped at an undeclared segment.
 * A described entry contributes once to {@link #checkedEntries()} regardless of how many nested values its type checks.
 * For partial validation, the checked count plus {@link ResolvedConfig#size()} of the remainder equals the input size.
 *
 * <p>The following compiled example applies two independent schemas in sequence.
 * <!-- @formatter:off -->
 * {@snippet lang=java id=configSchemaPartial :
 * final ConfigSchema pluginSchema = ConfigSchema.builder()
 *         .key("plugin", ValueTypes.table(TableSchema.builder()
 *                 .additionalKeys(ValueTypes.any())
 *                 .build()))
 *         .build();
 * final ValidationResult pluginResult = pluginSchema.validate(config, ValidationOptions.partial());
 * final ValidationResult coreResult = coreSchema.validate(pluginResult.remainder());
 * // pluginResult.remainder().find(ConfigPath.of("server", "port")) -> present
 * // coreResult.hasErrors()                                         -> false
 * }
 * <!-- @formatter:on -->
 *
 * <p>Instances are immutable and thread-safe. Equality and hashing are structural over all three components.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see ConfigSchema#validate(ResolvedConfig, ValidationOptions)
 */
public final class ValidationResult {

    /**
     * Diagnostics emitted by this validation call.
     */
    @NotNull
    private final DiagnosticList diagnostics;

    /**
     * Undescribed resolved state retained for another schema.
     */
    @NotNull
    private final ResolvedConfig remainder;

    /**
     * Number of top-level resolved entries described by the schema.
     */
    private final int checkedEntries;

    /**
     * Creates one immutable validation result from engine-owned state.
     *
     * @param diagnostics validation diagnostics
     * @param remainder undescribed configuration state
     * @param checkedEntries non-negative described-entry count
     * @throws NullPointerException if {@code diagnostics} or {@code remainder} is {@code null}
     * @throws IllegalArgumentException if {@code checkedEntries} is negative
     */
    ValidationResult(@NotNull final DiagnosticList diagnostics,
            @NotNull final ResolvedConfig remainder,
            final int checkedEntries
    ) {
        this.diagnostics = Objects.requireNonNull(diagnostics, "diagnostics");
        this.remainder = Objects.requireNonNull(remainder, "remainder");
        if (checkedEntries < 0) {
            throw new IllegalArgumentException("checkedEntries must be non-negative, got " + checkedEntries);
        }
        this.checkedEntries = checkedEntries;
    }

    /**
     * Returns diagnostics accepted for this call after reporting policy was applied.
     *
     * @return the immutable ordered diagnostic list
     */
    @Contract(pure = true)
    @NotNull
    public DiagnosticList diagnostics() {
        return this.diagnostics;
    }

    /**
     * Reports whether validation retained an error or bug diagnostic.
     *
     * @return {@code true} when {@link #diagnostics()} contains an error or bug
     */
    @Contract(pure = true)
    public boolean hasErrors() {
        return this.diagnostics.hasErrors();
    }

    /**
     * Returns undescribed configuration state for another schema.
     *
     * @return partial validation's undescribed state, or an empty configuration after exhaustive validation
     */
    @Contract(pure = true)
    @NotNull
    public ResolvedConfig remainder() {
        return this.remainder;
    }

    /**
     * Returns the number of top-level resolved entries described by the schema.
     *
     * @return a non-negative checked-entry count
     */
    @Contract(pure = true)
    public @Range(from = 0, to = Integer.MAX_VALUE) int checkedEntries() {
        return this.checkedEntries;
    }

    /**
     * Compares diagnostics, remainder state, and checked count structurally.
     *
     * @param other the candidate value
     * @return {@code true} when all result components are equal
     */
    @Override
    @Contract(value = "null -> false", pure = true)
    public boolean equals(@Nullable final Object other) {
        return this == other || other instanceof final ValidationResult result
                && this.checkedEntries == result.checkedEntries
                && this.diagnostics.equals(result.diagnostics)
                && this.remainder.equals(result.remainder);
    }

    /**
     * Returns the deterministic structural hash over all result components.
     *
     * @return the structural result hash
     */
    @Override
    @Contract(pure = true)
    public int hashCode() {
        return 31 * (31 * this.diagnostics.hashCode() + this.remainder.hashCode()) + this.checkedEntries;
    }

    /**
     * Returns a bounded summary of diagnostic, checked, and remaining counts.
     *
     * @return text such as {@code ValidationResult[2 diagnostics, 5 checked, 1 remaining]}
     */
    @Override
    @Contract(pure = true)
    @NotNull
    public String toString() {
        final int count = this.diagnostics.size();
        return "ValidationResult[" + count + (count == 1 ? " diagnostic, " : " diagnostics, ")
                + this.checkedEntries + " checked, " + this.remainder.size() + " remaining]";
    }
}
