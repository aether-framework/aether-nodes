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

import de.splatgames.aether.nodes.diagnostic.report.Diagnostics;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertThrows;

/**
 * Verifies execution-order guarantees and unexpected phase failure conversion.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class PipelineRunnerTest {

    @Test
    @DisplayName("after-phase listener bugs do not trip stop-on-error for the completed phase")
    void readsErrorDeltaBeforeAfterPhase() {
        final Diagnostics diagnostics = Diagnostics.create();
        final PipelineListener listener = new PipelineListener() {
            /**
             * Emits a listener-side bug.
             *
             * @param phase the phase name
             * @param artifact the output
             * @param nanos the elapsed time
             */
            @Override
            public void afterPhase(@NotNull final String phase, @NotNull final Object artifact, final long nanos) {
                diagnostics.bug(null, "listener-side bug");
            }
        };
        final PipelineResult<String> result = Pipeline
                .<String, String>start("p", (context, input) -> input)
                .run("value", RunOptions.defaults().withDiagnostics(diagnostics).withListener(listener));

        assertAll(
                () -> assertThat(result.status()).isSameAs(PipelineStatus.COMPLETED),
                () -> assertThat(result.output()).isEqualTo("value"),
                () -> assertThat(result.diagnostics().hasErrors()).isTrue());
    }

    @Test
    @DisplayName("phase failure diagnostic is visible before the failed-phase callback")
    void reportsFailureBeforeFailedHook() {
        final Diagnostics diagnostics = Diagnostics.create();
        final AtomicBoolean sawFailureCode = new AtomicBoolean();
        final PipelineListener listener = new PipelineListener() {
            /**
             * Inspects diagnostics after phase failure.
             *
             * @param phase the phase name
             * @param failure the phase failure
             */
            @Override
            public void afterPhaseFailed(@NotNull final String phase, @NotNull final Throwable failure) {
                sawFailureCode.set(diagnostics.snapshot().codeIds().contains("AN0500"));
            }
        };
        final PipelineResult<String> result = Pipeline
                .<String, String>start("p", (context, input) -> {
                    throw new IllegalStateException("broken");
                })
                .run("value", RunOptions.defaults().withDiagnostics(diagnostics).withListener(listener));

        assertAll(
                () -> assertThat(result.status()).isSameAs(PipelineStatus.FAILED),
                () -> assertThat(sawFailureCode).isTrue());
    }

    @Test
    @DisplayName("a null phase return becomes a failed result with a synthetic exception")
    void convertsNullReturnToFailure() {
        final PipelineResult<String> result = Pipeline
                .<String, String>start("p", (context, input) -> null)
                .run("value");

        assertAll(
                () -> assertThat(result.status()).isSameAs(PipelineStatus.FAILED),
                () -> assertThat(result.failure()).isInstanceOf(NullPointerException.class)
                        .hasMessage("the phase function returned null"),
                () -> assertThat(result.failedInput()).isEqualTo("value"),
                () -> assertThat(result.diagnostics().get(0).message().toPlainString())
                        .isEqualTo("phase `p` threw `java.lang.NullPointerException`: "
                                + "the phase function returned null"));
    }

    @Test
    @DisplayName("a message-less phase exception uses the documented fallback")
    void formatsMessageLessFailure() {
        final PipelineResult<String> result = Pipeline
                .<String, String>start("p", (context, input) -> {
                    throw new IllegalStateException();
                })
                .run("value");

        assertThat(result.diagnostics().get(0).message().toPlainString())
                .isEqualTo("phase `p` threw `java.lang.IllegalStateException`: no message");
    }

    @Test
    @DisplayName("an anonymous phase exception is rendered by binary class name")
    void formatsAnonymousFailure() {
        final RuntimeException failure = new RuntimeException("broken") { };
        final PipelineResult<String> result = Pipeline
                .<String, String>start("p", (context, input) -> {
                    throw failure;
                })
                .run("value");

        assertAll(
                () -> assertThat(failure.getClass().getSimpleName()).isEmpty(),
                () -> assertThat(result.diagnostics().get(0).message().toPlainString())
                        .contains(failure.getClass().getName()).doesNotContain("threw ``:"));
    }

    @Test
    @DisplayName("unexpected failure retains the exact intermediate input handed to its phase")
    void retainsFailedIntermediateInput() {
        final Object intermediate = new Object();
        final IllegalStateException failure = new IllegalStateException("broken");
        final PipelineResult<String> result = Pipeline
                .<String, Object>start("first", (context, input) -> intermediate)
                .<String>then("second", (context, input) -> {
                    throw failure;
                })
                .run("source");

        assertAll(
                () -> assertThat(result.status()).isSameAs(PipelineStatus.FAILED),
                () -> assertThat(result.failure()).isSameAs(failure),
                () -> assertThat(result.failedInput()).isSameAs(intermediate));
    }

    @Test
    @DisplayName("a virtual machine error propagates and leaves the supplied collector open")
    void propagatesVirtualMachineError() {
        final Diagnostics diagnostics = Diagnostics.create();
        final TestVirtualMachineError expected = new TestVirtualMachineError();
        final AtomicReference<PhaseContext> captured = new AtomicReference<>();
        final Pipeline<String, String> pipeline = Pipeline.<String, String>start("p", (context, input) -> {
            captured.set(context);
            throw expected;
        });

        final TestVirtualMachineError thrown = assertThrows(TestVirtualMachineError.class,
                () -> pipeline.run("value", RunOptions.defaults().withDiagnostics(diagnostics)));

        assertAll(
                () -> assertThat(thrown).isSameAs(expected),
                () -> assertThat(diagnostics.isFinished()).isFalse(),
                () -> assertThat(diagnostics.snapshot()).isEmpty(),
                () -> assertThrows(IllegalStateException.class, () -> captured.get().diagnostics()));
    }

    /**
     * Supplies a harmless fatal VM error for propagation assertions.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class TestVirtualMachineError extends VirtualMachineError {

        /**
         * Serialization identity for the test throwable.
         */
        private static final long serialVersionUID = 1L;

        /**
         * Creates the test-only fatal error.
         */
        private TestVirtualMachineError() {
            super("test VM failure");
        }
    }
}
