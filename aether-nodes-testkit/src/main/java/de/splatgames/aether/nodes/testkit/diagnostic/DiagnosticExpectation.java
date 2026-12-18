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

package de.splatgames.aether.nodes.testkit.diagnostic;

import de.splatgames.aether.nodes.diagnostic.Severity;
import de.splatgames.aether.nodes.testkit.internal.VisibleText;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Range;
import org.jetbrains.annotations.Unmodifiable;

import java.util.List;
import java.util.Locale;
import java.util.Objects;

/**
 * Describes one expected diagnostic parsed from annotated source text.
 *
 * <p>Lines and columns are one-based, columns count Unicode code points and end columns are exclusive. A child
 * represents a {@code note:} or {@code help:} annotation. Child severities encode their spelling ({@link Severity#INFO}
 * for notes and {@link Severity#HINT} for help), but matching compares neither that encoding nor note kind. Child
 * expectations also never make unmatched top-level info or hint diagnostics exhaustive.
 *
 * <p>Instances are immutable and thread-safe. The child list is defensively copied.
 *
 * @param severity expected effective severity
 * @param code expected diagnostic code id, or {@code null} to accept any code
 * @param messageSubstring required plain-message substring, possibly empty
 * @param marker annotation marker and location rule
 * @param line one-based start line, or zero for {@link Marker#ANYWHERE}
 * @param startColumn one-based start column, or zero when the marker does not use one
 * @param endLine one-based end line, or zero when the marker does not use one
 * @param endColumn one-based exclusive end column, or zero when the marker does not use one
 * @param children note and help expectations in declaration order
 * @author Erik Pförtner
 * @since 0.1.0
 * @see DiagnosticExpectations
 */
public record DiagnosticExpectation(@NotNull Severity severity,
        @Nullable String code,
        @NotNull String messageSubstring,
        @NotNull Marker marker,
        @Range(from = 0, to = Integer.MAX_VALUE) int line,
        @Range(from = 0, to = Integer.MAX_VALUE) int startColumn,
        @Range(from = 0, to = Integer.MAX_VALUE) int endLine,
        @Range(from = 0, to = Integer.MAX_VALUE) int endColumn,
        @NotNull @Unmodifiable List<DiagnosticExpectation> children) {

    /**
     * Validates the location shape and freezes child expectations.
     *
     * @throws NullPointerException if a required component or child is {@code null}
     * @throws IllegalArgumentException if the location numbers do not satisfy the selected marker
     */
    @SuppressWarnings("RequireJavadocComplete")
    public DiagnosticExpectation {
        Objects.requireNonNull(severity, "severity");
        Objects.requireNonNull(messageSubstring, "messageSubstring");
        Objects.requireNonNull(marker, "marker");
        children = List.copyOf(Objects.requireNonNull(children, "children"));
        validate(marker, line, startColumn, endLine, endColumn);
    }

    /**
     * Reports whether matching requires a concrete source location.
     *
     * @return {@code false} only for {@link Marker#ANYWHERE}
     */
    @Contract(pure = true)
    public boolean hasLocation() {
        return this.marker != Marker.ANYWHERE;
    }

    /**
     * Renders the expectation as one deterministic report line without a file prefix.
     *
     * @return one escaped location, severity, optional code and message line
     */
    @Override
    @NotNull
    @Contract(pure = true)
    public String toString() {
        final String location = switch (this.marker) {
            case ANYWHERE -> "<none>";
            case LINE -> this.line + ":*";
            case CARETS, EMPTY, EXPLICIT -> this.line + ":" + this.startColumn + "-"
                    + this.endLine + ":" + this.endColumn;
        };
        final String codeText = this.code == null ? "" : "[" + this.code + "]";
        return location + " " + this.severity.name().toLowerCase(Locale.ROOT) + codeText
                + " \"" + VisibleText.escape(this.messageSubstring) + "\"";
    }

    /**
     * Enforces the marker-specific position contract.
     *
     * @param marker marker selecting the contract
     * @param line proposed start line
     * @param startColumn proposed start column
     * @param endLine proposed end line
     * @param endColumn proposed end column
     * @throws IllegalArgumentException if the numbers are invalid for {@code marker}
     */
    private static void validate(@NotNull final Marker marker, final int line, final int startColumn,
                                 final int endLine, final int endColumn) {
        final boolean valid = switch (marker) {
            case ANYWHERE -> line == 0 && startColumn == 0 && endLine == 0 && endColumn == 0;
            case LINE -> line >= 1 && startColumn == 0 && endLine == 0 && endColumn == 0;
            case EMPTY -> line >= 1 && startColumn >= 1 && endLine == line && endColumn == startColumn;
            case CARETS -> line >= 1 && startColumn >= 1 && endLine == line && endColumn > startColumn;
            case EXPLICIT -> line >= 1 && startColumn >= 1 && endLine >= line && endColumn >= 1
                    && (endLine != line || endColumn >= startColumn);
        };
        if (!valid) {
            throw new IllegalArgumentException("invalid " + marker + " location: line=" + line
                    + ", startColumn=" + startColumn + ", endLine=" + endLine
                    + ", endColumn=" + endColumn);
        }
    }

    /**
     * Selects the location syntax used by an expectation.
     *
     * <p>The constant set is frozen so exhaustive switches remain source and binary compatible.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public enum Marker {

        /**
         * A run of one or more carets requiring one exact non-empty single-line range.
         */
        CARETS,

        /**
         * A vertical bar requiring one exact empty range.
         */
        EMPTY,

        /**
         * A tilde requiring only the diagnostic's start line.
         */
        LINE,

        /**
         * A question-marked tilde accepting every location, including no or invalid location.
         */
        ANYWHERE,

        /**
         * An explicit {@code @L:C-L:C} range requiring all four one-based coordinates.
         */
        EXPLICIT
    }
}
