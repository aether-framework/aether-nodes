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

package de.splatgames.aether.nodes.diagnostic.report;

import de.splatgames.aether.nodes.diagnostic.report.ReportingEnumsTest.FixtureCode;
import de.splatgames.aether.nodes.diagnostic.Diagnostic;
import de.splatgames.aether.nodes.diagnostic.DiagnosticList;
import de.splatgames.aether.nodes.diagnostic.Label;
import de.splatgames.aether.nodes.diagnostic.Note;
import de.splatgames.aether.nodes.diagnostic.Reportable;
import de.splatgames.aether.nodes.diagnostic.Severity;
import de.splatgames.aether.nodes.diagnostic.code.LintLevel;
import de.splatgames.aether.nodes.diagnostic.message.Arg;
import de.splatgames.aether.nodes.diagnostic.message.Message;
import de.splatgames.aether.nodes.diagnostic.suggest.Suggestion;
import de.splatgames.aether.nodes.source.Span;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies emission policy, deduplication, limits, counters, sink ordering and coded convenience operations.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class DiagnosticsTest {

    @Test
    @DisplayName("default exact deduplication retains and counts one equal error but returns both proofs")
    void deduplicatesExactErrorsByDefault() {
        final Diagnostics diagnostics = Diagnostics.create();
        final Diagnostic error = diagnostic(Severity.ERROR, "same");

        final ErrorReported first = diagnostics.emit(error);
        final ErrorReported second = diagnostics.emit(error);

        assertAll(
                () -> assertThat(first).isNotNull(),
                () -> assertThat(second).isNotNull(),
                () -> assertThat(diagnostics.snapshot().all()).containsExactly(error),
                () -> assertThat(diagnostics.errorCount()).isOne(),
                () -> assertThat(diagnostics.hasErrors()).isTrue());
    }

    @Test
    @DisplayName("testing policy keeps and counts equal errors twice")
    void keepsDuplicatesForTesting() {
        final Diagnostics diagnostics = Diagnostics.create(DiagnosticPolicy.TESTING);
        final Diagnostic error = diagnostic(Severity.ERROR, "same");

        diagnostics.emit(error);
        diagnostics.emit(error);

        assertAll(
                () -> assertThat(diagnostics.snapshot().all()).containsExactly(error, error),
                () -> assertThat(diagnostics.errorCount()).isEqualTo(2));
    }

    @Test
    @DisplayName("error limit retains the visible prefix and one limit diagnostic while hiding complete later errors")
    void limitsErrorsWithoutLosingCounts() {
        final Diagnostics diagnostics = Diagnostics.create(DiagnosticPolicy.builder().errorLimit(2).build());
        final Span hiddenSpan = Span.of(0, 7, 8);
        final Diagnostic hidden = Diagnostic.builder(Severity.ERROR, Message.text("third"))
                .label(Label.primary(hiddenSpan))
                .child(Note.note("hidden note"))
                .suggest(Suggestion.replace(hiddenSpan, "x", "hidden suggestion"))
                .build();

        diagnostics.emit(diagnostic(Severity.ERROR, "first"));
        diagnostics.emit(diagnostic(Severity.ERROR, "second"));
        diagnostics.emit(hidden);
        diagnostics.emit(diagnostic(Severity.ERROR, "fourth"));
        diagnostics.emit(diagnostic(Severity.ERROR, "fifth"));
        final DiagnosticList result = diagnostics.finish();

        assertAll(
                () -> assertThat(result.all()).extracting(value -> value.message().toPlainString())
                        .containsExactly(
                                "first",
                                "second",
                                "too many errors (limit 2); further errors are counted but not shown"),
                () -> assertThat(result.codeIds()).containsExactly("AN1101"),
                () -> assertThat(result.all()).allSatisfy(value -> {
                    assertThat(value.notes()).doesNotContain(Note.note("hidden note"));
                    assertThat(value.suggestions()).doesNotContain(
                            Suggestion.replace(hiddenSpan, "x", "hidden suggestion"));
                }),
                () -> assertThat(diagnostics.errorCount()).isEqualTo(5),
                () -> assertThat(diagnostics.hiddenCount()).isEqualTo(3),
                () -> assertThat(diagnostics.isSaturated()).isTrue());
    }

    @Test
    @DisplayName("duplicates do not consume the visible error ledger")
    void deduplicatesBeforeErrorLimit() {
        final Diagnostics diagnostics = Diagnostics.create(DiagnosticPolicy.builder().errorLimit(2).build());
        final Diagnostic first = diagnostic(Severity.ERROR, "first");
        final Diagnostic second = diagnostic(Severity.ERROR, "second");

        diagnostics.emit(first);
        diagnostics.emit(first);
        diagnostics.emit(second);

        assertAll(
                () -> assertThat(diagnostics.finish().all()).containsExactly(first, second),
                () -> assertThat(diagnostics.errorCount()).isEqualTo(2),
                () -> assertThat(diagnostics.hiddenCount()).isZero(),
                () -> assertThat(diagnostics.isSaturated()).isFalse());
    }

    @Test
    @DisplayName("bugs bypass the error limit and do not consume its visible ledger")
    void deliversBugsOutsideErrorLimit() {
        final Diagnostics diagnostics = Diagnostics.create(DiagnosticPolicy.builder().errorLimit(1).build());

        diagnostics.error("first");
        diagnostics.bug(null, "implementation bug");
        diagnostics.error("hidden");

        assertAll(
                () -> assertThat(diagnostics.finish().all()).extracting(value -> value.message().toPlainString())
                        .containsExactly(
                                "first",
                                "implementation bug",
                                "too many errors (limit 1); further errors are counted but not shown"),
                () -> assertThat(diagnostics.errorCount()).isEqualTo(3),
                () -> assertThat(diagnostics.hiddenCount()).isOne());
    }

    @Test
    @DisplayName("warning limit hides later warnings without saturating the error query")
    void limitsWarnings() {
        final Diagnostics diagnostics = Diagnostics.create(DiagnosticPolicy.builder().warningLimit(1).build());
        final Span span = Span.of(0, 0, 1);

        diagnostics.warning(span, "first");
        diagnostics.warning(span, "second");

        assertAll(
                () -> assertThat(diagnostics.finish().all()).extracting(value -> value.message().toPlainString())
                        .containsExactly(
                                "first",
                                "too many warnings (limit 1); further warnings are counted but not shown"),
                () -> assertThat(diagnostics.warningCount()).isEqualTo(2),
                () -> assertThat(diagnostics.hiddenCount()).isOne(),
                () -> assertThat(diagnostics.isSaturated()).isFalse());
    }

    @Test
    @DisplayName("allow suppresses a lint and increments only the suppressed counter")
    void suppressesAllowedLint() {
        final Diagnostics diagnostics = Diagnostics.create(DiagnosticPolicy.builder()
                .level("shadowed-key", LintLevel.ALLOW)
                .build());

        final ErrorReported proof = diagnostics.report(
                FixtureCode.LINT_WARN, null, Arg.text("value", "x"));

        assertAll(
                () -> assertThat(proof).isNull(),
                () -> assertThat(diagnostics.snapshot()).isEmpty(),
                () -> assertThat(diagnostics.suppressedCount()).isOne(),
                () -> assertThat(diagnostics.warningCount()).isZero(),
                () -> assertThat(diagnostics.errorCount()).isZero());
    }

    @Test
    @DisplayName("policy forbid outranks source-local allow")
    void givesForbidHighestLintPrecedence() {
        final AtomicInteger calls = new AtomicInteger();
        final DiagnosticPolicy policy = DiagnosticPolicy.builder()
                .level("configuration", LintLevel.FORBID)
                .suppressions((lint, anchor) -> {
                    calls.incrementAndGet();
                    return LintLevel.ALLOW;
                })
                .build();
        final Diagnostics diagnostics = Diagnostics.create(policy);

        final ErrorReported proof = diagnostics.report(
                FixtureCode.LINT_WARN, null, Arg.text("value", "x"));

        assertAll(
                () -> assertThat(proof).isNotNull(),
                () -> assertThat(calls).hasValue(0),
                () -> assertThat(diagnostics.errorCount()).isOne(),
                () -> assertThat(diagnostics.snapshot().get(0).severity()).isEqualTo(Severity.ERROR));
    }

    @Test
    @DisplayName("warningsAsErrors promotes warnings but leaves information and hints unchanged")
    void promotesOnlyWarnings() {
        final Diagnostics diagnostics = Diagnostics.create(DiagnosticPolicy.builder()
                .warningsAsErrors(true)
                .build());
        final Span span = Span.of(0, 0, 1);

        final ErrorReported warning = diagnostics.warning(span, "warning");
        final ErrorReported information = diagnostics.info(span, "information");
        final ErrorReported hint = diagnostics.hint(span, "hint");

        assertAll(
                () -> assertThat(warning).isNotNull(),
                () -> assertThat(information).isNull(),
                () -> assertThat(hint).isNull(),
                () -> assertThat(diagnostics.snapshot().all()).extracting(Diagnostic::severity)
                        .containsExactly(Severity.ERROR, Severity.INFO, Severity.HINT),
                () -> assertThat(diagnostics.errorCount()).isOne(),
                () -> assertThat(diagnostics.warningCount()).isZero());
    }

    @Test
    @DisplayName("minimum warning suppresses information but never suppresses a declared error")
    void appliesMinimumOnlyBelowErrors() {
        final Diagnostics diagnostics = Diagnostics.create(DiagnosticPolicy.builder()
                .minimumSeverity(Severity.WARNING)
                .level(FixtureCode.ERROR, LintLevel.ALLOW)
                .build());
        final Span span = Span.of(0, 0, 1);

        diagnostics.info(span, "information");
        final ErrorReported proof = diagnostics.report(
                FixtureCode.ERROR, null, Arg.text("value", "error"));

        assertAll(
                () -> assertThat(proof).isNotNull(),
                () -> assertThat(diagnostics.suppressedCount()).isOne(),
                () -> assertThat(diagnostics.errorCount()).isOne(),
                () -> assertThat(diagnostics.snapshot()).hasSize(1));
    }

    @Test
    @DisplayName("a collector vouches only for proofs minted by its own root")
    void vouchesOnlyForProofsFromItsOwnRoot() {
        final Diagnostics root = Diagnostics.create();
        final ErrorReported ownProof = root.error("own error");
        final Diagnostics child = root.fork();
        final Diagnostics foreign = Diagnostics.create();
        final ErrorReported foreignProof = foreign.error("foreign error");
        final Diagnostics pristine = Diagnostics.create();

        assertAll(
                () -> assertThat(root.vouchesFor(ownProof)).isTrue(),
                () -> assertThat(root.vouchesFor(foreignProof)).isFalse(),
                () -> assertThat(child.vouchesFor(ownProof)).isTrue(),
                () -> assertThat(child.vouchesFor(foreignProof)).isFalse(),
                () -> assertThat(pristine.vouchesFor(ownProof)).isFalse());
    }

    @Test
    @DisplayName("a deny-default lint becomes an error without policy entries")
    void appliesDeclaredDenyLint() {
        final Diagnostics diagnostics = Diagnostics.create();

        final ErrorReported proof = diagnostics.report(
                FixtureCode.LINT_DENY, null, Arg.text("value", "x"));

        assertAll(
                () -> assertThat(proof).isNotNull(),
                () -> assertThat(diagnostics.snapshot().get(0).severity()).isEqualTo(Severity.ERROR));
    }

    @Test
    @DisplayName("effectiveSeverity and isEnabled match emission without changing counters")
    void queriesPolicyPurely() {
        final Diagnostics diagnostics = Diagnostics.create(DiagnosticPolicy.builder()
                .level("shadowed-key", LintLevel.ALLOW)
                .build());
        final Span span = Span.of(0, 1, 2);

        assertAll(
                () -> assertThat(diagnostics.effectiveSeverity(FixtureCode.LINT_WARN, span)).isNull(),
                () -> assertThat(diagnostics.isEnabled(FixtureCode.LINT_WARN, span)).isFalse(),
                () -> assertThat(diagnostics.effectiveSeverity(FixtureCode.ERROR, span))
                        .isEqualTo(Severity.ERROR),
                () -> assertThat(diagnostics.isEnabled(FixtureCode.WARNING, span)).isTrue(),
                () -> assertThat(diagnostics.suppressedCount()).isZero());

        diagnostics.finish();
        assertThat(diagnostics.effectiveSeverity(FixtureCode.WARNING, span)).isEqualTo(Severity.WARNING);
    }

    @Test
    @DisplayName("all one-line operations produce their documented severities labels and return values")
    void emitsOneLineDiagnostics() {
        final Diagnostics diagnostics = Diagnostics.create(DiagnosticPolicy.TESTING);
        final Span span = Span.of(1, 2, 3);

        final ErrorReported error = diagnostics.error(span, "error");
        final ErrorReported locationless = diagnostics.error("locationless");
        final ErrorReported warning = diagnostics.warning(span, "warning");
        final ErrorReported information = diagnostics.info(span, "information");
        final ErrorReported hint = diagnostics.hint(span, "hint");
        final ErrorReported bug = diagnostics.bug(span, "bug");

        assertAll(
                () -> assertThat(error).isNotNull(),
                () -> assertThat(locationless).isNotNull(),
                () -> assertThat(warning).isNull(),
                () -> assertThat(information).isNull(),
                () -> assertThat(hint).isNull(),
                () -> assertThat(bug).isNotNull(),
                () -> assertThat(diagnostics.snapshot().all()).extracting(Diagnostic::severity)
                        .containsExactly(Severity.ERROR, Severity.ERROR, Severity.WARNING,
                                Severity.INFO, Severity.HINT, Severity.BUG),
                () -> assertThat(diagnostics.snapshot().get(0).labels()).containsExactly(Label.primary(span)),
                () -> assertThat(diagnostics.snapshot().get(1).labels()).isEmpty(),
                () -> assertThat(diagnostics.errorCount()).isEqualTo(3),
                () -> assertThat(diagnostics.warningCount()).isOne());
    }

    @Test
    @DisplayName("coded reporting binds templates and validates severity and template availability")
    void emitsCodedDiagnostics() {
        final Diagnostics diagnostics = Diagnostics.create();
        final Span span = Span.of(0, 4, 5);

        final ErrorReported proof = diagnostics.error(
                FixtureCode.ERROR, span, Arg.text("value", "bad"));

        assertAll(
                () -> assertThat(proof).isNotNull(),
                () -> assertThat(diagnostics.snapshot().get(0).code()).isEqualTo(FixtureCode.ERROR),
                () -> assertThat(diagnostics.snapshot().get(0).message().toPlainString())
                        .isEqualTo("fixture error bad"),
                () -> assertThat(diagnostics.snapshot().get(0).labels()).containsExactly(Label.primary(span)),
                () -> assertThatIllegalArgumentException().isThrownBy(() -> diagnostics.error(
                        FixtureCode.WARNING, span, Arg.text("value", "x"))).withMessageContaining("ERROR or BUG"),
                () -> assertThatIllegalArgumentException().isThrownBy(() -> diagnostics.report(
                        FixtureCode.NO_TEMPLATE, null)).withMessageContaining("no message template"),
                () -> assertThatIllegalArgumentException().isThrownBy(() -> diagnostics.report(
                        FixtureCode.WARNING, null)).withMessageContaining("missing"));
    }

    @Test
    @DisplayName("coded varargs reject the array and each exact null element")
    void validatesCodedArguments() {
        final Diagnostics diagnostics = Diagnostics.create();
        final Arg[] nullArray = null;
        final Arg[] nullElement = new Arg[]{null};

        assertAll(
                () -> assertThatNullPointerException().isThrownBy(
                        () -> diagnostics.report(FixtureCode.WARNING, null, nullArray))
                        .withMessageContaining("args"),
                () -> assertThatNullPointerException().isThrownBy(
                        () -> diagnostics.report(FixtureCode.WARNING, null, nullElement))
                        .withMessageContaining("args[0]"));
    }

    @Test
    @DisplayName("emitAll preserves order returns an error proof and handles empty input")
    void emitsIterableInOrder() {
        final Diagnostics diagnostics = Diagnostics.create(DiagnosticPolicy.TESTING);
        final Diagnostic warning = diagnostic(Severity.WARNING, "warning");
        final Diagnostic error = diagnostic(Severity.ERROR, "error");

        final ErrorReported empty = diagnostics.emitAll(List.of());
        final ErrorReported proof = diagnostics.emitAll(List.of(warning, error));

        assertAll(
                () -> assertThat(empty).isNull(),
                () -> assertThat(proof).isNotNull(),
                () -> assertThat(diagnostics.snapshot().all()).containsExactly(warning, error),
                () -> assertThatNullPointerException().isThrownBy(
                        () -> diagnostics.emitAll(Arrays.asList(warning, null)))
                        .withMessageContaining("diagnostics[1]"));
    }

    @Test
    @DisplayName("emit reportable rejects a null value returned by user code")
    void validatesReportableResult() {
        final Diagnostics diagnostics = Diagnostics.create();
        final Reportable reportable = () -> null;

        assertThatNullPointerException().isThrownBy(() -> diagnostics.emit(reportable))
                .withMessageContaining("reportable.toDiagnostic");
    }

    @Test
    @DisplayName("sink failure propagates after the diagnostic is counted and retained")
    void retainsBeforeSinkFailure() {
        final IllegalStateException failure = new IllegalStateException("sink failed");
        final Diagnostics diagnostics = Diagnostics.builder().sink(diagnostic -> {
            throw failure;
        }).build();
        final Diagnostic error = diagnostic(Severity.ERROR, "error");

        assertThatThrownBy(() -> diagnostics.emit(error)).isSameAs(failure);

        assertAll(
                () -> assertThat(diagnostics.errorCount()).isOne(),
                () -> assertThat(diagnostics.snapshot().all()).containsExactly(error));
    }

    @Test
    @DisplayName("limit-marker sink failure occurs after the hidden error is counted")
    void countsHiddenErrorBeforeLimitSinkFailure() {
        final IllegalStateException failure = new IllegalStateException("limit sink failed");
        final Diagnostics diagnostics = Diagnostics.builder()
                .policy(DiagnosticPolicy.builder().errorLimit(1).build())
                .sink(diagnostic -> {
                    if (diagnostic.code() == ReportingCodes.ERROR_LIMIT_REACHED) {
                        throw failure;
                    }
                })
                .build();
        final Diagnostic visible = diagnostic(Severity.ERROR, "visible");
        diagnostics.emit(visible);

        assertThatThrownBy(() -> diagnostics.emit(diagnostic(Severity.ERROR, "hidden"))).isSameAs(failure);

        assertAll(
                () -> assertThat(diagnostics.errorCount()).isEqualTo(2),
                () -> assertThat(diagnostics.hiddenCount()).isOne(),
                () -> assertThat(diagnostics.isSaturated()).isTrue(),
                () -> assertThat(diagnostics.snapshot().all()).extracting(value -> value.code())
                        .containsExactly(null, ReportingCodes.ERROR_LIMIT_REACHED));
    }

    @Test
    @DisplayName("asSink is cached and routes values through policy")
    void exposesCachedSinkView() {
        final Diagnostics diagnostics = Diagnostics.create();
        final DiagnosticSink first = diagnostics.asSink();
        final DiagnosticSink second = diagnostics.asSink();
        final Diagnostic warning = diagnostic(Severity.WARNING, "warning");

        first.accept(warning);

        assertAll(
                () -> assertThat(first).isSameAs(second),
                () -> assertThat(diagnostics.snapshot().all()).containsExactly(warning));
    }

    @Test
    @DisplayName("creation-site tracking attaches a non-semantic external frame")
    void tracksCreationSiteWhenEnabled() {
        final Diagnostics diagnostics = Diagnostics.create(DiagnosticPolicy.builder()
                .trackCreationSites(true)
                .build());
        final Diagnostic original = diagnostic(Severity.ERROR, "error");

        diagnostics.emit(original);
        final Diagnostic emitted = diagnostics.snapshot().get(0);

        assertAll(
                () -> assertThat(emitted.creationSite()).isNotBlank(),
                () -> assertThat(emitted).isEqualTo(original).hasSameHashCodeAs(original));
    }

    @Test
    @DisplayName("fresh success path has no diagnostics counters or failed state")
    void keepsFreshSuccessPathEmpty() {
        final Diagnostics diagnostics = Diagnostics.create();

        assertAll(
                () -> assertThat(diagnostics.hasErrors()).isFalse(),
                () -> assertThat(diagnostics.findErrorProof()).isNull(),
                () -> assertThat(diagnostics.errorCount()).isZero(),
                () -> assertThat(diagnostics.warningCount()).isZero(),
                () -> assertThat(diagnostics.suppressedCount()).isZero(),
                () -> assertThat(diagnostics.hiddenCount()).isZero(),
                () -> assertThat(diagnostics.snapshot()).isEmpty(),
                () -> assertThat(diagnostics.toString())
                        .isEqualTo("Diagnostics[open, errors=0, warnings=0, hidden=0]"));
    }

    @Test
    @DisplayName("an identical emission script produces deterministic finished sequences")
    void producesDeterministicOrder() {
        final List<String> first = runDeterministicScript();
        final List<String> second = runDeterministicScript();

        assertThat(first).containsExactlyElementsOf(second);
    }

    @Test
    @DisplayName("large diagnostics collect in work linear in their structural size")
    void collectsLargeDistinctDiagnostics() {
        final Diagnostic.Builder templateBuilder = Diagnostic.builder(Severity.INFO, Message.text("large"));
        final Diagnostic.Builder _ = templateBuilder.label(Label.primary(Span.of(0, 0, 1)));
        for (int index = 1; index < 10_000; index++) {
            final Diagnostic.Builder _ = templateBuilder.label(
                    Label.secondary(Span.of(0, index, index + 1), "label"));
        }
        final Diagnostic template = templateBuilder.build();
        final Diagnostics diagnostics = Diagnostics.create();

        for (int index = 0; index < 10_000; index++) {
            diagnostics.emit(template.toBuilder().payload(Integer.toString(index)).build());
        }

        assertAll(
                () -> assertThat(diagnostics.snapshot()).hasSize(10_000),
                () -> assertThat(diagnostics.errorCount()).isZero(),
                () -> assertThat(diagnostics.warningCount()).isZero());
    }

    @Test
    @DisplayName("public not-null entry points reject null with parameter names")
    void rejectsNullArguments() {
        final Diagnostics diagnostics = Diagnostics.create();
        final Span span = Span.of(0, 0, 1);

        assertAll(
                () -> assertThatNullPointerException().isThrownBy(() -> Diagnostics.create(null))
                        .withMessageContaining("policy"),
                () -> assertThatNullPointerException().isThrownBy(() -> Diagnostics.builder().policy(null))
                        .withMessageContaining("policy"),
                () -> assertThatNullPointerException().isThrownBy(() -> Diagnostics.builder().sink(null))
                        .withMessageContaining("sink"),
                () -> assertThatNullPointerException().isThrownBy(() -> diagnostics.error(null, "message"))
                        .withMessageContaining("span"),
                () -> assertThatNullPointerException().isThrownBy(() -> diagnostics.error(span, null))
                        .withMessageContaining("message"),
                () -> assertThatNullPointerException().isThrownBy(() -> diagnostics.warning(null, "message"))
                        .withMessageContaining("span"),
                () -> assertThatNullPointerException().isThrownBy(() -> diagnostics.info(span, null))
                        .withMessageContaining("message"),
                () -> assertThatNullPointerException().isThrownBy(() -> diagnostics.hint(null, "message"))
                        .withMessageContaining("span"),
                () -> assertThatNullPointerException().isThrownBy(() -> diagnostics.bug(null, null))
                        .withMessageContaining("message"),
                () -> assertThatNullPointerException().isThrownBy(() -> diagnostics.emit((Diagnostic) null))
                        .withMessageContaining("diagnostic"),
                () -> assertThatNullPointerException().isThrownBy(() -> diagnostics.emit((Reportable) null))
                        .withMessageContaining("reportable"),
                () -> assertThatNullPointerException().isThrownBy(() -> diagnostics.emitAll(null))
                        .withMessageContaining("diagnostics"),
                () -> assertThatNullPointerException().isThrownBy(() -> diagnostics.build(
                        (Severity) null, null, Message.text("x"))).withMessageContaining("severity"),
                () -> assertThatNullPointerException().isThrownBy(() -> diagnostics.build(Severity.INFO, null, null))
                        .withMessageContaining("message"),
                () -> assertThatNullPointerException().isThrownBy(() -> diagnostics.effectiveSeverity(null, null))
                        .withMessageContaining("code"),
                () -> assertThatNullPointerException().isThrownBy(() -> diagnostics.vouchesFor(null))
                        .withMessageContaining("proof"));
    }

    /**
     * Creates a locationless diagnostic for pipeline tests.
     *
     * @param severity the exact severity
     * @param message the exact message
     * @return a new immutable diagnostic
     */
    @NotNull
    private static Diagnostic diagnostic(@NotNull final Severity severity, @NotNull final String message) {
        return Diagnostic.builder(severity, Message.text(message)).build();
    }

    /**
     * Runs one mixed script and returns literal bounded diagnostic strings.
     *
     * @return the finished sequence
     */
    @NotNull
    private static List<String> runDeterministicScript() {
        final Diagnostics diagnostics = Diagnostics.create(DiagnosticPolicy.TESTING);
        diagnostics.error("first");
        diagnostics.warning(Span.of(0, 1, 2), "second");
        diagnostics.info(Span.of(0, 2, 3), "third");
        final List<String> strings = new ArrayList<>();
        for (final Diagnostic diagnostic : diagnostics.finish()) {
            strings.add(diagnostic.toString());
        }
        return List.copyOf(strings);
    }
}
