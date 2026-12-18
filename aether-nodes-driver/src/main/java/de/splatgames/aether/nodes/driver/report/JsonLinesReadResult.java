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

package de.splatgames.aether.nodes.driver.report;

import de.splatgames.aether.nodes.diagnostic.DiagnosticList;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.Objects;

/**
 * Reports diagnostics restored from a JSON Lines stream and every lossy or rejected record count.
 *
 * <p>A result is exact when no diagnostic, location or model information was dropped, no diagnostic record was
 * malformed and every code resolved to its registered identity. Well-formed non-diagnostic records are intentionally
 * skipped and do not make a result inexact.
 *
 * <h2>Thread safety</h2>
 * Results and their diagnostic lists are immutable and thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see JsonLinesDiagnosticReader
 */
public final class JsonLinesReadResult {

    /**
     * Restored diagnostics in stream order.
     */
    @NotNull
    private final DiagnosticList diagnostics;

    /**
     * Diagnostic records dropped because their anchor was unrestorable.
     */
    private final int droppedDiagnostics;

    /**
     * Locations discarded during decoding, including those in a diagnostic later discarded for its anchor.
     */
    private final int droppedLocations;

    /**
     * Content records rejected as malformed.
     */
    private final int malformedRecords;

    /**
     * Well-formed records whose type was not diagnostic.
     */
    private final int skippedRecords;

    /**
     * Valid codes recreated without registered identity.
     */
    private final int adHocCodes;

    /**
     * Creates one immutable read summary.
     *
     * @param diagnostics restored diagnostics
     * @param droppedDiagnostics dropped anchored diagnostic count
     * @param droppedLocations dropped secondary location count
     * @param malformedRecords malformed diagnostic or JSON record count
     * @param skippedRecords well-formed non-diagnostic record count
     * @param adHocCodes recreated unregistered code count
     * @throws NullPointerException if {@code diagnostics} is {@code null}
     * @throws IllegalArgumentException if a count is negative
     */
    JsonLinesReadResult(@NotNull final DiagnosticList diagnostics,
            final int droppedDiagnostics,
            final int droppedLocations,
            final int malformedRecords,
            final int skippedRecords,
            final int adHocCodes) {
        this.diagnostics = Objects.requireNonNull(diagnostics, "diagnostics");
        this.droppedDiagnostics = requireNonNegative(droppedDiagnostics, "droppedDiagnostics");
        this.droppedLocations = requireNonNegative(droppedLocations, "droppedLocations");
        this.malformedRecords = requireNonNegative(malformedRecords, "malformedRecords");
        this.skippedRecords = requireNonNegative(skippedRecords, "skippedRecords");
        this.adHocCodes = requireNonNegative(adHocCodes, "adHocCodes");
    }

    /**
     * Returns diagnostics restored in stream order.
     *
     * @return immutable diagnostic list
     */
    @NotNull
    @Contract(pure = true)
    public DiagnosticList diagnostics() {
        return this.diagnostics;
    }

    /**
     * Returns the number of diagnostic records dropped because their first primary location was unrestorable.
     *
     * @return non-negative dropped diagnostic count
     */
    @Contract(pure = true)
    public int droppedDiagnostics() {
        return this.droppedDiagnostics;
    }

    /**
     * Returns the number of locations dropped during decoding.
     *
     * <p>The count includes secondary locations from a diagnostic that is later dropped because its first primary
     * location is unrestorable. The first unrestorable primary itself contributes only to
     * {@link #droppedDiagnostics()}.
     *
     * @return non-negative dropped location count
     */
    @Contract(pure = true)
    public int droppedLocations() {
        return this.droppedLocations;
    }

    /**
     * Returns the number of malformed, unsupported-version or over-limit records.
     *
     * @return non-negative malformed record count
     */
    @Contract(pure = true)
    public int malformedRecords() {
        return this.malformedRecords;
    }

    /**
     * Returns the number of well-formed records whose {@code type} was not {@code diagnostic}.
     *
     * @return non-negative skipped record count
     */
    @Contract(pure = true)
    public int skippedRecords() {
        return this.skippedRecords;
    }

    /**
     * Returns the number of valid code occurrences recreated without a registered code identity.
     *
     * @return non-negative ad hoc code count
     */
    @Contract(pure = true)
    public int adHocCodes() {
        return this.adHocCodes;
    }

    /**
     * Reports whether all diagnostic information was restored exactly.
     *
     * <p>Skipped non-diagnostic records do not affect this result.
     *
     * @return {@code true} when every count except {@link #skippedRecords()} is zero
     */
    @Contract(pure = true)
    public boolean isExact() {
        return this.droppedDiagnostics == 0
                && this.droppedLocations == 0
                && this.malformedRecords == 0
                && this.adHocCodes == 0;
    }

    /**
     * Compares diagnostics and all counters structurally.
     *
     * @param other candidate value
     * @return {@code true} for equal diagnostics and counters
     */
    @Override
    public boolean equals(@Nullable final Object other) {
        return this == other || other instanceof final JsonLinesReadResult result
                && this.droppedDiagnostics == result.droppedDiagnostics
                && this.droppedLocations == result.droppedLocations
                && this.malformedRecords == result.malformedRecords
                && this.skippedRecords == result.skippedRecords
                && this.adHocCodes == result.adHocCodes
                && this.diagnostics.equals(result.diagnostics);
    }

    /**
     * Returns a deterministic structural hash of diagnostics and all counters.
     *
     * @return deterministic value hash
     */
    @Override
    public int hashCode() {
        int result = this.diagnostics.hashCode();
        result = 31 * result + this.droppedDiagnostics;
        result = 31 * result + this.droppedLocations;
        result = 31 * result + this.malformedRecords;
        result = 31 * result + this.skippedRecords;
        result = 31 * result + this.adHocCodes;
        return result;
    }

    /**
     * Returns a bounded count-only description without diagnostic content.
     *
     * @return diagnostic and outcome counts
     */
    @NotNull
    @Override
    public String toString() {
        return "JsonLinesReadResult[diagnostics=" + this.diagnostics.size()
                + ", droppedDiagnostics=" + this.droppedDiagnostics
                + ", droppedLocations=" + this.droppedLocations
                + ", malformedRecords=" + this.malformedRecords
                + ", skippedRecords=" + this.skippedRecords
                + ", adHocCodes=" + this.adHocCodes + ']';
    }

    /**
     * Validates one internal non-negative counter.
     *
     * @param value candidate count
     * @param name field name for failures
     * @return validated value
     * @throws IllegalArgumentException if {@code value} is negative
     */
    private static int requireNonNegative(final int value, @NotNull final String name) {
        if (value < 0) {
            throw new IllegalArgumentException(name + " must not be negative: " + value);
        }
        return value;
    }
}
