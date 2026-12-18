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

import de.splatgames.aether.nodes.control.Cancellation;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies the shared query-engine read surface on the batch evaluator.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class QueryEngineTest {

    @Test
    @DisplayName("accumulated computes on demand and returns an unmodifiable empty list")
    void accumulatedComputesOnDemand() {
        final AtomicInteger calls = new AtomicInteger();
        final Accumulator<String> accumulator = Accumulator.of("missing");
        final QueryDef<Integer, Integer> query = QueryDef.of("q", (context, key) -> {
            calls.incrementAndGet();
            return key;
        });
        final QueryEngine engine = QueryEvaluator.create();

        assertAll(
                () -> assertThat(engine.accumulated(query, 1, accumulator)).isEmpty(),
                () -> assertThat(calls).hasValue(1),
                () -> assertThat(engine.accumulated(query, 1, accumulator)).isEmpty(),
                () -> assertThat(calls).hasValue(1));
    }

    @Test
    @DisplayName("root input reads are available without query execution")
    void rootInputReadIsUntracked() {
        final InputDef<String, String> input = InputDef.of("source");
        final QueryEngine engine = QueryEvaluator.builder().input(input, "main", "text").build();

        assertAll(
                () -> assertThat(engine.inputOrNull(input, "main")).isEqualTo("text"),
                () -> assertThat(engine.inputOrNull(input, "missing")).isNull(),
                () -> assertThat(engine.statistics().executions()).isZero(),
                () -> assertThat(engine.cancellation()).isSameAs(Cancellation.NONE));
    }

    @Test
    @DisplayName("statistics calls return independent equal snapshots")
    void statisticsAreIndependentValues() {
        final QueryEngine engine = QueryEvaluator.create();

        final QueryStatistics first = engine.statistics();
        final QueryStatistics second = engine.statistics();

        assertThat(first).isEqualTo(second).isNotSameAs(second);
    }
}
