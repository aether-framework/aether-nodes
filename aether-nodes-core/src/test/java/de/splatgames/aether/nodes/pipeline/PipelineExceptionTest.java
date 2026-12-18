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
import de.splatgames.aether.nodes.control.ControlCodes;
import de.splatgames.aether.nodes.diagnostic.DiagnosticList;
import de.splatgames.aether.nodes.diagnostic.message.Arg;
import de.splatgames.aether.nodes.diagnostic.report.Diagnostics;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies pipeline exception payload identity, cause and inherited message formatting.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class PipelineExceptionTest {

    @Test
    @DisplayName("exception retains the exact stopped result and its diagnostic list")
    void retainsStoppedResult() {
        final Diagnostics diagnostics = Diagnostics.create();
        diagnostics.report(ControlCodes.STEP_LIMIT_EXCEEDED, null,
                Arg.number("limit", 10L), Arg.text("label", " in check"));
        final DiagnosticList list = diagnostics.snapshot();
        final PipelineResult<String> result = new PipelineResult<>(
                PipelineStatus.STOPPED_ON_ERRORS, null, "check", null, null, list, List.of());

        final PipelineException exception = new PipelineException(result);

        assertAll(
                () -> assertThat(exception.result()).isSameAs(result),
                () -> assertThat(exception.diagnostics()).isSameAs(list),
                () -> assertThat(exception.getCause()).isNull(),
                () -> assertThat(exception.getMessage())
                        .isEqualTo("error[AN0600]: step limit of 10 exceeded in check"));
    }

    @Test
    @DisplayName("exception uses the result failure as its cause")
    void retainsFailureCause() {
        final BudgetExceededException failure =
                new BudgetExceededException(BudgetDimension.STEPS, 10L, "check");
        final PipelineResult<String> result = new PipelineResult<>(
                PipelineStatus.ABORTED, null, "check", failure, null, DiagnosticList.empty(), List.of());

        final PipelineException exception = new PipelineException(result);

        assertThat(exception.getCause()).isSameAs(failure);
    }

    @Test
    @DisplayName("empty retained diagnostics produce the stable fallback message")
    void formatsEmptyDiagnostics() {
        final IllegalStateException failure = new IllegalStateException("broken");
        final PipelineResult<String> result = new PipelineResult<>(
                PipelineStatus.FAILED, null, "check", failure, "input", DiagnosticList.empty(), List.of());

        final PipelineException exception = new PipelineException(result);

        assertThat(exception.getMessage()).isEqualTo("compilation failed without diagnostics");
    }

    @Test
    @DisplayName("constructor rejects a null result by parameter name")
    void rejectsNullResult() {
        assertThatNullPointerException().isThrownBy(() -> new PipelineException(null)).withMessage("result");
    }
}
