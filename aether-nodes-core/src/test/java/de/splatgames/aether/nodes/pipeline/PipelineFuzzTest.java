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

import com.code_intelligence.jazzer.api.FuzzedDataProvider;
import com.code_intelligence.jazzer.junit.FuzzTest;
import de.splatgames.aether.nodes.control.BudgetDimension;
import de.splatgames.aether.nodes.control.BudgetExceededException;
import de.splatgames.aether.nodes.control.Cancellation;
import de.splatgames.aether.nodes.control.CancelledException;
import de.splatgames.aether.nodes.diagnostic.message.Arg;
import de.splatgames.aether.nodes.diagnostic.report.Diagnostics;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Fuzzes bounded linear phase machines across terminal behaviours and run option shapes.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class PipelineFuzzTest {

    /**
     * Maximum phase count generated from one input.
     */
    private static final int MAX_PHASES = 16;

    @FuzzTest
    @DisplayName("generated phase machines preserve result and timing invariants")
    void statusMachineHoldsInvariants(@NotNull final FuzzedDataProvider data) {
        final int phaseCount = data.consumeInt(1, MAX_PHASES);
        final int[] behaviours = new int[phaseCount];
        final ErrorPolicy[] policies = new ErrorPolicy[phaseCount];
        for (int index = 0; index < phaseCount; index++) {
            behaviours[index] = data.consumeInt(0, 6);
            policies[index] = data.consumeBoolean() ? ErrorPolicy.STOP_ON_ERROR : ErrorPolicy.CONTINUE;
        }
        final Pipeline<Integer, Integer> pipeline = pipeline(behaviours, policies);
        final boolean callerOwned = data.consumeBoolean();
        final Diagnostics caller = callerOwned ? Diagnostics.create() : null;
        RunOptions options = RunOptions.defaults();
        if (caller != null) {
            options = options.withDiagnostics(caller);
        }
        final boolean cancelledBeforeFirstPhase = data.consumeBoolean();
        if (cancelledBeforeFirstPhase) {
            options = options.withCancellation(cancelledToken());
        }
        final int listenerCount = data.consumeInt(0, 2);
        for (int index = 0; index < listenerCount; index++) {
            options = options.withListener(new PipelineListener() { });
        }
        if (data.consumeBoolean()) {
            options = options.withDumpAfter("p0", new StringBuilder());
        }

        final PipelineResult<Integer> result = pipeline.run(0, options);
        final List<String> phaseNames = pipeline.phaseNames();

        assertAll(
                () -> assertThat(result.status() == PipelineStatus.COMPLETED).isEqualTo(result.output() != null),
                () -> assertThat(result.status() == PipelineStatus.COMPLETED).isEqualTo(result.stoppedAt() == null),
                () -> assertThat(result.failure() != null).isEqualTo(
                        result.status() == PipelineStatus.CANCELLED
                                || result.status() == PipelineStatus.ABORTED
                                || result.status() == PipelineStatus.FAILED),
                () -> assertThat(result.failedInput() == null || result.status() == PipelineStatus.FAILED).isTrue(),
                () -> assertThat(result.timings()).extracting(PhaseTiming::phase)
                        .containsExactlyElementsOf(phaseNames.subList(0, result.timings().size())),
                () -> assertTimingLength(result, phaseNames, cancelledBeforeFirstPhase),
                () -> assertThat(result.diagnostics().codeIds().stream()
                        .filter("AN0500"::equals).count()).isEqualTo(
                                result.status() == PipelineStatus.FAILED ? 1L : 0L),
                () -> assertThat(caller == null || !caller.isFinished()).isTrue());
    }

    /**
     * Builds a chain whose phases use only integer artifacts and have dumpers available.
     *
     * @param behaviours generated phase behaviours
     * @param policies generated error policies
     * @return the bounded generated pipeline
     */
    @NotNull
    private static Pipeline<Integer, Integer> pipeline(@NotNull final int[] behaviours,
                                                       @NotNull final ErrorPolicy[] policies) {
        final Phase<Integer, Integer> first = phase(0, behaviours[0], policies[0]);
        Pipeline<Integer, Integer> pipeline = Pipeline.start(first);
        for (int index = 1; index < behaviours.length; index++) {
            pipeline = pipeline.then(phase(index, behaviours[index], policies[index]));
        }
        return pipeline;
    }

    /**
     * Creates one generated phase with a deterministic unique diagnostic message.
     *
     * @param index zero-based phase index
     * @param behaviour behaviour selector from zero through six
     * @param policy successful-phase error policy
     * @return a phase descriptor with a simple integer dumper
     */
    @NotNull
    private static Phase<Integer, Integer> phase(final int index, final int behaviour,
                                                 @NotNull final ErrorPolicy policy) {
        return Phase.<Integer, Integer>of("p" + index, (context, input) -> switch (behaviour) {
            case 0 -> input + 1;
            case 1 -> {
                context.diagnostics().error("error " + index);
                yield input + 1;
            }
            case 2 -> {
                context.diagnostics().report(PipelineCodes.DUMP_FAILED, null,
                        Arg.code("phase", "p" + index), Arg.text("message", "warning " + index));
                yield input + 1;
            }
            case 3 -> throw new IllegalStateException("failure " + index);
            case 4 -> throw CancelledException.shared();
            case 5 -> throw new BudgetExceededException(BudgetDimension.STEPS, index + 1L, null);
            default -> null;
        }).withErrorPolicy(policy).withDumper((artifact, out) -> out.append(Integer.toString(artifact)));
    }

    /**
     * Creates a token that is already cancelled and therefore stops before the first phase.
     *
     * @return an immutable cancelled token
     */
    @NotNull
    private static Cancellation cancelledToken() {
        return () -> true;
    }

    /**
     * Checks timing cardinality without mirroring the runner's status computation.
     *
     * @param result generated run result
     * @param phaseNames complete execution-order name list
     * @param cancelledBeforeFirstPhase whether the configured token was already cancelled
     */
    private static void assertTimingLength(@NotNull final PipelineResult<Integer> result,
                                           @NotNull final List<String> phaseNames,
                                           final boolean cancelledBeforeFirstPhase) {
        if (result.status() == PipelineStatus.COMPLETED) {
            assertThat(result.timings()).hasSameSizeAs(phaseNames);
            return;
        }
        final int stoppedIndex = phaseNames.indexOf(result.stoppedAt());
        if (result.status() == PipelineStatus.CANCELLED && cancelledBeforeFirstPhase) {
            assertThat(result.timings()).hasSize(stoppedIndex);
        } else {
            assertThat(result.timings()).hasSize(stoppedIndex + 1);
        }
    }
}
