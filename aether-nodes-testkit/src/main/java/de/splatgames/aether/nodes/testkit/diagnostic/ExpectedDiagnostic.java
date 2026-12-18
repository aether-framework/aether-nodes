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
import de.splatgames.aether.nodes.source.SourceId;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/**
 * Normalizes parsed-text and fixture expectations for one matching engine.
 *
 * <p>The preformatted location contains only deterministic source coordinates; messages remain separate so the report
 * can escape them exactly once. Children are immutable and normally one level deep.
 *
 * @param severity expected effective severity
 * @param code expected code id or {@code null}
 * @param substring required plain-message substring
 * @param location location matching rule
 * @param children expected note and help children
 * @param fileLabel source name used in reports
 * @param locationText complete expected location rendering
 * @param sourceLine one-based annotation line when available, or zero for parsed-text expectations
 * @author Erik Pförtner
 * @since 0.1.0
 */
record ExpectedDiagnostic(@NotNull Severity severity,
        @Nullable String code,
        @NotNull String substring,
        @NotNull LocationRule location,
        @NotNull List<ExpectedDiagnostic> children,
        @NotNull String fileLabel,
        @NotNull String locationText,
        int sourceLine) {

    /**
     * Validates and freezes normalized fields.
     *
     * @throws NullPointerException if a required component or child is {@code null}
     * @throws IllegalArgumentException if {@code sourceLine} is negative
     */
    @SuppressWarnings("RequireJavadocComplete")
    ExpectedDiagnostic {
        Objects.requireNonNull(severity, "severity");
        Objects.requireNonNull(substring, "substring");
        Objects.requireNonNull(location, "location");
        children = List.copyOf(Objects.requireNonNull(children, "children"));
        Objects.requireNonNull(fileLabel, "fileLabel");
        Objects.requireNonNull(locationText, "locationText");
        if (sourceLine < 0) {
            throw new IllegalArgumentException("sourceLine must not be negative: " + sourceLine);
        }
    }

    /**
     * Converts one public parsed expectation and its children for a concrete source unit.
     *
     * @param expectation public expectation
     * @param units allowed source units
     * @param fileLabel source name used in reports
     * @return immutable normalized expectation
     * @throws NullPointerException if an argument or unit is {@code null}
     */
    @NotNull
    @Contract(value = "_, _, _ -> new", pure = true)
    static ExpectedDiagnostic fromParsed(@NotNull final DiagnosticExpectation expectation,
            @NotNull final List<SourceId> units,
            @NotNull final String fileLabel) {
        Objects.requireNonNull(expectation, "expectation");
        final List<SourceId> copiedUnits = List.copyOf(Objects.requireNonNull(units, "units"));
        Objects.requireNonNull(fileLabel, "fileLabel");
        final List<ExpectedDiagnostic> children = new ArrayList<>(expectation.children().size());
        for (final DiagnosticExpectation child : expectation.children()) {
            children.add(fromParsedValue(child, copiedUnits, fileLabel, List.of()));
        }
        return fromParsedValue(expectation, copiedUnits, fileLabel, children);
    }

    /**
     * Converts one parsed value without traversing its child list.
     *
     * <p>Diagnostic notes have no nested-note model. Programmatically constructed grandchildren remain legal public
     * values but impose no additional matching constraint, just as the matcher inspects one model-note level.
     *
     * @param expectation public expectation value
     * @param units allowed source units
     * @param fileLabel source name used in reports
     * @param children already normalized immediate children
     * @return normalized expectation
     */
    @NotNull
    private static ExpectedDiagnostic fromParsedValue(@NotNull final DiagnosticExpectation expectation,
            @NotNull final List<SourceId> units,
            @NotNull final String fileLabel,
            @NotNull final List<ExpectedDiagnostic> children) {
        final LocationRule rule = switch (expectation.marker()) {
            case ANYWHERE -> new LocationRule.AnyLocation();
            case LINE -> new LocationRule.OnLine(units, expectation.line());
            case CARETS, EXPLICIT -> new LocationRule.AtLine(units, expectation.line(),
                    expectation.startColumn(), expectation.endLine(), expectation.endColumn());
            case EMPTY -> new LocationRule.AtLine(units, expectation.line(), expectation.startColumn(),
                    expectation.endLine(), expectation.endColumn(), true);
        };
        final String locationText = switch (expectation.marker()) {
            case ANYWHERE -> "<none>";
            case LINE -> fileLabel + ":" + expectation.line() + ":*";
            case CARETS, EMPTY, EXPLICIT -> fileLabel + ":" + expectation.line() + ":"
                    + expectation.startColumn() + "-" + expectation.endLine() + ":" + expectation.endColumn();
        };
        return new ExpectedDiagnostic(expectation.severity(), expectation.code(), expectation.messageSubstring(),
                rule, children, fileLabel, locationText, 0);
    }
}
