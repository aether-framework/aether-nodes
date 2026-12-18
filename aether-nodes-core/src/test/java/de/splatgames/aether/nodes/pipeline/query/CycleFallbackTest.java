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

package de.splatgames.aether.nodes.pipeline.query;

import de.splatgames.aether.nodes.diagnostic.Diagnostic;
import de.splatgames.aether.nodes.pipeline.PipelineCodes;
import de.splatgames.aether.nodes.source.Span;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies the cycle, key and fresh diagnostic collector supplied to fallback callbacks.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class CycleFallbackTest {

    @Test
    @DisplayName("fallback receives the detected cycle key and an accumulating diagnostic collector")
    void callbackReceivesRecoveryContext() {
        final AtomicReference<QueryCycle> observedCycle = new AtomicReference<>();
        final AtomicReference<Integer> observedKey = new AtomicReference<>();
        final AtomicReference<QueryDef<Integer, Integer>> reference = new AtomicReference<>();
        final QueryDef<Integer, Integer> definition = QueryDef
                .<Integer, Integer>builder("q", (context, key) -> context.get(reference.get(), key))
                .cycleStrategy(CycleStrategy.fallback((cycle, key, diagnostics) -> {
                    observedCycle.set(cycle);
                    observedKey.set(key);
                    diagnostics.emit(cycle.toDiagnostic(Span.of(0, 0, 0)));
                    return 5;
                }))
                .build();
        reference.set(definition);
        final QueryEvaluator evaluator = QueryEvaluator.create();

        final int value = evaluator.get(definition, 1);
        final List<Diagnostic> accumulated = evaluator.accumulated(
                definition, 1, Accumulator.DIAGNOSTICS);

        assertAll(
                () -> assertThat(value).isEqualTo(5),
                () -> assertThat(observedKey).hasValue(1),
                () -> assertThat(observedCycle.get().frames()).hasSize(1),
                () -> assertThat(observedCycle.get().head().query()).isSameAs(definition),
                () -> assertThat(accumulated).singleElement()
                        .extracting(Diagnostic::code)
                        .isEqualTo(PipelineCodes.QUERY_CYCLE));
    }
}
