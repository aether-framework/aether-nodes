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

import com.code_intelligence.jazzer.api.FuzzedDataProvider;
import com.code_intelligence.jazzer.junit.FuzzTest;
import de.splatgames.aether.nodes.diagnostic.report.ReportingEnumsTest.FixtureCode;
import de.splatgames.aether.nodes.diagnostic.Diagnostic;
import de.splatgames.aether.nodes.diagnostic.DiagnosticList;
import de.splatgames.aether.nodes.diagnostic.Severity;
import de.splatgames.aether.nodes.diagnostic.message.Message;
import de.splatgames.aether.nodes.source.Span;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;

/**
 * Fuzzes counter arithmetic, deterministic limit output and deferred-proof validity against independent models.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class DiagnosticsFuzzTest {

    @FuzzTest
    @DisplayName("emission counters and visible order match an independent bounded model")
    @SuppressWarnings({"EnumOrdinal", "ReferenceEquality"})
    void emissionInvariants(@NotNull final FuzzedDataProvider data) {
        final int errorLimit = data.consumeInt(0, 4);
        final int warningLimit = data.consumeInt(0, 4);
        final boolean exact = data.consumeBoolean();
        final boolean warningsAsErrors = data.consumeBoolean();
        final Severity minimum = Severity.values()[data.consumeInt(0, 2)];
        final DiagnosticPolicy policy = DiagnosticPolicy.builder()
                .errorLimit(errorLimit)
                .warningLimit(warningLimit)
                .deduplication(exact ? Deduplication.EXACT : Deduplication.NONE)
                .warningsAsErrors(warningsAsErrors)
                .minimumSeverity(minimum)
                .build();
        final Diagnostics diagnostics = Diagnostics.create(policy);
        final Model model = new Model(errorLimit, warningLimit, exact, warningsAsErrors, minimum);
        final int count = data.consumeInt(0, 64);
        for (int index = 0; index < count; index++) {
            final String message = "m" + data.consumeInt(0, 7);
            final int shape = data.consumeInt(0, 2);
            final Diagnostic diagnostic = switch (shape) {
                case 0 -> Diagnostic.builder(
                        Severity.values()[data.consumeInt(0, Severity.values().length - 1)],
                        Message.text(message)).build();
                case 1 -> Diagnostic.builder(FixtureCode.WARNING, Message.text(message)).build();
                case 2 -> Diagnostic.builder(
                        data.consumeBoolean() ? FixtureCode.LINT_WARN : FixtureCode.LINT_DENY,
                        Message.text(message)).build();
                default -> throw new AssertionError("unreachable diagnostic shape");
            };
            diagnostics.emit(diagnostic);
            model.emit(diagnostic);
        }

        final DiagnosticList first = diagnostics.finish();
        final DiagnosticList second = diagnostics.finish();
        if (first != second) {
            throw new AssertionError("finish did not return the cached instance");
        }
        if (diagnostics.errorCount() != model.errorCount
                || diagnostics.warningCount() != model.warningCount
                || diagnostics.suppressedCount() != model.suppressedCount
                || diagnostics.hiddenCount() != model.hiddenCount) {
            throw new AssertionError("collector counters diverged from the independent model");
        }
        if (!sequence(first).equals(model.visible)) {
            throw new AssertionError("visible diagnostic order diverged: " + sequence(first) + " != " + model.visible);
        }
        if (diagnostics.hasErrors() != (model.errorCount != 0)) {
            throw new AssertionError("hasErrors diverged from the accepted error count");
        }
    }

    @FuzzTest
    @DisplayName("balanced scope scripts vouch exactly for proofs whose deferred path survived")
    @SuppressWarnings("ReferenceEquality")
    void scopeInvariants(@NotNull final FuzzedDataProvider data) {
        final Diagnostics diagnostics = Diagnostics.create(DiagnosticPolicy.TESTING);
        final ArrayDeque<ModelFrame> frames = new ArrayDeque<>();
        final IdentityHashMap<ErrorReported, Boolean> expected = new IdentityHashMap<>();
        final int operations = data.consumeInt(0, 64);
        for (int index = 0; index < operations; index++) {
            final int operation = data.consumeInt(0, 5);
            switch (operation) {
                case 0 -> {
                    if (frames.size() < 8) {
                        frames.addLast(new ModelFrame(diagnostics.speculate()));
                    }
                }
                case 1 -> {
                    final ErrorReported proof = diagnostics.error("scope " + index);
                    expected.put(proof, frames.isEmpty());
                    if (!frames.isEmpty()) {
                        frames.getLast().proofs.add(proof);
                    }
                }
                case 2 -> commitTop(frames, expected);
                case 3 -> closeTop(frames, expected);
                case 4 -> {
                    final Diagnostics child = diagnostics.fork();
                    final ErrorReported proof = child.error("fork " + index);
                    expected.put(proof, true);
                    diagnostics.join(child);
                }
                case 5 -> {
                    final StashKey key = new StashKey("slot-" + index);
                    final Span span = Span.of(0, index, index);
                    final Diagnostic error = Diagnostic.builder(Severity.ERROR, Message.text("stash " + index))
                            .label(de.splatgames.aether.nodes.diagnostic.Label.primary(span)).build();
                    final ErrorReported proof = diagnostics.stash(key, error);
                    final boolean steal = data.consumeBoolean();
                    expected.put(proof, !steal);
                    if (steal) {
                        diagnostics.steal(key, span);
                    }
                }
                default -> throw new AssertionError("unreachable operation");
            }
        }
        while (!frames.isEmpty()) {
            closeTop(frames, expected);
        }
        final DiagnosticList first = diagnostics.finish();
        final DiagnosticList second = diagnostics.finish();
        if (first != second || first.codeIds().contains("AN1111") || first.codeIds().contains("AN1114")) {
            throw new AssertionError("balanced script left open scope diagnostics");
        }
        for (final Map.Entry<ErrorReported, Boolean> entry : expected.entrySet()) {
            if (diagnostics.vouchesFor(entry.getKey()) != entry.getValue()) {
                throw new AssertionError("proof validity diverged from the balanced-script model");
            }
        }
    }

    /**
     * Commits the current model frame and transfers unresolved proofs outward.
     *
     * @param frames the open frame stack
     * @param expected expected final proof validity
     */
    private static void commitTop(@NotNull final ArrayDeque<ModelFrame> frames,
                                  @NotNull final IdentityHashMap<ErrorReported, Boolean> expected) {
        if (frames.isEmpty()) {
            return;
        }
        final ModelFrame frame = frames.removeLast();
        frame.speculation.commit();
        if (frames.isEmpty()) {
            for (final ErrorReported proof : frame.proofs) {
                expected.put(proof, true);
            }
        } else {
            frames.getLast().proofs.addAll(frame.proofs);
        }
    }

    /**
     * Discards the current model frame and marks every nested proof invalid.
     *
     * @param frames the open frame stack
     * @param expected expected final proof validity
     */
    private static void closeTop(@NotNull final ArrayDeque<ModelFrame> frames,
                                 @NotNull final IdentityHashMap<ErrorReported, Boolean> expected) {
        if (frames.isEmpty()) {
            return;
        }
        final ModelFrame frame = frames.removeLast();
        frame.speculation.close();
        for (final ErrorReported proof : frame.proofs) {
            expected.put(proof, false);
        }
    }

    /**
     * Converts collector output to a small deterministic sequence for model comparison.
     *
     * @param diagnostics the finished output
     * @return code ids for limit diagnostics and severity-message pairs for ordinary values
     */
    @NotNull
    private static List<String> sequence(@NotNull final DiagnosticList diagnostics) {
        final List<String> result = new ArrayList<>();
        for (final Diagnostic diagnostic : diagnostics) {
            result.add(diagnostic.code() == null
                    ? diagnostic.severity() + ":" + diagnostic.message().toPlainString()
                    : diagnostic.code().id());
        }
        return List.copyOf(result);
    }

    /**
     * Holds one modeled open speculation and every proof currently delegated to it.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class ModelFrame {

        /**
         * Real frame driven by the script.
         */
        @NotNull
        private final Speculation speculation;

        /**
         * Proofs whose final validity follows the frame.
         */
        @NotNull
        private final List<ErrorReported> proofs = new ArrayList<>();

        /**
         * Creates one model frame.
         *
         * @param speculation the corresponding real frame
         */
        private ModelFrame(@NotNull final Speculation speculation) {
            this.speculation = speculation;
        }
    }

    /**
     * Implements an independent codeless emission and limit model.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class Model {

        /**
         * Configured visible error limit.
         */
        private final int errorLimit;

        /**
         * Configured visible warning limit.
         */
        private final int warningLimit;

        /**
         * Whether exact mapped values deduplicate.
         */
        private final boolean exact;

        /**
         * Whether warnings become errors.
         */
        private final boolean warningsAsErrors;

        /**
         * Lowest retained non-error severity.
         */
        @NotNull
        private final Severity minimum;

        /**
         * Structurally seen mapped values.
         */
        @NotNull
        private final Set<Diagnostic> seen = new HashSet<>();

        /**
         * Expected visible sequence.
         */
        @NotNull
        private final List<String> visible = new ArrayList<>();

        /**
         * Accepted error and bug count.
         */
        private int errorCount;

        /**
         * Accepted warning count.
         */
        private int warningCount;

        /**
         * Policy-suppressed count.
         */
        private int suppressedCount;

        /**
         * Limit-hidden count.
         */
        private int hiddenCount;

        /**
         * Visible ERROR ledger excluding bugs.
         */
        private int visibleErrors;

        /**
         * Visible warning ledger.
         */
        private int visibleWarnings;

        /**
         * Whether the error-limit code was added.
         */
        private boolean errorLimitReported;

        /**
         * Whether the warning-limit code was added.
         */
        private boolean warningLimitReported;

        /**
         * Creates an independent model for one policy subset.
         *
         * @param errorLimit visible error limit
         * @param warningLimit visible warning limit
         * @param exact exact-deduplication flag
         * @param warningsAsErrors warning-promotion flag
         * @param minimum minimum retained non-error severity
         */
        private Model(final int errorLimit, final int warningLimit, final boolean exact,
                      final boolean warningsAsErrors, @NotNull final Severity minimum) {
            this.errorLimit = errorLimit;
            this.warningLimit = warningLimit;
            this.exact = exact;
            this.warningsAsErrors = warningsAsErrors;
            this.minimum = minimum;
        }

        /**
         * Applies the modeled codeless policy and updates literal expected output.
         *
         * @param diagnostic the declared input value
         */
        private void emit(@NotNull final Diagnostic diagnostic) {
            final Severity declared = diagnostic.severity();
            final Severity lintSeverity = !declared.isError()
                    && diagnostic.code() != null
                    && diagnostic.code().lint() != null
                    ? diagnostic.code().lint().defaultLevel().severity()
                    : declared;
            if (lintSeverity == null) {
                this.suppressedCount++;
                return;
            }
            final Severity severity = lintSeverity == Severity.WARNING && this.warningsAsErrors
                    ? Severity.ERROR
                    : lintSeverity;
            if (!severity.isError() && !severity.isAtLeast(this.minimum)) {
                this.suppressedCount++;
                return;
            }
            final Diagnostic mapped = severity == diagnostic.severity()
                    ? diagnostic
                    : diagnostic.withSeverity(severity);
            if (this.exact && !this.seen.add(mapped)) {
                return;
            }
            if (severity == Severity.ERROR && this.errorLimit != 0 && this.visibleErrors == this.errorLimit) {
                if (!this.errorLimitReported) {
                    this.visible.add("AN1101");
                    this.errorLimitReported = true;
                }
                this.errorCount++;
                this.hiddenCount++;
                return;
            }
            if (severity == Severity.WARNING && this.warningLimit != 0
                    && this.visibleWarnings == this.warningLimit) {
                if (!this.warningLimitReported) {
                    this.visible.add("AN1102");
                    this.warningLimitReported = true;
                }
                this.warningCount++;
                this.hiddenCount++;
                return;
            }
            if (severity.isError()) {
                this.errorCount++;
                if (severity == Severity.ERROR) {
                    this.visibleErrors++;
                }
            } else if (severity == Severity.WARNING) {
                this.warningCount++;
                this.visibleWarnings++;
            }
            this.visible.add(mapped.code() == null
                    ? severity + ":" + mapped.message().toPlainString()
                    : mapped.code().id());
        }
    }
}
