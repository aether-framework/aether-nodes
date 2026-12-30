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
import de.splatgames.aether.nodes.diagnostic.Severity;
import de.splatgames.aether.nodes.diagnostic.code.LintLevel;
import de.splatgames.aether.nodes.diagnostic.message.Message;
import de.splatgames.aether.nodes.source.Span;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalStateException;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies stash, delayed bugs, finish-time checks, internal-error conversion and root lifecycle.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class DiagnosticsLifecycleTest {

    @Test
    @DisplayName("replacing a stash slot preserves its first position and invalidates the old proof")
    void replacesStashInOriginalPosition() {
        final Diagnostics diagnostics = Diagnostics.create(DiagnosticPolicy.TESTING);
        final StashKey firstKey = new StashKey("first");
        final StashKey secondKey = new StashKey("second");
        final Span anchor = Span.of(0, 1, 2);
        final Diagnostic first = located(Severity.ERROR, anchor, "first value");
        final Diagnostic second = located(Severity.WARNING, Span.of(0, 3, 4), "middle value");
        final Diagnostic replacement = located(Severity.ERROR, anchor, "replacement");

        final ErrorReported oldProof = diagnostics.stash(firstKey, first);
        diagnostics.stash(secondKey, second);
        final ErrorReported replacementProof = diagnostics.stash(firstKey, replacement);

        assertAll(
                () -> assertThat(diagnostics.vouchesFor(oldProof)).isFalse(),
                () -> assertThat(diagnostics.vouchesFor(replacementProof)).isTrue(),
                () -> assertThat(diagnostics.finish().all()).containsExactly(replacement, second));
    }

    @Test
    @DisplayName("equal stash keys at different anchors flush as independent slots")
    void distinguishesStashAnchors() {
        final Diagnostics diagnostics = Diagnostics.create(DiagnosticPolicy.TESTING);
        final StashKey key = new StashKey("same-key");
        final Diagnostic first = located(Severity.WARNING, Span.of(0, 1, 2), "first");
        final Diagnostic second = located(Severity.WARNING, Span.of(0, 2, 3), "second");

        diagnostics.stash(key, first);
        diagnostics.stash(key, second);

        assertThat(diagnostics.finish().all()).containsExactly(first, second);
    }

    @Test
    @DisplayName("steal matches a nullable anchor exactly and invalidates an error proof")
    void stealsExactSlot() {
        final Diagnostics diagnostics = Diagnostics.create();
        final StashKey key = new StashKey("locationless");
        final Diagnostic diagnostic = Diagnostic.builder(Severity.ERROR, Message.text("stashed")).build();
        final ErrorReported proof = diagnostics.stash(key, diagnostic);

        final Diagnostic wrong = diagnostics.steal(key, Span.of(0, 0, 0));
        final Diagnostic stolen = diagnostics.steal(key, null);

        assertAll(
                () -> assertThat(wrong).isNull(),
                () -> assertThat(stolen).isSameAs(diagnostic),
                () -> assertThat(diagnostics.vouchesFor(proof)).isFalse(),
                () -> assertThat(diagnostics.hasErrors()).isFalse(),
                () -> assertThat(diagnostics.finish()).isEmpty());
    }

    @Test
    @DisplayName("suppressed stash is not stored and exact deduplication waits until flush")
    void appliesPolicyBeforeStashAndDedupAtFlush() {
        final Diagnostics suppressed = Diagnostics.create(DiagnosticPolicy.builder()
                .level("shadowed-key", LintLevel.ALLOW)
                .build());
        final Diagnostic lint = Diagnostic.builder(
                FixtureCode.LINT_WARN,
                FixtureCode.LINT_WARN.template().bind(
                        de.splatgames.aether.nodes.diagnostic.message.Arg.text("value", "x"))).build();
        final ErrorReported suppressedProof = suppressed.stash(new StashKey("lint"), lint);

        final Diagnostics deduplicated = Diagnostics.create();
        final Diagnostic error = Diagnostic.builder(Severity.ERROR, Message.text("same")).build();
        deduplicated.emit(error);
        final ErrorReported stashedProof = deduplicated.stash(new StashKey("error"), error);

        assertAll(
                () -> assertThat(suppressedProof).isNull(),
                () -> assertThat(suppressed.suppressedCount()).isOne(),
                () -> assertThat(suppressed.finish()).isEmpty(),
                () -> assertThat(deduplicated.snapshot()).hasSize(1),
                () -> assertThat(deduplicated.vouchesFor(stashedProof)).isTrue(),
                () -> assertThat(deduplicated.finish()).hasSize(1),
                () -> assertThat(deduplicated.errorCount()).isOne());
    }

    @Test
    @DisplayName("delayed bugs surface with warnings but disappear after an accepted error")
    void conditionsDelayedBugsOnErrors() {
        final Diagnostics warningsOnly = Diagnostics.create(DiagnosticPolicy.TESTING);
        warningsOnly.delayedBug(null, "missing error path");
        warningsOnly.warning(Span.of(0, 0, 1), "warning");
        final DiagnosticList reported = warningsOnly.finish();

        final Diagnostics withError = Diagnostics.create();
        withError.delayedBug(null, "should disappear");
        withError.error("ordinary error");
        final DiagnosticList dropped = withError.finish();

        assertAll(
                () -> assertThat(reported.codeIds()).containsExactly("AN1112"),
                () -> assertThat(reported.all()).extracting(value -> value.message().toPlainString())
                        .containsExactly("warning", "delayed bug: missing error path"),
                () -> assertThat(dropped.codeIds()).doesNotContain("AN1112"),
                () -> assertThat(dropped.all()).extracting(value -> value.message().toPlainString())
                        .containsExactly("ordinary error"));
    }

    @Test
    @DisplayName("multiple delayed bugs retain recording order and survive discarded speculation")
    void ordersDelayedBugsOutsideSpeculation() {
        final Diagnostics diagnostics = Diagnostics.create(DiagnosticPolicy.TESTING);
        final Speculation speculation = diagnostics.speculate();
        diagnostics.delayedBug(null, "first");
        diagnostics.delayedBug(null, "second");
        speculation.close();

        assertThat(diagnostics.finish().all()).extracting(value -> value.message().toPlainString())
                .containsExactly("delayed bug: first", "delayed bug: second");
    }

    @Test
    @DisplayName("finish reports leaked builders once while consumed builders stay silent")
    void reportsOnlyLeakedBuilders() {
        final Diagnostics diagnostics = Diagnostics.create();
        final DiagnosticBuilder leaked = diagnostics.build(Severity.WARNING, null, Message.text("leaked"));
        final Diagnostic converted = diagnostics.build(
                Severity.INFO, null, Message.text("converted")).toDiagnostic();
        diagnostics.build(Severity.INFO, null, Message.text("cancelled")).cancel();

        final DiagnosticList result = diagnostics.finish();

        assertAll(
                () -> assertThat(converted.message()).isEqualTo(Message.text("converted")),
                () -> assertThat(leaked.toString()).contains("open"),
                () -> assertThat(result.codeIds()).containsExactly("AN1110"),
                () -> assertThat(result.get(0).message().toPlainString())
                        .isEqualTo("1 diagnostic builders were created but never emitted or cancelled"));
    }

    @Test
    @DisplayName("tracked leaked builders retain ten sites and summarize the remainder")
    void boundsLeakedBuilderSites() {
        final Diagnostics diagnostics = Diagnostics.create(DiagnosticPolicy.builder()
                .trackCreationSites(true)
                .build());
        final List<DiagnosticBuilder> leaked = new ArrayList<>();
        for (int index = 0; index < 12; index++) {
            leaked.add(diagnostics.build(Severity.INFO, null, Message.text("leaked " + index)));
        }

        final Diagnostic diagnostic = diagnostics.finish().get(0);
        final String note = diagnostic.notes().get(0).message().toPlainString();

        assertAll(
                () -> assertThat(leaked).hasSize(12),
                () -> assertThat(note.lines()).hasSize(11),
                () -> assertThat(note).endsWith("... 2 more"));
    }

    @Test
    @DisplayName("default exact deduplication keeps every unclosed speculation report")
    void reportsEqualUnclosedSpeculationsWithDefaultPolicy() {
        final Diagnostics diagnostics = Diagnostics.create();
        final Speculation outer = diagnostics.speculate();
        final Speculation inner = diagnostics.speculate();

        final DiagnosticList result = diagnostics.finish();

        assertAll(
                () -> assertThat(outer.size()).isZero(),
                () -> assertThat(inner.size()).isZero(),
                () -> assertThat(result.all()).extracting(diagnostic -> diagnostic.code().id())
                        .containsExactly("AN1111", "AN1111"),
                () -> assertThat(diagnostics.errorCount()).isEqualTo(2));
    }

    @Test
    @DisplayName("default exact deduplication keeps equal delayed bug reports")
    void reportsEqualDelayedBugsWithDefaultPolicy() {
        final Diagnostics diagnostics = Diagnostics.create();
        diagnostics.delayedBug(null, "same reason");
        diagnostics.delayedBug(null, "same reason");

        final DiagnosticList result = diagnostics.finish();

        assertAll(
                () -> assertThat(result.all()).extracting(diagnostic -> diagnostic.code().id())
                        .containsExactly("AN1112", "AN1112"),
                () -> assertThat(diagnostics.errorCount()).isEqualTo(2));
    }

    @Test
    @DisplayName("finish emits delayed builder speculation and fork checks in fixed order")
    void ordersFinishTimeDiagnostics() {
        final Diagnostics diagnostics = Diagnostics.create(DiagnosticPolicy.TESTING);
        diagnostics.delayedBug(null, "delayed");
        final DiagnosticBuilder leaked = diagnostics.build(Severity.INFO, null, Message.text("leaked"));
        final Speculation speculation = diagnostics.speculate();
        diagnostics.warning(Span.of(0, 0, 1), "buffered");
        final Diagnostics child = diagnostics.fork();

        final DiagnosticList result = diagnostics.finish();

        assertAll(
                () -> assertThat(leaked.toString()).contains("open"),
                () -> assertThat(speculation.size()).isOne(),
                () -> assertThat(child.isFinished()).isFalse(),
                () -> assertThat(result.codeIds()).containsExactly("AN1112", "AN1110", "AN1111", "AN1114"));
    }

    @Test
    @DisplayName("finish is idempotent and post-finish mutation is rejected")
    void finishesExactlyOnce() {
        final Diagnostics diagnostics = Diagnostics.create();
        diagnostics.error("error");

        final DiagnosticList first = diagnostics.finish();
        final DiagnosticList second = diagnostics.finish();

        assertAll(
                () -> assertThat(second).isSameAs(first),
                () -> assertThat(diagnostics.isFinished()).isTrue(),
                () -> assertThat(diagnostics.snapshot()).isEqualTo(first),
                () -> assertThatIllegalStateException().isThrownBy(() -> diagnostics.error("late")),
                () -> assertThatIllegalStateException().isThrownBy(() -> diagnostics.build(
                        Severity.INFO, null, Message.text("late"))),
                () -> assertThatIllegalStateException().isThrownBy(diagnostics::speculate),
                () -> assertThatIllegalStateException().isThrownBy(diagnostics::fork));
    }

    @Test
    @DisplayName("sink failure during stash flush keeps the root open and does not redeliver the removed entry")
    void retriesFinishAfterSinkFailure() {
        final AtomicInteger calls = new AtomicInteger();
        final IllegalStateException failure = new IllegalStateException("first delivery failed");
        final Diagnostics diagnostics = Diagnostics.builder().sink(diagnostic -> {
            if (calls.getAndIncrement() == 0) {
                throw failure;
            }
        }).build();
        final Diagnostic stashed = Diagnostic.builder(Severity.WARNING, Message.text("stashed")).build();
        diagnostics.stash(new StashKey("retry"), stashed);

        assertThatThrownBy(diagnostics::finish).isSameAs(failure);
        assertThat(diagnostics.isFinished()).isFalse();
        final DiagnosticList result = diagnostics.finish();

        assertAll(
                () -> assertThat(result.all()).containsExactly(stashed),
                () -> assertThat(calls).hasValue(1),
                () -> assertThat(diagnostics.isFinished()).isTrue());
    }

    @Test
    @DisplayName("repeated sink failures resume every finish phase without redelivery")
    void resumesAllFinishPhasesAfterSinkFailure() {
        final AtomicInteger calls = new AtomicInteger();
        final IllegalStateException failure = new IllegalStateException("delivery failed");
        final Diagnostics diagnostics = Diagnostics.builder()
                .policy(DiagnosticPolicy.TESTING)
                .sink(diagnostic -> {
                    if (calls.getAndIncrement() < 4) {
                        throw failure;
                    }
                })
                .build();
        diagnostics.delayedBug(null, "first");
        diagnostics.delayedBug(null, "second");
        final DiagnosticBuilder leaked = diagnostics.build(Severity.INFO, null, Message.text("leaked"));
        final Speculation speculation = diagnostics.speculate();
        diagnostics.warning(Span.of(0, 0, 1), "buffered");
        final Diagnostics child = diagnostics.fork();

        for (int attempt = 0; attempt < 4; attempt++) {
            assertThatThrownBy(diagnostics::finish).isSameAs(failure);
            assertThat(diagnostics.isFinished()).isFalse();
        }
        final DiagnosticList result = diagnostics.finish();

        assertAll(
                () -> assertThat(leaked.toString()).contains("open"),
                () -> assertThat(speculation.size()).isOne(),
                () -> assertThat(child.isFinished()).isFalse(),
                () -> assertThat(calls).hasValue(5),
                () -> assertThat(result.codeIds())
                        .containsExactly("AN1112", "AN1110", "AN1111", "AN1114"),
                () -> assertThat(result.all()).extracting(value -> value.message().toPlainString())
                        .containsExactly(
                                "delayed bug: first",
                                "delayed bug: second",
                                "1 diagnostic builders were created but never emitted or cancelled",
                                "a diagnostic speculation was never closed; 1 buffered diagnostics were discarded",
                                "1 forked diagnostic contexts were never joined"));
    }

    @Test
    @DisplayName("non-retaining collection streams every visible diagnostic while keeping exact counters")
    void streamsWithoutRetention() {
        final List<Diagnostic> delivered = new ArrayList<>();
        final Diagnostics diagnostics = Diagnostics.builder()
                .policy(DiagnosticPolicy.builder().minimumSeverity(Severity.WARNING).errorLimit(1).build())
                .sink(delivered::add)
                .retain(false)
                .build();
        final Span span = Span.of(0, 0, 1);

        diagnostics.info(span, "suppressed");
        diagnostics.warning(span, "warning");
        diagnostics.error("visible error");
        diagnostics.error("hidden error");
        final DiagnosticList result = diagnostics.finish();

        assertAll(
                () -> assertThat(result).isEmpty(),
                () -> assertThat(delivered).extracting(value -> value.message().toPlainString())
                        .containsExactly(
                                "warning",
                                "visible error",
                                "too many errors (limit 1); further errors are counted but not shown"),
                () -> assertThat(diagnostics.errorCount()).isEqualTo(2),
                () -> assertThat(diagnostics.warningCount()).isOne(),
                () -> assertThat(diagnostics.suppressedCount()).isOne(),
                () -> assertThat(diagnostics.hiddenCount()).isOne());
    }

    @Test
    @DisplayName("internalError converts stack overflow null messages and bounded stack traces")
    void convertsInternalErrors() {
        final Diagnostics diagnostics = Diagnostics.create(DiagnosticPolicy.TESTING);
        final StackOverflowError overflow = new StackOverflowError();
        final StackTraceElement[] frames = new StackTraceElement[100];
        for (int index = 0; index < frames.length; index++) {
            frames[index] = new StackTraceElement("Type", "method" + index, "Type.java", index + 1);
        }
        overflow.setStackTrace(frames);

        final ErrorReported proof = diagnostics.internalError(overflow, Span.of(0, 1, 2));
        final Diagnostic diagnostic = diagnostics.snapshot().get(0);
        final String note = diagnostic.notes().get(0).message().toPlainString();

        assertAll(
                () -> assertThat(proof).isNotNull(),
                () -> assertThat(diagnostic.code()).isEqualTo(ReportingCodes.INTERNAL_ERROR),
                () -> assertThat(diagnostic.message().toPlainString())
                        .isEqualTo("unexpected exception `java.lang.StackOverflowError`"),
                () -> assertThat(diagnostic.labels()).hasSize(1),
                () -> assertThat(note.lines()).hasSize(17),
                () -> assertThat(note).startsWith("at Type.method0(Type.java:1)"),
                () -> assertThat(note).endsWith("... 84 more frames"));
    }

    @Test
    @DisplayName("internalError names the exception class but never repeats the exception's message")
    void omitsInternalErrorMessage() {
        final IllegalStateException failure = new IllegalStateException("s3cr3t-marker");
        final Diagnostics diagnostics = Diagnostics.create();

        diagnostics.internalError(failure, null);
        final Diagnostic diagnostic = diagnostics.snapshot().get(0);

        assertAll(
                () -> assertThat(diagnostic.message().toPlainString())
                        .isEqualTo("unexpected exception `java.lang.IllegalStateException`"),
                () -> assertThat(diagnostic.notes()).allSatisfy(note ->
                        assertThat(note.message().toPlainString()).doesNotContain("s3cr3t-marker")));
    }

    @Test
    @DisplayName("internalError omits a note for an empty trace")
    void omitsEmptyInternalStack() {
        final RuntimeException failure = new RuntimeException("failed");
        failure.setStackTrace(new StackTraceElement[0]);
        final Diagnostics diagnostics = Diagnostics.create();

        diagnostics.internalError(failure, null);

        assertThat(diagnostics.snapshot().get(0).notes()).isEmpty();
    }

    @Test
    @DisplayName("internalError rethrows virtual-machine failures other than stack overflow unchanged")
    void rethrowsBrokenVirtualMachineErrors() {
        final Diagnostics diagnostics = Diagnostics.create();
        final OutOfMemoryError outOfMemory = new OutOfMemoryError("oom");
        final InternalError internal = new InternalError("internal");
        final UnknownError unknown = new UnknownError("unknown");

        assertAll(
                () -> assertThatThrownBy(() -> diagnostics.internalError(outOfMemory, null)).isSameAs(outOfMemory),
                () -> assertThatThrownBy(() -> diagnostics.internalError(internal, null)).isSameAs(internal),
                () -> assertThatThrownBy(() -> diagnostics.internalError(unknown, null)).isSameAs(unknown),
                () -> assertThat(diagnostics.snapshot()).isEmpty());
    }

    /**
     * Creates one located diagnostic for stash-order tests.
     *
     * @param severity the exact severity
     * @param span the primary anchor
     * @param message the exact message
     * @return a new immutable diagnostic
     */
    @NotNull
    private static Diagnostic located(@NotNull final Severity severity, @NotNull final Span span,
                                      @NotNull final String message) {
        return Diagnostic.builder(severity, Message.text(message))
                .label(de.splatgames.aether.nodes.diagnostic.Label.primary(span))
                .build();
    }
}
