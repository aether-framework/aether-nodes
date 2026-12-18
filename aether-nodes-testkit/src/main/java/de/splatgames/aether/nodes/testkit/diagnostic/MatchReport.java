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

import de.splatgames.aether.nodes.diagnostic.Diagnostic;
import de.splatgames.aether.nodes.diagnostic.DiagnosticList;
import de.splatgames.aether.nodes.diagnostic.NoteKind;
import de.splatgames.aether.nodes.diagnostic.render.RawRenderer;
import de.splatgames.aether.nodes.source.SourceMap;
import de.splatgames.aether.nodes.testkit.internal.VisibleText;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Objects;

/**
 * Formats bounded diagnostic-expectation failures independently of candidate selection.
 *
 * <p>Every section follows the already stable expectation or source order. User-controlled text is escaped before it
 * enters a one-line entry, and the raw appendix is capped before invoking the renderer.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class MatchReport {

    /**
     * Prevents helper instantiation.
     */
    private MatchReport() {
    }

    /**
     * Creates one complete deterministic mismatch report.
     *
     * @param unitName unit-under-test name, or {@code null} for fixture-wide matching
     * @param result completed match result
     * @param sources source-map lineage for raw rendering
     * @return newline-terminated mismatch text
     * @throws NullPointerException if {@code result} or {@code sources} is {@code null}
     */
    @NotNull
    @Contract(pure = true)
    static String format(@Nullable final String unitName, @NotNull final DiagnosticMatcher.Result result,
                         @NotNull final SourceMap sources) {
        Objects.requireNonNull(result, "result");
        Objects.requireNonNull(sources, "sources");
        final StringBuilder report = new StringBuilder("diagnostic expectations not met");
        if (unitName != null) {
            report.append(" in ").append(unitName);
        }
        report.append('\n');
        if (!result.missing().isEmpty()) {
            report.append("missing:\n");
            appendExpected(report, result.missing());
        }
        if (!result.unexpected().isEmpty()) {
            report.append("unexpected:\n");
            appendActual(report, result.unexpected());
        }
        report.append("actual diagnostics:\n");
        final int renderedCount = Math.min(result.actuals().size(),
                DiagnosticExpectations.MAX_REPORTED_DIAGNOSTICS);
        final List<Diagnostic> rendered = new ArrayList<>(renderedCount);
        for (int index = 0; index < renderedCount; index++) {
            rendered.add(result.actuals().get(index).diagnostic());
        }
        report.append(RawRenderer.standard().renderToString(DiagnosticList.of(rendered), sources));
        if (result.actuals().size() > renderedCount) {
            report.append("... and ").append(result.actuals().size() - renderedCount)
                    .append(" more diagnostics\n");
        }
        return report.toString();
    }

    /**
     * Appends capped expected entries and their children.
     *
     * @param report destination builder
     * @param entries missing expectations
     */
    private static void appendExpected(@NotNull final StringBuilder report,
                                       @NotNull final List<ExpectedDiagnostic> entries) {
        final int count = Math.min(entries.size(), DiagnosticExpectations.MAX_REPORTED_ENTRIES);
        for (int index = 0; index < count; index++) {
            final ExpectedDiagnostic expected = entries.get(index);
            report.append("  ").append(expected.locationText()).append(' ')
                    .append(severity(expected.severity().name())).append(code(expected.code()))
                    .append(" \"").append(VisibleText.escape(expected.substring())).append("\"\n");
            for (final ExpectedDiagnostic child : expected.children()) {
                final String kind = child.severity() == de.splatgames.aether.nodes.diagnostic.Severity.HINT
                        ? "help" : "note";
                report.append("    ").append(kind).append(' ').append(child.locationText())
                        .append(" \"").append(VisibleText.escape(child.substring())).append("\"\n");
            }
        }
        appendMore(report, entries.size(), count);
    }

    /**
     * Appends capped actual entries and their model notes.
     *
     * @param report destination builder
     * @param entries unexpected actuals
     */
    private static void appendActual(@NotNull final StringBuilder report,
                                     @NotNull final List<ActualDiagnostic> entries) {
        final int count = Math.min(entries.size(), DiagnosticExpectations.MAX_REPORTED_ENTRIES);
        for (int index = 0; index < count; index++) {
            final ActualDiagnostic actual = entries.get(index);
            final Diagnostic diagnostic = actual.diagnostic();
            report.append("  ").append(location(actual.location())).append(' ')
                    .append(severity(diagnostic.severity().name()))
                    .append(code(diagnostic.code() == null ? null : diagnostic.code().id()))
                    .append(" \"").append(VisibleText.escape(diagnostic.message().toPlainString())).append("\"\n");
            for (final ActualDiagnostic.ActualNote note : actual.notes()) {
                report.append("    ").append(note.kind() == NoteKind.HELP ? "help" : "note")
                        .append(' ').append(location(note.location()))
                        .append(" \"").append(VisibleText.escape(note.message())).append("\"\n");
            }
        }
        appendMore(report, entries.size(), count);
    }

    /**
     * Appends the omitted-entry count when a section exceeded its cap.
     *
     * @param report destination builder
     * @param total complete entry count
     * @param shown emitted entry count
     */
    private static void appendMore(@NotNull final StringBuilder report, final int total, final int shown) {
        if (total > shown) {
            report.append("  ... and ").append(total - shown).append(" more\n");
        }
    }

    /**
     * Renders a resolved location without consulting a line map.
     *
     * @param location resolved location
     * @return exact, invalid or absent location text
     */
    @NotNull
    private static String location(@NotNull final ActualDiagnostic.Location location) {
        return switch (location.placement()) {
            case NONE -> "<none>";
            case INVALID -> location.unitName() + ":(invalid span "
                    + location.display().start() + ".." + location.display().end() + ")";
            case LOCATED -> location.unitName() + ":" + location.startLine() + ":" + location.startColumn()
                    + "-" + location.endLine() + ":" + location.endColumn();
        };
    }

    /**
     * Renders a severity enum name with locale-independent lower casing.
     *
     * @param name enum constant name
     * @return lower-case report spelling
     */
    @NotNull
    private static String severity(@NotNull final String name) {
        return name.toLowerCase(Locale.ROOT);
    }

    /**
     * Renders an optional code suffix.
     *
     * @param code code id, or {@code null}
     * @return empty text or a bracketed code
     */
    @NotNull
    private static String code(@Nullable final String code) {
        return code == null ? "" : "[" + code + "]";
    }
}
