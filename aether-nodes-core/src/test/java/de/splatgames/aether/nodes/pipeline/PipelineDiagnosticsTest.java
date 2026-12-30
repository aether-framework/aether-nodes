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

import de.splatgames.aether.nodes.diagnostic.message.Arg;
import de.splatgames.aether.nodes.diagnostic.report.DiagnosticPolicy;
import de.splatgames.aether.nodes.diagnostic.report.Diagnostics;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalStateException;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies accepted-error deltas, collector ownership and collector lifecycle edge cases.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class PipelineDiagnosticsTest {

    @Test
    @DisplayName("stop-on-error stops only after a newly accepted error")
    void stopOnErrorUsesAcceptedErrorDelta() {
        final AtomicBoolean nextRan = new AtomicBoolean();
        final Pipeline<String, String> pipeline = Pipeline
                .<String, String>start("check", (context, input) -> {
                    context.diagnostics().error("invalid input");
                    return input;
                })
                .then("next", (context, input) -> {
                    nextRan.set(true);
                    return input;
                });

        final PipelineResult<String> result = pipeline.run("value");

        assertAll(
                () -> assertThat(result.status()).isSameAs(PipelineStatus.STOPPED_ON_ERRORS),
                () -> assertThat(result.stoppedAt()).isEqualTo("check"),
                () -> assertThat(result.output()).isNull(),
                () -> assertThat(result.failure()).isNull(),
                () -> assertThat(nextRan).isFalse());
    }

    @Test
    @DisplayName("warnings do not stop under the default diagnostic policy")
    void warningsDoNotStopByDefault() {
        final Pipeline<String, String> pipeline = Pipeline
                .<String, String>start("warn", (context, input) -> {
                    reportWarning(context.diagnostics());
                    return input;
                })
                .then("next", (context, input) -> input + "!");

        final PipelineResult<String> result = pipeline.run("value");

        assertAll(
                () -> assertThat(result.status()).isSameAs(PipelineStatus.COMPLETED),
                () -> assertThat(result.output()).isEqualTo("value!"),
                () -> assertThat(result.diagnostics().codeIds()).containsExactly("AN0501"));
    }

    @Test
    @DisplayName("warnings promoted to errors stop a stop-on-error phase")
    void promotedWarningsStop() {
        final DiagnosticPolicy policy = DiagnosticPolicy.builder().warningsAsErrors(true).build();
        final Pipeline<String, String> pipeline = Pipeline.<String, String>start("warn", (context, input) -> {
            reportWarning(context.diagnostics());
            return input;
        });

        final PipelineResult<String> result = pipeline.run(
                "value", RunOptions.defaults().withDiagnosticPolicy(policy));

        assertAll(
                () -> assertThat(result.status()).isSameAs(PipelineStatus.STOPPED_ON_ERRORS),
                () -> assertThat(result.diagnostics().hasErrors()).isTrue());
    }

    @Test
    @DisplayName("an appended continue policy permits later completion with retained errors")
    void appendedContinuePolicyPermitsCompletionWithErrors() {
        final Pipeline<String, Integer> pipeline = Pipeline
                .<String, String>start("first", (context, input) -> input)
                .then("check", ErrorPolicy.CONTINUE, (context, input) -> {
                    context.diagnostics().error("invalid input");
                    return input;
                })
                .then("tail", (context, input) -> input.length());

        final PipelineResult<Integer> result = pipeline.run("value");

        assertAll(
                () -> assertThat(result.status()).isSameAs(PipelineStatus.COMPLETED),
                () -> assertThat(result.output()).isEqualTo(5),
                () -> assertThat(result.stoppedAt()).isNull(),
                () -> assertThat(result.diagnostics().hasErrors()).isTrue());
    }

    @Test
    @DisplayName("continue permits later completion with retained errors")
    void continuePermitsCompletionWithErrors() {
        final Pipeline<String, Integer> pipeline = Pipeline
                .<String, String>start("check", (context, input) -> {
                    context.diagnostics().error("invalid input");
                    return input;
                })
                .then("measure", ErrorPolicy.CONTINUE, (context, input) -> input.length());
        final Phase<String, String> check = Phase.<String, String>of("check", (context, input) -> {
            context.diagnostics().error("invalid input");
            return input;
        }).withErrorPolicy(ErrorPolicy.CONTINUE);
        final Pipeline<String, Integer> continued =
                Pipeline.start(check).then("measure", (context, input) -> input.length());

        final PipelineResult<Integer> result = continued.run("value");

        assertAll(
                () -> assertThat(pipeline.phaseNames()).containsExactly("check", "measure"),
                () -> assertThat(result.status()).isSameAs(PipelineStatus.COMPLETED),
                () -> assertThat(result.output()).isEqualTo(5),
                () -> assertThat(result.stoppedAt()).isNull(),
                () -> assertThat(result.diagnostics().hasErrors()).isTrue(),
                () -> assertThat(result.outputOrThrow()).isEqualTo(5));
    }

    @Test
    @DisplayName("exact deduplication suppresses a repeated stop-on-error occurrence")
    void deduplicationControlsStopping() {
        final AtomicBoolean defaultTail = new AtomicBoolean();
        final AtomicBoolean testingTail = new AtomicBoolean();
        final Pipeline<String, String> defaultPipeline = duplicatePipeline(defaultTail);
        final Pipeline<String, String> testingPipeline = duplicatePipeline(testingTail);

        final PipelineResult<String> defaultResult = defaultPipeline.run("value");
        final PipelineResult<String> testingResult = testingPipeline.run(
                "value", RunOptions.defaults().withDiagnosticPolicy(DiagnosticPolicy.TESTING));

        assertAll(
                () -> assertThat(defaultResult.status()).isSameAs(PipelineStatus.COMPLETED),
                () -> assertThat(defaultTail).isTrue(),
                () -> assertThat(testingResult.status()).isSameAs(PipelineStatus.STOPPED_ON_ERRORS),
                () -> assertThat(testingResult.stoppedAt()).isEqualTo("second"),
                () -> assertThat(testingTail).isFalse());
    }

    @Test
    @DisplayName("caller-owned collectors remain open and ignore pre-existing errors for phase deltas")
    void preservesCallerCollectorOwnership() {
        final Diagnostics diagnostics = Diagnostics.create();
        diagnostics.error("pre-existing");
        final PipelineResult<String> result = Pipeline
                .<String, String>start("identity", (context, input) -> input)
                .run("value", RunOptions.defaults().withDiagnostics(diagnostics));

        assertAll(
                () -> assertThat(result.status()).isSameAs(PipelineStatus.COMPLETED),
                () -> assertThat(diagnostics.isFinished()).isFalse(),
                () -> assertThat(result.diagnostics().all()).isEqualTo(diagnostics.snapshot().all()));
    }

    @Test
    @DisplayName("a non-retaining caller collector can stop while returning an empty diagnostic list")
    void supportsNonRetainingCollector() {
        final Diagnostics diagnostics = Diagnostics.builder().retain(false).build();
        final PipelineResult<String> result = Pipeline
                .<String, String>start("check", (context, input) -> {
                    context.diagnostics().error("invalid");
                    return input;
                })
                .run("value", RunOptions.defaults().withDiagnostics(diagnostics));

        assertAll(
                () -> assertThat(result.status()).isSameAs(PipelineStatus.STOPPED_ON_ERRORS),
                () -> assertThat(result.diagnostics()).isEmpty(),
                () -> assertThat(diagnostics.isFinished()).isFalse());
    }

    @Test
    @DisplayName("finished and joined supplied collectors are rejected before a phase runs")
    void rejectsUnusableCollectors() {
        final AtomicBoolean ran = new AtomicBoolean();
        final Pipeline<String, String> pipeline = Pipeline.<String, String>start("p", (context, input) -> {
            ran.set(true);
            return input;
        });
        final Diagnostics finished = Diagnostics.create();
        finished.finish();
        final Diagnostics parent = Diagnostics.create();
        final Diagnostics joined = parent.fork();
        parent.join(joined);

        assertAll(
                () -> assertThatIllegalStateException()
                        .isThrownBy(() -> pipeline.run("value", RunOptions.defaults().withDiagnostics(finished)))
                        .withMessage("the supplied diagnostic collector is already finished"),
                () -> assertThatIllegalStateException()
                        .isThrownBy(() -> pipeline.run("value", RunOptions.defaults().withDiagnostics(joined))),
                () -> assertThat(ran).isFalse());
    }

    @Test
    @DisplayName("linear phases read run seeds without gaining artifact production")
    void exposesSeedsToLinearPhases() {
        final ArtifactKey<String> prefix = ArtifactKey.of("prefix");
        final PipelineResult<String> result = Pipeline
                .<String, String>start("prefix", (context, input) -> context.require(prefix) + input)
                .run("value", RunOptions.defaults().withSeed(prefix, "seed:"));

        assertAll(
                () -> assertThat(result.status()).isSameAs(PipelineStatus.COMPLETED),
                () -> assertThat(result.output()).isEqualTo("seed:value"));
    }

    @Test
    @DisplayName("an escaped context rejects collector access after the run")
    void invalidatesEscapedContext() {
        final AtomicReference<PhaseContext> captured = new AtomicReference<>();
        final PipelineResult<String> result = Pipeline
                .<String, String>start("capture", (context, input) -> {
                    captured.set(context);
                    return input;
                })
                .run("value");

        assertAll(
                () -> assertThat(result.status()).isSameAs(PipelineStatus.COMPLETED),
                () -> assertThatIllegalStateException().isThrownBy(() -> captured.get().diagnostics())
                        .withMessage("the phase context of capture is no longer valid"));
    }

    @Test
    @DisplayName("an unjoined phase fork is diagnosed when the owned collector finishes")
    void collectorReportsUnjoinedFork() {
        final AtomicReference<Diagnostics> leaked = new AtomicReference<>();
        final PipelineResult<String> result = Pipeline
                .<String, String>start("fork", (context, input) -> {
                    leaked.set(context.diagnostics().fork());
                    return input;
                })
                .run("value");

        assertAll(
                () -> assertThat(leaked.get()).isNotNull(),
                () -> assertThat(result.status()).isSameAs(PipelineStatus.COMPLETED),
                () -> assertThat(result.diagnostics().hasErrors()).isTrue());
    }

    /**
     * Creates three phases where the first two emit the same error.
     *
     * @param tailRan flag set only by the third phase
     * @return a new pipeline configured to continue after the first occurrence
     */
    @NotNull
    private static Pipeline<String, String> duplicatePipeline(@NotNull final AtomicBoolean tailRan) {
        final Phase<String, String> first = Phase.<String, String>of("first", (context, input) -> {
            context.diagnostics().error("same diagnostic");
            return input;
        }).withErrorPolicy(ErrorPolicy.CONTINUE);
        return Pipeline.start(first)
                .then("second", (context, input) -> {
                    context.diagnostics().error("same diagnostic");
                    return input;
                })
                .then("tail", (context, input) -> {
                    tailRan.set(true);
                    return input;
                });
    }

    /**
     * Emits the one warning code available to the pipeline package.
     *
     * @param diagnostics the run collector
     */
    private static void reportWarning(@NotNull final Diagnostics diagnostics) {
        diagnostics.report(PipelineCodes.DUMP_FAILED, null,
                Arg.code("phase", "warn"), Arg.code("exception", "java.io.IOException"));
    }
}
