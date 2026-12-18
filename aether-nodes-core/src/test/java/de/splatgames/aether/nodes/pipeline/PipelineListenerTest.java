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

import de.splatgames.aether.nodes.control.CancelledException;
import de.splatgames.aether.nodes.diagnostic.Diagnostic;
import de.splatgames.aether.nodes.diagnostic.DiagnosticList;
import de.splatgames.aether.nodes.diagnostic.Severity;
import de.splatgames.aether.nodes.diagnostic.message.Message;
import de.splatgames.aether.nodes.diagnostic.report.Diagnostics;
import de.splatgames.aether.nodes.diagnostic.report.FatalDiagnosticException;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;

/**
 * Verifies default hooks, full-run callback sequences and listener failure isolation.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class PipelineListenerTest {

    @Test
    @DisplayName("all default methods are no-ops")
    void defaultsAreNoOps() {
        final PipelineListener listener = new PipelineListener() { };
        final PipelineResult<String> result = new PipelineResult<>(PipelineStatus.COMPLETED, "value", null, null,
                null, DiagnosticList.empty(), List.of());

        assertDoesNotThrow(() -> {
            listener.beforePipeline(List.of("p"));
            listener.beforePhase("p");
            listener.afterPhase("p", "value", 0L);
            listener.afterPhaseFailed("p", new RuntimeException("ignored"));
            listener.afterPipeline(result);
        });
    }

    @Test
    @DisplayName("the interface declares no abstract methods")
    void remainsNonFunctional() {
        final Method[] abstractMethods = Arrays.stream(PipelineListener.class.getMethods())
                .filter(method -> Modifier.isAbstract(method.getModifiers()))
                .toArray(Method[]::new);

        assertThat(abstractMethods).isEmpty();
    }

    @Test
    @DisplayName("a successful run emits the complete callback sequence")
    void successfulSequenceIsStable() {
        final List<String> events = new ArrayList<>();
        final AtomicReference<PipelineResult<?>> observed = new AtomicReference<>();
        final PipelineListener listener = recordingListener(events, observed);
        final PipelineResult<String> result = Pipeline
                .<String, String>start("a", (context, input) -> input + "a")
                .then("b", (context, input) -> input + "b")
                .run("", RunOptions.defaults().withListener(listener));

        assertAll(
                () -> assertThat(events).containsExactly(
                        "beforePipeline", "beforePhase(a)", "afterPhase(a)",
                        "beforePhase(b)", "afterPhase(b)", "afterPipeline"),
                () -> assertThat(observed.get()).isSameAs(result));
    }

    @Test
    @DisplayName("a failed run emits failed-phase instead of successful-phase callback")
    void failedSequenceIsStable() {
        final List<String> events = new ArrayList<>();
        final AtomicReference<PipelineResult<?>> observed = new AtomicReference<>();
        final PipelineListener listener = recordingListener(events, observed);
        final PipelineResult<String> result = Pipeline
                .<String, String>start("a", (context, input) -> input + "a")
                .<String>then("b", (context, input) -> {
                    throw new IllegalStateException("broken");
                })
                .run("", RunOptions.defaults().withListener(listener));

        assertAll(
                () -> assertThat(result.status()).isSameAs(PipelineStatus.FAILED),
                () -> assertThat(events).containsExactly(
                        "beforePipeline", "beforePhase(a)", "afterPhase(a)",
                        "beforePhase(b)", "afterPhaseFailed(b)", "afterPipeline"),
                () -> assertThat(observed.get()).isSameAs(result));
    }

    @Test
    @DisplayName("a stop on errors emits successful but no failed-phase callback")
    void stoppedOnErrorsSequenceIsStable() {
        final List<String> events = new ArrayList<>();
        final AtomicReference<PipelineResult<?>> observed = new AtomicReference<>();
        final PipelineListener listener = recordingListener(events, observed);
        final PipelineResult<String> result = Pipeline
                .<String, String>start("check", (context, input) -> {
                    context.diagnostics().error("invalid input");
                    return input;
                })
                .then("next", (context, input) -> input)
                .run("value", RunOptions.defaults().withListener(listener));

        assertAll(
                () -> assertThat(result.status()).isSameAs(PipelineStatus.STOPPED_ON_ERRORS),
                () -> assertThat(result.stoppedAt()).isEqualTo("check"),
                () -> assertThat(events).containsExactly(
                        "beforePipeline", "beforePhase(check)", "afterPhase(check)", "afterPipeline"),
                () -> assertThat(observed.get()).isSameAs(result));
    }

    @Test
    @DisplayName("a listener disabled by an earlier hook receives no final callback")
    void skipsDisabledListenerAtRunCompletion() {
        final List<String> events = new ArrayList<>();
        final PipelineListener listener = new PipelineListener() {
            /**
             * Records and fails the first phase callback.
             *
             * @param phase the phase name
             */
            @Override
            public void beforePhase(@NotNull final String phase) {
                events.add("beforePhase");
                throw new IllegalStateException("broken");
            }

            /**
             * Records an unexpected final callback.
             *
             * @param result the completed result
             */
            @Override
            public void afterPipeline(@NotNull final PipelineResult<?> result) {
                events.add("afterPipeline");
            }
        };

        final PipelineResult<String> result = Pipeline
                .<String, String>start("p", (context, input) -> input)
                .run("value", RunOptions.defaults().withListener(listener));

        assertAll(
                () -> assertThat(result.status()).isSameAs(PipelineStatus.COMPLETED),
                () -> assertThat(result.diagnostics().codeIds()).containsExactly("AN0502"),
                () -> assertThat(events).containsExactly("beforePhase"));
    }

    @Test
    @DisplayName("a final-hook failure is discarded after the result is built")
    void discardsAfterPipelineFailure() {
        final PipelineListener listener = new PipelineListener() {
            /**
             * Raises a late failure.
             *
             * @param result the final result
             */
            @Override
            public void afterPipeline(@NotNull final PipelineResult<?> result) {
                throw new IllegalStateException("late failure");
            }
        };

        final PipelineResult<String> result = Pipeline
                .<String, String>start("p", (context, input) -> input)
                .run("value", RunOptions.defaults().withListener(listener));

        assertAll(
                () -> assertThat(result.status()).isSameAs(PipelineStatus.COMPLETED),
                () -> assertThat(result.diagnostics()).isEmpty());
    }

    @Test
    @DisplayName("control-flow throwables from listeners become listener bugs without changing run status")
    void isolatesControlFlowThrowables() {
        final Diagnostics source = Diagnostics.create();
        final FatalDiagnosticException fatal = source.fatal(
                Diagnostic.builder(Severity.ERROR, Message.text("fatal listener")).build());
        final PipelineListener cancelled = throwingListener(CancelledException.shared());
        final PipelineListener fatalListener = throwingListener(fatal);

        final PipelineResult<String> cancelledResult = Pipeline
                .<String, String>start("p", (context, input) -> input)
                .run("value", RunOptions.defaults().withListener(cancelled));
        final PipelineResult<String> fatalResult = Pipeline
                .<String, String>start("p", (context, input) -> input)
                .run("value", RunOptions.defaults().withListener(fatalListener));

        assertAll(
                () -> assertThat(cancelledResult.status()).isSameAs(PipelineStatus.COMPLETED),
                () -> assertThat(cancelledResult.diagnostics().codeIds()).containsExactly("AN0502"),
                () -> assertThat(fatalResult.status()).isSameAs(PipelineStatus.COMPLETED),
                () -> assertThat(fatalResult.diagnostics().codeIds()).containsExactly("AN0502"));
    }

    /**
     * Creates a listener recording every callback kind.
     *
     * @param events the ordered event list
     * @param observed result receiver
     * @return a new recording listener
     */
    @NotNull
    private static PipelineListener recordingListener(@NotNull final List<String> events,
                                                       @NotNull final AtomicReference<PipelineResult<?>> observed) {
        return new PipelineListener() {
            /**
             * Records run entry.
             *
             * @param phases the phase names
             */
            @Override
            public void beforePipeline(@NotNull final List<String> phases) {
                events.add("beforePipeline");
            }

            /**
             * Records phase entry.
             *
             * @param phase the phase name
             */
            @Override
            public void beforePhase(@NotNull final String phase) {
                events.add("beforePhase(" + phase + ")");
            }

            /**
             * Records phase success.
             *
             * @param phase the phase name
             * @param artifact the output
             * @param nanos the elapsed time
             */
            @Override
            public void afterPhase(@NotNull final String phase, @NotNull final Object artifact, final long nanos) {
                events.add("afterPhase(" + phase + ")");
            }

            /**
             * Records phase failure.
             *
             * @param phase the phase name
             * @param failure the throwable
             */
            @Override
            public void afterPhaseFailed(@NotNull final String phase, @NotNull final Throwable failure) {
                events.add("afterPhaseFailed(" + phase + ")");
            }

            /**
             * Records run exit.
             *
             * @param result the final result
             */
            @Override
            public void afterPipeline(@NotNull final PipelineResult<?> result) {
                events.add("afterPipeline");
                observed.set(result);
            }
        };
    }

    /**
     * Creates a listener that raises one throwable from its first phase hook.
     *
     * @param failure the throwable to raise
     * @return a new failing listener
     */
    @NotNull
    private static PipelineListener throwingListener(@NotNull final RuntimeException failure) {
        return new PipelineListener() {
            /**
             * Raises the configured failure.
             *
             * @param phase the phase name
             */
            @Override
            public void beforePhase(@NotNull final String phase) {
                throw failure;
            }
        };
    }
}
