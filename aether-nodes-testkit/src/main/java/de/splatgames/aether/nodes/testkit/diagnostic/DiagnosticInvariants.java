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
import de.splatgames.aether.nodes.diagnostic.Label;
import de.splatgames.aether.nodes.diagnostic.Note;
import de.splatgames.aether.nodes.diagnostic.render.HumanLayout;
import de.splatgames.aether.nodes.diagnostic.render.HumanRenderer;
import de.splatgames.aether.nodes.diagnostic.render.Provenance;
import de.splatgames.aether.nodes.diagnostic.render.RawRenderer;
import de.splatgames.aether.nodes.diagnostic.render.ShortRenderer;
import de.splatgames.aether.nodes.diagnostic.report.Diagnostics;
import de.splatgames.aether.nodes.diagnostic.report.ErrorReported;
import de.splatgames.aether.nodes.diagnostic.suggest.Applicability;
import de.splatgames.aether.nodes.diagnostic.suggest.Suggestion;
import de.splatgames.aether.nodes.diagnostic.suggest.TextEdit;
import de.splatgames.aether.nodes.source.SourceMap;
import de.splatgames.aether.nodes.source.SourceUnit;
import de.splatgames.aether.nodes.source.Span;
import org.jetbrains.annotations.NotNull;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Objects;
import java.util.function.Supplier;

/**
 * Asserts structural, proof-ownership and renderer invariants over diagnostics held by tests.
 *
 * <p>Structural checking visits every label, note label and suggestion edit, collecting violations before failing.
 * Unknown or unmaterialized units are reported without dereferencing text. Span endpoints must lie within text and may
 * not split a surrogate pair or CRLF pair. Every machine-applicable suggestion must map wholly to editable source.
 * The core model already rejects labelled diagnostics without a primary label and normalizes suggestion edits into
 * sorted, non-overlapping order. Structural checking retains those two defensive checks so a future model-boundary
 * regression is reported alongside the other diagnostic invariants.
 *
 * <p>Proof checking catches tokens leaked from discarded speculation or another diagnostics root. Renderer checking
 * runs annotated human, prose, short and raw renderers even after one reports a runtime exception or assertion
 * failure. Human layouts also fail when their stable internal-render-error marker appears because those renderers
 * isolate per-diagnostic exceptions.
 *
 * <h2>Performance and thread safety</h2>
 * Structural and proof checks are linear in held model size apart from suggestion provenance's bounded walks. Renderer
 * checking performs four linear render passes. The utility is stateless and thread-safe and never writes a file.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see DiagnosticExpectations
 */
public final class DiagnosticInvariants {

    /**
     * Maximum structural violations printed before an omission count.
     */
    public static final int MAX_REPORTED_VIOLATIONS = 100;

    /**
     * Stable marker emitted when a human renderer catches a per-diagnostic failure.
     */
    private static final String RENDER_FAILURE =
            "internal error[AN1120]: failed to render a diagnostic: ";

    /**
     * Prevents utility-class instantiation.
     */
    private DiagnosticInvariants() {
    }

    /**
     * Asserts source spans, primary labels, edit ordering and machine-applicable fix mapping.
     *
     * <p>Primary-label and edit-order checks are defensive: ordinary {@link Diagnostic} and {@link Suggestion}
     * construction already enforces them before this assertion receives a model.
     *
     * <p>All violations are sorted by diagnostic index, rule and detail. At most
     * {@value #MAX_REPORTED_VIOLATIONS} are included in the assertion message.
     *
     * @param diagnostics diagnostics to inspect
     * @param sources source-map lineage owning their spans
     * @throws NullPointerException if an argument is {@code null}
     * @throws AssertionError if one or more invariants fail
     */
    public static void assertWellFormed(@NotNull final DiagnosticList diagnostics,
                                        @NotNull final SourceMap sources) {
        Objects.requireNonNull(diagnostics, "diagnostics");
        Objects.requireNonNull(sources, "sources");
        final List<Violation> violations = new ArrayList<>();
        for (int diagnosticIndex = 0; diagnosticIndex < diagnostics.size(); diagnosticIndex++) {
            final Diagnostic diagnostic = diagnostics.get(diagnosticIndex);
            if (!diagnostic.labels().isEmpty() && diagnostic.anchor() == null) {
                violations.add(new Violation(diagnosticIndex, Rule.PRIMARY_LABEL_MISSING,
                        "diagnostic has labels but no primary label"));
            }
            for (final Label label : diagnostic.labels()) {
                checkSpan(violations, diagnosticIndex, label.span(), sources);
            }
            for (final Note note : diagnostic.notes()) {
                for (final Label label : note.labels()) {
                    checkSpan(violations, diagnosticIndex, label.span(), sources);
                }
            }
            for (final Suggestion suggestion : diagnostic.suggestions()) {
                checkEdits(violations, diagnosticIndex, suggestion);
                if (suggestion.applicability() == Applicability.MACHINE_APPLICABLE
                        && Provenance.mapToEditable(suggestion, sources) == null) {
                    violations.add(new Violation(diagnosticIndex, Rule.FIX_UNMAPPABLE,
                            suggestion.message().toPlainString()));
                }
            }
        }
        if (!violations.isEmpty()) {
            violations.sort(Violation.ORDER);
            throw new AssertionError(violationReport(violations));
        }
    }

