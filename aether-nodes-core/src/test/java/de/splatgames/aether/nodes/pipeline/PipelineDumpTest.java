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

import de.splatgames.aether.nodes.diagnostic.report.DiagnosticPolicy;
import de.splatgames.aether.nodes.diagnostic.report.Diagnostics;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatIllegalStateException;
import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertThrows;

/**
 * Verifies requested dumps, failure diagnostics, validation and ordering.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class PipelineDumpTest {

    @Test
    @DisplayName("a requested dump receives the successful artifact before the next phase")
    void writesRequestedDump() {
        final StringBuilder target = new StringBuilder();
        final Pipeline<String, Integer> pipeline = Pipeline
                .start(Phase.of("parse", (PhaseContext context, String input) -> input.trim())
                        .withDumper((artifact, out) -> out.append('[').append(artifact).append(']')))
                .then("measure", (context, input) -> {
                    assertThat(target.toString()).isEqualTo("[value]");
                    return input.length();
                });

        final PipelineResult<Integer> result = pipeline.run(
                " value ", RunOptions.defaults().withDumpAfter("parse", target));

        assertAll(
                () -> assertThat(result.status()).isSameAs(PipelineStatus.COMPLETED),
                () -> assertThat(result.output()).isEqualTo(5),
                () -> assertThat(target.toString()).isEqualTo("[value]"));
    }

    @Test
    @DisplayName("a dump failure reports one warning and execution continues")
    void convertsDumperFailureToWarning() {
        final AtomicBoolean nextRan = new AtomicBoolean();
        final Phase<String, String> phase = Phase.of("parse", (PhaseContext context, String input) -> input)
                .withDumper((artifact, out) -> {
                    throw new IOException("closed target");
                });
        final Pipeline<String, String> pipeline = Pipeline.start(phase).then("next", (context, input) -> {
            nextRan.set(true);
            return input + "!";
        });

        final PipelineResult<String> result = pipeline.run(
                "value", RunOptions.defaults().withDumpAfter("parse", new StringBuilder()));

        assertAll(
                () -> assertThat(result.status()).isSameAs(PipelineStatus.COMPLETED),
                () -> assertThat(result.output()).isEqualTo("value!"),
                () -> assertThat(nextRan).isTrue(),
                () -> assertThat(result.diagnostics().codeIds()).containsExactly("AN0501"),
                () -> assertThat(result.diagnostics().get(0).message().toPlainString())
                        .isEqualTo("could not dump the artifact of phase `parse`: `java.io.IOException`"));
    }

    @Test
    @DisplayName("a dump warning does not alter the completed phase error delta")
    void readsErrorDeltaBeforeDump() {
        final DiagnosticPolicy policy = DiagnosticPolicy.builder().warningsAsErrors(true).build();
        final Phase<String, String> phase = Phase.<String, String>of("parse", (context, input) -> input)
                .withDumper((artifact, out) -> {
                    throw new IOException("closed target");
                });
        final Pipeline<String, String> pipeline = Pipeline.start(phase)
                .then("next", (context, input) -> input + "!");

        final PipelineResult<String> result = pipeline.run("value", RunOptions.defaults()
                .withDiagnosticPolicy(policy)
                .withDumpAfter("parse", new StringBuilder()));

        assertAll(
                () -> assertThat(result.status()).isSameAs(PipelineStatus.COMPLETED),
                () -> assertThat(result.output()).isEqualTo("value!"),
                () -> assertThat(result.stoppedAt()).isNull(),
                () -> assertThat(result.diagnostics().codeIds()).containsExactly("AN0501"),
                () -> assertThat(result.diagnostics().hasErrors()).isTrue());
    }

    @Test
    @DisplayName("a virtual machine error from a dumper propagates and leaves the collector open")
    void propagatesVirtualMachineErrorFromDumper() {
        final Diagnostics diagnostics = Diagnostics.create();
        final TestVirtualMachineError expected = new TestVirtualMachineError();
        final Phase<String, String> phase = Phase.<String, String>of("parse", (context, input) -> input)
                .withDumper((artifact, out) -> {
                    throw expected;
                });
        final Pipeline<String, String> pipeline = Pipeline.start(phase);

        final TestVirtualMachineError thrown = assertThrows(TestVirtualMachineError.class,
                () -> pipeline.run("value", RunOptions.defaults()
                        .withDiagnostics(diagnostics)
                        .withDumpAfter("parse", new StringBuilder())));

        assertAll(
                () -> assertThat(thrown).isSameAs(expected),
                () -> assertThat(diagnostics.isFinished()).isFalse(),
                () -> assertThat(diagnostics.snapshot()).isEmpty());
    }

    @Test
    @DisplayName("dump validation rejects unknown names and missing dumpers before phases run")
    void validatesBeforeExecution() {
        final AtomicBoolean ran = new AtomicBoolean();
        final Pipeline<String, String> pipeline = Pipeline.start("parse", (context, input) -> {
            ran.set(true);
            return input;
        });

        assertAll(
                () -> assertThatIllegalArgumentException().isThrownBy(() -> pipeline.run(
                                "value", RunOptions.defaults().withDumpAfter("missing", new StringBuilder())))
                        .withMessage("no phase named \"missing\" exists in this pipeline"),
                () -> assertThatIllegalStateException().isThrownBy(() -> pipeline.run(
                                "value", RunOptions.defaults().withDumpAfter("parse", new StringBuilder())))
                        .withMessage("phase \"parse\" has no dumper; "
                                + "call Phase.withDumper before requesting a dump"),
                () -> assertThat(ran).isFalse());
    }

    @Test
    @DisplayName("dump validation reports the first registered problem")
    void validatesInRegistrationOrder() {
        final Pipeline<String, String> pipeline = Pipeline.start("parse", (context, input) -> input);
        final RunOptions unknownFirst = RunOptions.defaults()
                .withDumpAfter("missing", new StringBuilder())
                .withDumpAfter("parse", new StringBuilder());
        final RunOptions missingDumperFirst = RunOptions.defaults()
                .withDumpAfter("parse", new StringBuilder())
                .withDumpAfter("missing", new StringBuilder());

        assertAll(
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> pipeline.run("value", unknownFirst))
                        .withMessage("no phase named \"missing\" exists in this pipeline"),
                () -> assertThatIllegalStateException()
                        .isThrownBy(() -> pipeline.run("value", missingDumperFirst))
                        .withMessageStartingWith("phase \"parse\" has no dumper"));
    }

    @Test
    @DisplayName("a repeated dump setting writes only to its replacement target")
    void replacesDumpTarget() {
        final StringBuilder first = new StringBuilder();
        final StringBuilder second = new StringBuilder();
        final Phase<String, String> phase = Phase.of("parse", (PhaseContext context, String input) -> input)
                .withDumper((artifact, out) -> out.append(artifact));
        final RunOptions options = RunOptions.defaults()
                .withDumpAfter("parse", first)
                .withDumpAfter("parse", second);

        final PipelineResult<String> result = Pipeline.start(phase).run("value", options);

        assertAll(
                () -> assertThat(result.status()).isSameAs(PipelineStatus.COMPLETED),
                () -> assertThat(first).isEmpty(),
                () -> assertThat(second.toString()).isEqualTo("value"));
    }

    @Test
    @DisplayName("a per-unit dumper receives the complete result after all unit hooks")
    void dumpsCompletePerUnitResultAfterUnitHooks() {
        final List<String> events = new ArrayList<>();
        final AtomicReference<List<Integer>> dumped = new AtomicReference<>();
        final StringBuilder target = new StringBuilder();
        final Phase<List<Integer>, List<Integer>> phase = Phase
                .<Integer, Integer>forEach("increment", (context, input) -> input + 1)
                .withDumper((artifact, out) -> {
                    dumped.set(artifact);
                    events.add("dump");
                    out.append(artifact.toString());
                });
        final PipelineListener listener = new PipelineListener() {
            // Records a completed unit before the phase-level dump.
            @SuppressWarnings("RequireJavadocPresent")
            @Override
            public void afterUnit(@NotNull final String phase, final int unit, final long nanos) {
                events.add("afterUnit." + unit);
            }
        };

        final PipelineResult<List<Integer>> result = Pipeline.start(phase).run(List.of(1, 2), RunOptions.defaults()
                .withDumpAfter("increment", target)
                .withListener(listener));

        assertAll(
                () -> assertThat(result.status()).isSameAs(PipelineStatus.COMPLETED),
                () -> assertThat(result.output()).containsExactly(2, 3),
                () -> assertThat(dumped.get()).isSameAs(result.output()),
                () -> assertThat(target.toString()).isEqualTo("[2, 3]"),
                () -> assertThat(events).containsExactly("afterUnit.0", "afterUnit.1", "dump"));
    }

    @Test
    @DisplayName("dumping occurs before the successful after-phase hook")
    void dumpsBeforeAfterPhase() {
        final List<String> events = new ArrayList<>();
        final Phase<String, String> phase = Phase.of("parse", (PhaseContext context, String input) -> input)
                .withDumper((artifact, out) -> {
                    events.add("dump");
                    out.append(artifact);
                });
        final PipelineListener listener = new PipelineListener() {
            /**
             * Records the successful callback.
             *
             * @param name the phase name
             * @param artifact the output
             * @param nanos the elapsed time
             */
            @Override
            public void afterPhase(@NotNull final String name, @NotNull final Object artifact, final long nanos) {
                events.add("afterPhase");
            }
        };

        Pipeline.start(phase).run("value", RunOptions.defaults()
                .withDumpAfter("parse", new StringBuilder())
                .withListener(listener));

        assertThat(events).containsExactly("dump", "afterPhase");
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
