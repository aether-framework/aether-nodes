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

package de.splatgames.aether.nodes.process.isolation;

import de.splatgames.aether.nodes.diagnostic.Diagnostic;
import de.splatgames.aether.nodes.diagnostic.DiagnosticList;
import de.splatgames.aether.nodes.diagnostic.Severity;
import de.splatgames.aether.nodes.diagnostic.code.DiagnosticCode;
import de.splatgames.aether.nodes.process.isolation.limit.BudgetKind;
import de.splatgames.aether.nodes.process.isolation.limit.HardLimit;
import de.splatgames.aether.nodes.process.isolation.worker.WorkerFailure;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies immutable result cases and their diagnostic projection.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class IsolationResultTest {

    @Test
    @DisplayName("result records reject each null component")
    @SuppressWarnings("NullArgumentForNonNullParameter")
    void rejectsNullComponents() {
        final DiagnosticList empty = DiagnosticList.empty();
        assertAll(
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> new IsolationResult.Completed<>(null, empty))
                        .withMessage("value"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> new IsolationResult.Completed<>("x", null))
                        .withMessage("diagnostics"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> new IsolationResult.GuestFailure<>(null))
                        .withMessage("diagnostics"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> new IsolationResult.BudgetExceeded<>(null, empty))
                        .withMessage("kind"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> new IsolationResult.BudgetExceeded<>(BudgetKind.STEPS, null))
                        .withMessage("diagnostics"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> new IsolationResult.LimitExceeded<>(null, "x"))
                        .withMessage("limit"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> new IsolationResult.LimitExceeded<>(HardLimit.HEAP, null))
                        .withMessage("detail"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> new IsolationResult.WorkerFailed<>(null, "x", ""))
                        .withMessage("failure"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> new IsolationResult.WorkerFailed<>(WorkerFailure.EXITED, null, ""))
                        .withMessage("detail"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> new IsolationResult.WorkerFailed<>(WorkerFailure.EXITED, "x", null))
                        .withMessage("stderrTail"));
    }

    @Test
    @DisplayName("cancelled results are equal and have no diagnostics")
    void cancelledValuesAreEqualAndEmpty() {
        final IsolationResult.Cancelled<String> first = new IsolationResult.Cancelled<>();
        final IsolationResult.Cancelled<Integer> second = new IsolationResult.Cancelled<>();
        assertAll(
                () -> assertThat(first).isEqualTo(second),
                () -> assertThat(first.toDiagnostics()).isSameAs(DiagnosticList.empty()));
    }

    @Test
    @DisplayName("guest outcomes return their exact diagnostic list")
    void returnsGuestDiagnosticListsByIdentity() {
        final DiagnosticList diagnostics = DiagnosticList.empty();
        assertAll(
                () -> assertThat(new IsolationResult.Completed<>("ok", diagnostics).toDiagnostics())
                        .isSameAs(diagnostics),
                () -> assertThat(new IsolationResult.GuestFailure<>(diagnostics).toDiagnostics())
                        .isSameAs(diagnostics),
                () -> assertThat(new IsolationResult.BudgetExceeded<>(BudgetKind.OUTPUT, diagnostics).toDiagnostics())
                        .isSameAs(diagnostics));
    }

    @Test
    @DisplayName("hard-limit diagnostics use AN0793 and retain a non-blank detail note")
    void mapsHardLimitDiagnostic() {
        final Diagnostic diagnostic = new IsolationResult.LimitExceeded<String>(
                HardLimit.HEAP,
                "the worker exceeded its heap limit of 16777216 bytes (Java heap space)")
                .toDiagnostics().get(0);
        assertAll(
                () -> assertThat(diagnostic.code()).isSameAs(IsolationCodes.LIMIT_EXCEEDED),
                () -> assertThat(diagnostic.severity()).isSameAs(Severity.ERROR),
                () -> assertThat(diagnostic.message().toPlainString())
                        .isEqualTo("isolated evaluation exceeded its heap limit"),
                () -> assertThat(diagnostic.notes()).singleElement().satisfies(note -> assertThat(
                        note.message().toPlainString()).isEqualTo(
                        "the worker exceeded its heap limit of 16777216 bytes (Java heap space)")));
    }

    @Test
    @DisplayName("worker exit diagnostics use AN0794 and include bounded stderr")
    void mapsWorkerExitDiagnostic() {
        final Diagnostic diagnostic = new IsolationResult.WorkerFailed<String>(
                WorkerFailure.EXITED, "the worker exited with code 0", "a\nb")
                .toDiagnostics().get(0);
        assertAll(
                () -> assertThat(diagnostic.code()).isSameAs(IsolationCodes.WORKER_FAILED),
                () -> assertThat(diagnostic.message().toPlainString())
                        .isEqualTo("worker process exited: the worker exited with code 0"),
                () -> assertThat(diagnostic.notes()).singleElement().satisfies(note -> assertThat(
                        note.message().toPlainString()).isEqualTo("worker stderr ended with:\na\nb")));
    }

    @Test
    @DisplayName("missing-class diagnostics use AN0796 and never expose stderr")
    void mapsMissingClassDiagnostic() {
        final Diagnostic diagnostic = new IsolationResult.WorkerFailed<String>(
                WorkerFailure.CLASS_NOT_FOUND, "com.example.Missing", "secret")
                .toDiagnostics().get(0);
        assertAll(
                () -> assertThat(diagnostic.code()).isSameAs(IsolationCodes.CLASS_NOT_LOADABLE),
                () -> assertThat(diagnostic.message().toPlainString())
                        .isEqualTo("class `com.example.Missing` cannot be loaded from the worker class path"),
                () -> assertThat(diagnostic.notes()).isEmpty());
    }

    @Test
    @DisplayName("startup and protocol failures select their dedicated codes")
    void mapsDedicatedFailureCodes() {
        assertAll(
                () -> assertThat(codeFor(WorkerFailure.LAUNCH_FAILED))
                        .isSameAs(IsolationCodes.WORKER_START_FAILED),
                () -> assertThat(codeFor(WorkerFailure.START_TIMEOUT))
                        .isSameAs(IsolationCodes.WORKER_START_FAILED),
                () -> assertThat(codeFor(WorkerFailure.TASK_LOAD_FAILED))
                        .isSameAs(IsolationCodes.WORKER_START_FAILED),
                () -> assertThat(codeFor(WorkerFailure.PROTOCOL_VIOLATION))
                        .isSameAs(IsolationCodes.PROTOCOL_VIOLATION),
                () -> assertThat(codeFor(WorkerFailure.TASK_BUG)).isSameAs(IsolationCodes.WORKER_FAILED));
    }

    /**
     * Converts one failure and returns its selected diagnostic code.
     *
     * @param failure failure under test
     * @return selected code
     */
    @NotNull
    private static DiagnosticCode codeFor(@NotNull final WorkerFailure failure) {
        return new IsolationResult.WorkerFailed<String>(failure, "detail", "").toDiagnostics().get(0).code();
    }
}