    /**
     * Asserts that every error proof belongs to the supplied diagnostics collector and survived speculation.
     *
     * <p>Failures are collected by zero-based iterable position. Proof validation on a joined child collector is
     * API misuse and the collector's {@link IllegalStateException} propagates unchanged.
     *
     * @param diagnostics diagnostics collector expected to own every proof
     * @param proofs proofs to validate in encounter order
     * @throws NullPointerException if an argument or proof element is {@code null}
     * @throws IllegalStateException if {@code diagnostics} is a joined child
     * @throws AssertionError if one or more proofs are not vouched for
     */
    public static void assertProofsVouched(@NotNull final Diagnostics diagnostics,
                                           @NotNull final Iterable<ErrorReported> proofs) {
        Objects.requireNonNull(diagnostics, "diagnostics");
        Objects.requireNonNull(proofs, "proofs");
        final List<Integer> invalid = new ArrayList<>();
        int index = 0;
        for (final ErrorReported value : proofs) {
            final ErrorReported proof = Objects.requireNonNull(value, "proofs[" + index + "]");
            if (!diagnostics.vouchesFor(proof)) {
                invalid.add(index);
            }
            index++;
        }
        if (!invalid.isEmpty()) {
            final StringBuilder report = new StringBuilder("diagnostic proofs are not vouched for:\n");
            for (final int position : invalid) {
                report.append("  proof #").append(position)
                        .append(" is not vouched for by this collector\n");
            }
            throw new AssertionError(report.toString());
        }
    }

    /**
     * Asserts that all four core text renderers complete without hidden per-diagnostic failures.
     *
     * @param diagnostics diagnostics to render
     * @param sources source-map lineage owning their spans
     * @throws NullPointerException if an argument is {@code null}
     * @throws AssertionError if a renderer throws a runtime exception or assertion failure, or a human rendering
     *         contains the internal-failure marker
     */
    public static void assertRenderable(@NotNull final DiagnosticList diagnostics,
                                        @NotNull final SourceMap sources) {
        final HumanRenderer human = HumanRenderer.forTesting();
        assertRenderable(diagnostics, sources, human, human.toBuilder().layout(HumanLayout.PROSE).build());
    }

    /**
     * Asserts renderer invariants with supplied human renderers and standard compact renderers.
     *
     * <p>This package-visible overload lets tests force a human renderer's isolated fallback without changing the
     * deterministic public assertion's renderer configuration.
     *
     * @param diagnostics diagnostics to render
     * @param sources source-map lineage owning their spans
     * @param human annotated human renderer
     * @param prose prose human renderer
     * @throws NullPointerException if an argument is {@code null}
     * @throws AssertionError if a renderer throws a runtime exception or assertion failure, or a human rendering
     *         contains the internal-failure marker
     */
    static void assertRenderable(@NotNull final DiagnosticList diagnostics, @NotNull final SourceMap sources,
                                 @NotNull final HumanRenderer human, @NotNull final HumanRenderer prose) {
        Objects.requireNonNull(diagnostics, "diagnostics");
        Objects.requireNonNull(sources, "sources");
        Objects.requireNonNull(human, "human");
        Objects.requireNonNull(prose, "prose");
        final List<String> failures = new ArrayList<>();
        render(failures, "human", () -> human.renderToString(diagnostics, sources), true);
        render(failures, "prose", () -> prose.renderToString(diagnostics, sources), true);
        render(failures, "short", () -> ShortRenderer.standard().renderToString(diagnostics, sources), false);
        render(failures, "raw", () -> RawRenderer.standard().renderToString(diagnostics, sources), false);
        if (!failures.isEmpty()) {
            final StringBuilder report = new StringBuilder("diagnostic renderers are not well formed:\n");
            for (final String failure : failures) {
                report.append("  ").append(failure).append('\n');
            }
            throw new AssertionError(report.toString());
        }
    }

