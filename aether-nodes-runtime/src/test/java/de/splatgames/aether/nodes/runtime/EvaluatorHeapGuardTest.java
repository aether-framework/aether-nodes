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

package de.splatgames.aether.nodes.runtime;

import de.splatgames.aether.nodes.runtime.internal.HeapProbe;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

/**
 * Verifies measured heap enforcement and unavailable-guard notices at evaluator boundaries.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class EvaluatorHeapGuardTest {

    @Test
    @Timeout(60)
    @DisplayName("a virtual caller thread reports AN0662 while allocation-unit limits remain enforced")
    void virtualCallerReceivesUnavailableNotice() throws InterruptedException {
        final AtomicReference<EvaluationResult<String>> outcome = new AtomicReference<>();
        final AtomicReference<Throwable> failure = new AtomicReference<>();
        final Thread thread = Thread.ofVirtual().unstarted(() -> {
            try (Evaluator evaluator = Evaluator.builder()
                    .limits(ExecutionLimits.DEFAULTS
                            .withHeapGuardBytes(1L)
                            .withMaxAllocationUnits(0L))
                    .callerThread()
                    .build()) {
                outcome.set(evaluator.run(context -> {
                    context.allocate(1L);
                    return "unreachable";
                }));
            } catch (final Throwable caught) {
                failure.set(caught);
            }
        });

        thread.start();
        thread.join(60_000L);

        assertThat(thread.isAlive()).as("virtual evaluation ended within two seconds").isFalse();
        assertThat(failure.get()).isNull();
        assertThat(outcome.get()).isInstanceOfSatisfying(EvaluationResult.Aborted.class, aborted -> {
            assertThat(aborted.abort()).isInstanceOf(AllocationLimitExceeded.class);
            assertThat(aborted.diagnostics().codeIds()).containsExactly("AN0653", "AN0662");
            assertThat(aborted.notices()).singleElement().satisfies(notice ->
                    assertThat(notice.message().toPlainString()).isEqualTo(
                            "the heap allocation guard is unavailable (the evaluating thread is virtual); "
                                    + "only allocation units are enforced"));
        });
    }

    @Test
    @Timeout(60)
    @DisplayName("a zero heap guard never produces an unavailable notice")
    void disabledGuardProducesNoNotice() throws InterruptedException {
        final AtomicReference<EvaluationResult<String>> outcome = new AtomicReference<>();
        final Thread thread = Thread.ofVirtual().unstarted(() -> {
            try (Evaluator evaluator = Evaluator.builder().callerThread().build()) {
                outcome.set(evaluator.run(context -> "ok"));
            }
        });

        thread.start();
        thread.join(60_000L);

        assertThat(thread.isAlive()).as("virtual evaluation ended within two seconds").isFalse();
        assertThat(outcome.get().notices()).isEmpty();
        assertThat(outcome.get().valueOrThrow()).isEqualTo("ok");
    }

    @Test
    @Timeout(60)
    @DisplayName("pool mode aborts after measured heap allocation crosses the configured byte guard")
    void poolModeEnforcesMeasuredHeap() {
        assumeTrue(HeapProbe.unavailableReasonForPlatformThread() == null,
                "thread allocation measurement is unavailable on this JVM");
        final ExecutionLimits limits = ExecutionLimits.DEFAULTS.withHeapGuardBytes(1_048_576L);
        try (Evaluator evaluator = Evaluator.builder().limits(limits).maxThreads(1).build()) {
            final EvaluationResult<Integer> result = evaluator.run(context -> {
                final List<byte[]> retained = new ArrayList<>();
                for (int index = 0; index < 64; index++) {
                    retained.add(new byte[1_000_000]);
                    context.checkpoint();
                }
                return retained.size();
            });

            assertThat(result).isInstanceOfSatisfying(EvaluationResult.Aborted.class, aborted ->
                    assertThat(aborted.abort()).isInstanceOfSatisfying(
                            AllocationLimitExceeded.class,
                            exceeded -> {
                                assertThat(exceeded.unit()).isSameAs(AllocationUnit.HEAP_BYTES);
                                assertThat(exceeded.limit()).isEqualTo(1_048_576L);
                                assertThat(exceeded.requested()).isGreaterThan(1_048_576L);
                            }));
        }
    }
}
