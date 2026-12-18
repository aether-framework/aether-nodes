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

package de.splatgames.aether.nodes.runtime.lazy;

import de.splatgames.aether.nodes.diagnostic.Diagnostic;
import de.splatgames.aether.nodes.runtime.EvaluationResult;
import de.splatgames.aether.nodes.runtime.Evaluator;
import de.splatgames.aether.nodes.runtime.ExecutionLimits;
import de.splatgames.aether.nodes.runtime.ThunkCycleDetected;
import de.splatgames.aether.nodes.source.SourceMap;
import de.splatgames.aether.nodes.source.SourceUnit;
import de.splatgames.aether.nodes.source.Span;
import de.splatgames.aether.nodes.source.text.SourceText;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies thunk abort and retry outcomes through the bounded evaluator boundary.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@Timeout(60)
class ThunkEvaluatorTest {

    @Test
    @DisplayName("an aborted evaluator run leaves the thunk retryable in a later run")
    void retriesAfterEvaluatorAbort() {
        final int[] calls = new int[1];
        final Thunk<String> thunk = Thunk.of("retry", null, context -> {
            calls[0]++;
            for (int index = 0; index < 10; index++) {
                context.step();
            }
            return "done";
        });
        final EvaluationResult<String> first;
        final ExecutionLimits firstLimits = ExecutionLimits.DEFAULTS.withMaxSteps(5L).withCheckWindow(1);
        try (Evaluator evaluator = Evaluator.builder().limits(firstLimits).callerThread().build()) {
            first = evaluator.run(thunk::force);
        }
        final EvaluationResult<String> second;
        final ExecutionLimits secondLimits = ExecutionLimits.DEFAULTS.withMaxSteps(100L).withCheckWindow(1);
        try (Evaluator evaluator = Evaluator.builder().limits(secondLimits).callerThread().build()) {
            second = evaluator.run(thunk::force);
        }

        assertAll(
                () -> assertThat(first.getClass().getSimpleName()).isEqualTo("Aborted"),
                () -> assertThat(second.getClass().getSimpleName()).isEqualTo("Completed"),
                () -> assertThat(second.valueOrThrow()).isEqualTo("done"),
                () -> assertThat(calls[0]).isEqualTo(2),
                () -> assertThat(thunk.isDone()).isTrue());
    }

    @Test
    @DisplayName("a mutual cycle retains definition locations in evaluator diagnostic notes")
    void mutualCycleBecomesDiagnosticResult() {
        final SourceMap sources = SourceMap.create();
        final SourceUnit unit = sources.addRoot(SourceText.of("lazy", "ab"));
        final Span spanA = unit.span(0, 1);
        final Span spanB = unit.span(1, 2);
        final AtomicReference<Thunk<String>> aRef = new AtomicReference<>();
        final AtomicReference<Thunk<String>> bRef = new AtomicReference<>();
        final Thunk<String> a = Thunk.of("a", spanA, context -> bRef.get().force(context));
        final Thunk<String> b = Thunk.of("b", spanB, context -> aRef.get().force(context));
        aRef.set(a);
        bRef.set(b);
        final EvaluationResult<String> result;
        try (Evaluator evaluator = Evaluator.builder().callerThread().build()) {
            result = evaluator.run(a::force);
        }
        final Diagnostic diagnostic = result.toDiagnostic();

        assertAll(
                () -> assertThat(result.getClass().getSimpleName()).isEqualTo("Aborted"),
                () -> assertThat(diagnostic.toString()).contains("AN0658"),
                () -> assertThat(diagnostic.notes()).hasSize(2),
                () -> assertThat(diagnostic.notes().get(0).message().toPlainString()).isEqualTo("which requires b"),
                () -> assertThat(diagnostic.notes().get(0).labels().get(0).span()).isEqualTo(spanB),
                () -> assertThat(diagnostic.notes().get(1).message().toPlainString()).isEqualTo("which requires a"),
                () -> assertThat(diagnostic.notes().get(1).labels().get(0).span()).isEqualTo(spanA),
                () -> assertThat(((EvaluationResult.Aborted<?>) result).abort())
                        .isInstanceOf(ThunkCycleDetected.class));
    }
}