    /**
     * Checks one span without performing unsafe text access after a prerequisite failure.
     *
     * @param violations destination list
     * @param diagnosticIndex owning diagnostic index
     * @param span span to check
     * @param sources source-map lineage
     */
    private static void checkSpan(@NotNull final List<Violation> violations, final int diagnosticIndex,
                                  @NotNull final Span span, @NotNull final SourceMap sources) {
        final SourceUnit unit = sources.findUnit(span.unit());
        if (unit == null) {
            violations.add(new Violation(diagnosticIndex, Rule.UNKNOWN_UNIT,
                    span + " names unknown unit " + span.unit()));
            return;
        }
        if (!unit.isMaterialized()) {
            violations.add(new Violation(diagnosticIndex, Rule.UNMATERIALIZED_UNIT,
                    "unit " + unit.name() + " is not materialized"));
            return;
        }
        if (span.end() > unit.length()) {
            violations.add(new Violation(diagnosticIndex, Rule.SPAN_OUT_OF_RANGE,
                    span + " exceeds unit length " + unit.length()));
        }
        checkBoundary(violations, diagnosticIndex, span.start(), unit);
        if (span.end() <= unit.length()) {
            checkBoundary(violations, diagnosticIndex, span.end(), unit);
        }
    }

    /**
     * Checks one in-range boundary for split Unicode and line-ending pairs.
     *
     * @param violations destination list
     * @param diagnosticIndex owning diagnostic index
     * @param offset boundary offset
     * @param unit materialized source unit
     */
    private static void checkBoundary(@NotNull final List<Violation> violations, final int diagnosticIndex,
                                      final int offset, @NotNull final SourceUnit unit) {
        if (offset <= 0 || offset >= unit.length()) {
            return;
        }
        // Utf16Boundaries exposes the same testkit-wide surrogate and CRLF boundary predicates.
        final char before = unit.text().charAt(offset - 1);
        final char after = unit.text().charAt(offset);
        if (Character.isHighSurrogate(before) && Character.isLowSurrogate(after)) {
            violations.add(new Violation(diagnosticIndex, Rule.SURROGATE_SPLIT,
                    "boundary at offset " + offset + " splits a surrogate pair"));
        }
        if (before == '\r' && after == '\n') {
            violations.add(new Violation(diagnosticIndex, Rule.CRLF_SPLIT,
                    "boundary at offset " + offset + " splits CRLF"));
        }
    }

    /**
     * Checks stable edit ordering and non-overlap inside one suggestion.
     *
     * @param violations destination list
     * @param diagnosticIndex owning diagnostic index
     * @param suggestion suggestion to inspect
     */
    private static void checkEdits(@NotNull final List<Violation> violations, final int diagnosticIndex,
                                   @NotNull final Suggestion suggestion) {
        final List<TextEdit> edits = suggestion.edits();
        for (int index = 1; index < edits.size(); index++) {
            final TextEdit previous = edits.get(index - 1);
            final TextEdit current = edits.get(index);
            final int order = compare(previous, current);
            final boolean overlaps = previous.span().unit().equals(current.span().unit())
                    && (previous.span().end() > current.span().start()
                    || (previous.span().isEmpty() && current.span().isEmpty()
                    && previous.span().start() == current.span().start()));
            if (order > 0 || overlaps) {
                violations.add(new Violation(diagnosticIndex, Rule.EDITS_UNSORTED,
                        previous + " then " + current));
            }
        }
    }

    /**
     * Compares edits by unit index, start and end.
     *
     * @param left first edit
     * @param right second edit
     * @return signed lexicographic comparison
     */
    private static int compare(@NotNull final TextEdit left, @NotNull final TextEdit right) {
        final int unit = Integer.compare(left.span().unit().index(), right.span().unit().index());
        if (unit != 0) {
            return unit;
        }
        final int start = Integer.compare(left.span().start(), right.span().start());
        return start != 0 ? start : Integer.compare(left.span().end(), right.span().end());
    }

