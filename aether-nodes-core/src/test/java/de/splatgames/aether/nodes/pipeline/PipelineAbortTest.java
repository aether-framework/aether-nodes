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

package de.splatgames.aether.nodes.pipeline;

import de.splatgames.aether.nodes.control.BudgetDimension;
import de.splatgames.aether.nodes.control.BudgetExceededException;
import de.splatgames.aether.nodes.diagnostic.Diagnostic;
import de.splatgames.aether.nodes.diagnostic.Severity;
import de.splatgames.aether.nodes.diagnostic.message.Message;
import de.splatgames.aether.nodes.diagnostic.report.FatalDiagnosticException;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies budget and fatal-diagnostic abort mapping without pipeline failure codes.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class PipelineAbortTest {

    @Test
    @DisplayName("unreported budget exhaustion emits its dimension code with the phase as fallback label")
    void reportsEveryBudgetDimension() {
        assertAll(
                () -> assertBudget(BudgetDimension.STEPS, 1_000L, "AN0600",
                        "step limit of 1000 exceeded in lower"),
                () -> assertBudget(BudgetDimension.DEPTH, 12L, "AN0601",
                        "nesting depth limit of 12 exceeded in lower"),
                () -> assertBudget(BudgetDimension.SIZE, 64L, "AN0602",
                        "size limit of 64 units exceeded in lower"),
                () -> assertBudget(BudgetDimension.TIME, 250L, "AN0603",
                        "time limit of 250 ms exceeded in lower"));
    }

    @Test
    @DisplayName("a non-blank budget label takes precedence over the phase name")
    void preservesProducerLabel() {
        final BudgetExceededException expected =
                new BudgetExceededException(BudgetDimension.STEPS, 1_000L, "expansion");
        final PipelineResult<String> result = abortWith(expected);

        assertAll(
                () -> assertThat(result.status()).isSameAs(PipelineStatus.ABORTED),
                () -> assertThat(result.failure()).isSameAs(expected),
                () -> assertThat(result.diagnostics().get(0).message().toPlainString())
                        .isEqualTo("step limit of 1000 exceeded in expansion"));
    }

    @Test
    @DisplayName("a blank producer budget label falls back to the phase name")
    void replacesBlankProducerLabel() {
        final BudgetExceededException expected =
                new BudgetExceededException(BudgetDimension.STEPS, 1_000L, "   ");
        final PipelineResult<String> result = abortWith(expected);

        assertAll(
                () -> assertThat(result.status()).isSameAs(PipelineStatus.ABORTED),
                () -> assertThat(result.failure()).isSameAs(expected),
                () -> assertThat(result.diagnostics().codeIds()).containsExactly("AN0600"),
                () -> assertThat(result.diagnostics().get(0).message().toPlainString())
                        .isEqualTo("step limit of 1000 exceeded in lower"));
    }

    @Test
    @DisplayName("an already reported phase error suppresses the extra budget diagnostic")
    void doesNotDoubleReportBudgetAfterError() {
        final BudgetExceededException expected =
                new BudgetExceededException(BudgetDimension.STEPS, 1_000L, null);
        final PipelineResult<String> result = Pipeline
                .<String, String>start("lower", (context, input) -> {
                    context.diagnostics().error("specific failure");
                    throw expected;
                })
                .run("value");

        assertAll(
                () -> assertThat(result.status()).isSameAs(PipelineStatus.ABORTED),
                () -> assertThat(result.failure()).isSameAs(expected),
                () -> assertThat(result.diagnostics()).hasSize(1),
                () -> assertThat(result.diagnostics().get(0).message().toPlainString())
                        .isEqualTo("specific failure"),
                () -> assertThat(result.diagnostics().codeIds()).isEmpty());
    }

    @Test
    @DisplayName("an already emitted fatal diagnostic aborts without an additional pipeline code")
    void preservesFatalDiagnostic() {
        final AtomicReference<FatalDiagnosticException> expected = new AtomicReference<>();
        final Diagnostic fatal = Diagnostic.builder(Severity.ERROR, Message.text("fatal failure")).build();
        final PipelineResult<String> result = Pipeline
                .<String, String>start("lower", (context, input) -> {
                    final FatalDiagnosticException exception = context.diagnostics().fatal(fatal);
                    expected.set(exception);
                    throw exception;
                })
                .run("value");

        assertAll(
                () -> assertThat(result.status()).isSameAs(PipelineStatus.ABORTED),
                () -> assertThat(result.failure()).isSameAs(expected.get()),
                () -> assertThat(result.diagnostics()).hasSize(1),
                () -> assertThat(result.diagnostics().get(0)).isSameAs(fatal),
                () -> assertThat(result.diagnostics().codeIds()).isEmpty());
    }

    /**
     * Runs one budget-aborting phase.
     *
     * @param exception the exact exception to throw
     * @return the resulting abort value
     */
    @NotNull
    private static PipelineResult<String> abortWith(@NotNull final BudgetExceededException exception) {
        return Pipeline.<String, String>start("lower", (context, input) -> {
            throw exception;
        }).run("value");
    }

    /**
     * Asserts one dimension's literal code and rendered message.
     *
     * @param dimension the exhausted dimension
     * @param limit the reported limit
     * @param code the expected code id
     * @param message the expected literal message
     */
    private static void assertBudget(@NotNull final BudgetDimension dimension, final long limit,
                                     @NotNull final String code, @NotNull final String message) {
        final BudgetExceededException expected = new BudgetExceededException(dimension, limit, null);
        final PipelineResult<String> result = abortWith(expected);

        assertAll(
                () -> assertThat(result.status()).isSameAs(PipelineStatus.ABORTED),
                () -> assertThat(result.stoppedAt()).isEqualTo("lower"),
                () -> assertThat(result.failure()).isSameAs(expected),
                () -> assertThat(result.failedInput()).isNull(),
                () -> assertThat(result.diagnostics().codeIds()).containsExactly(code),
                () -> assertThat(result.diagnostics().get(0).message().toPlainString()).isEqualTo(message));
    }
}
