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

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies immutable query-statistics construction and value semantics.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class QueryStatisticsTest {

    @Test
    @DisplayName("builder sets every counter in accessor order")
    void builderSetsCounters() {
        final QueryStatistics statistics = QueryStatistics.builder()
                .executions(1)
                .memoHits(2)
                .shallowVerifications(3)
                .deepVerifications(4)
                .backdates(5)
                .cycles(6)
                .cancellations(7)
                .liveMemos(8)
                .evictions(9)
                .build();
        final QueryStatistics equal = QueryStatistics.builder()
                .executions(1).memoHits(2).shallowVerifications(3).deepVerifications(4)
                .backdates(5).cycles(6).cancellations(7).liveMemos(8).evictions(9).build();

        assertAll(
                () -> assertThat(statistics.executions()).isEqualTo(1),
                () -> assertThat(statistics.memoHits()).isEqualTo(2),
                () -> assertThat(statistics.shallowVerifications()).isEqualTo(3),
                () -> assertThat(statistics.deepVerifications()).isEqualTo(4),
                () -> assertThat(statistics.backdates()).isEqualTo(5),
                () -> assertThat(statistics.cycles()).isEqualTo(6),
                () -> assertThat(statistics.cancellations()).isEqualTo(7),
                () -> assertThat(statistics.liveMemos()).isEqualTo(8),
                () -> assertThat(statistics.evictions()).isEqualTo(9),
                () -> assertThat(statistics).isEqualTo(equal).hasSameHashCodeAs(equal),
                () -> assertThat(statistics.toString()).isEqualTo(
                        "QueryStatistics[executions=1, memoHits=2, shallowVerifications=3, "
                                + "deepVerifications=4, backdates=5, cycles=6, cancellations=7, "
                                + "liveMemos=8, evictions=9]"));
    }

    @Test
    @DisplayName("engine snapshots do not change after later work")
    void snapshotsAreIndependent() {
        final QueryDef<Integer, Integer> query = QueryDef.of("q", (context, key) -> key);
        final QueryEvaluator evaluator = QueryEvaluator.create();
        final QueryStatistics before = evaluator.statistics();

        evaluator.get(query, 1);

        assertAll(
                () -> assertThat(before.executions()).isZero(),
                () -> assertThat(evaluator.statistics().executions()).isOne());
    }
}