    /**
     * Runs one renderer and records either an exception, an assertion failure or hidden human-renderer failure.
     *
     * @param failures destination findings
     * @param name renderer name
     * @param action rendering action
     * @param inspectMarker whether output must be checked for the human failure marker
     */
    private static void render(@NotNull final List<String> failures, @NotNull final String name,
                               @NotNull final Supplier<String> action, final boolean inspectMarker) {
        try {
            final String output = action.get();
            if (inspectMarker && output.contains(RENDER_FAILURE)) {
                failures.add(name + ": output contains " + RENDER_FAILURE);
            }
        } catch (final RuntimeException | AssertionError exception) {
            failures.add(name + ": " + exception.getClass().getName() + ": " + exception.getMessage());
        }
    }

    /**
     * Builds a capped, sorted structural violation report.
     *
     * @param violations sorted complete violation list
     * @return newline-terminated report
     */
    @NotNull
    private static String violationReport(@NotNull final List<Violation> violations) {
        final StringBuilder report = new StringBuilder("diagnostic invariants not met:\n");
        final int shown = Math.min(violations.size(), MAX_REPORTED_VIOLATIONS);
        for (int index = 0; index < shown; index++) {
            final Violation violation = violations.get(index);
            report.append('#').append(violation.diagnosticIndex()).append(' ')
                    .append(violation.rule().label).append(": ").append(violation.detail()).append('\n');
        }
        if (violations.size() > shown) {
            report.append("... and ").append(violations.size() - shown).append(" more\n");
        }
        return report.toString();
    }

    /**
     * Defines stable structural-rule order and report labels.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private enum Rule {

        /**
         * A span names no live source unit.
         */
        UNKNOWN_UNIT(0, "unknown-unit"),

        /**
         * A span's live source unit has no materialized text.
         */
        UNMATERIALIZED_UNIT(1, "unmaterialized-unit"),

        /**
         * A span extends beyond source text.
         */
        SPAN_OUT_OF_RANGE(2, "span-out-of-range"),

        /**
         * A span endpoint divides a UTF-16 surrogate pair.
         */
        SURROGATE_SPLIT(3, "surrogate-split"),

        /**
         * A span endpoint divides a carriage-return/line-feed pair.
         */
        CRLF_SPLIT(4, "crlf-split"),

        /**
         * A defensive check finds a labelled diagnostic without a primary anchor.
         */
        PRIMARY_LABEL_MISSING(5, "primary-label-missing"),

        /**
         * A defensive check finds suggestion edits that are not sorted and disjoint.
         */
        EDITS_UNSORTED(6, "edits-unsorted"),

        /**
         * A machine-applicable suggestion cannot map to editable source.
         */
        FIX_UNMAPPABLE(7, "fix-unmappable");

        /**
         * Stable sort position matching declaration order.
         */
        private final int order;

        /**
         * Stable lower-case report label.
         */
        private final String label;

        /**
         * Stores one stable report label.
         *
         * @param order stable declaration-order index
         * @param label lower-case hyphenated label
         */
        Rule(final int order, @NotNull final String label) {
            this.order = order;
            this.label = label;
        }
    }

    /**
     * Carries one sortable structural finding.
     *
     * @param diagnosticIndex zero-based diagnostic index
     * @param rule violated rule
     * @param detail deterministic detail
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record Violation(int diagnosticIndex, @NotNull Rule rule, @NotNull String detail) {

        /**
         * Stable finding order.
         */
        private static final Comparator<Violation> ORDER = Comparator
                .comparingInt(Violation::diagnosticIndex)
                .thenComparingInt(violation -> violation.rule.order)
                .thenComparing(Violation::detail);

        /**
         * Validates finding fields.
         *
         * @throws NullPointerException if {@code rule} or {@code detail} is {@code null}
         * @throws IllegalArgumentException if {@code diagnosticIndex} is negative
         */
        @SuppressWarnings("RequireJavadocComplete")
        private Violation {
            if (diagnosticIndex < 0) {
                throw new IllegalArgumentException("diagnosticIndex must not be negative: " + diagnosticIndex);
            }
            Objects.requireNonNull(rule, "rule");
            Objects.requireNonNull(detail, "detail");
        }
    }
}
