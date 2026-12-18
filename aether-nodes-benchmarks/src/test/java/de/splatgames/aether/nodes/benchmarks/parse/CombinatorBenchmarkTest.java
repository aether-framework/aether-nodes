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

package de.splatgames.aether.nodes.benchmarks.parse;

import de.splatgames.aether.nodes.parse.ParseEvents;
import de.splatgames.aether.nodes.parse.ParseResult;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

import java.util.Objects;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Smoke-tests combinator and direct Pratt benchmark variants against shared value and event oracles.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class CombinatorBenchmarkTest {

    @Test
    @Timeout(60)
    @DisplayName("combinator and direct Pratt variants agree on values, diagnostics and event volume")
    void benchmarkMethodsAgree() {
        final CombinatorBenchmark benchmark = new CombinatorBenchmark();
        benchmark.setUp();

        final ResultMetrics combinatorValue = valueMetrics(benchmark.combinatorValues());
        final ResultMetrics directValue = valueMetrics(benchmark.handWrittenValues());
        final TreeMetrics combinatorTree = treeMetrics(benchmark.combinatorTree(), false);
        final TreeMetrics directTree = treeMetrics(benchmark.handWrittenTree(), false);

        benchmark.setUpForSize(4 * 1024);
        final TreeMetrics renderedCombinatorTree = treeMetrics(benchmark.combinatorTree(), true);
        final TreeMetrics renderedDirectTree = treeMetrics(benchmark.handWrittenTree(), true);

        assertAll(
                () -> assertThat(combinatorValue.value()).isEqualTo(directValue.value()),
                () -> assertThat(combinatorTree.value()).isEqualTo(combinatorValue.value()),
                () -> assertThat(directTree.value()).isEqualTo(combinatorValue.value()),
                () -> assertThat(combinatorValue.diagnosticCount()).isZero(),
                () -> assertThat(directValue.diagnosticCount()).isZero(),
                () -> assertThat(combinatorTree.diagnosticCount()).isZero(),
                () -> assertThat(directTree.diagnosticCount()).isZero(),
                () -> assertThat(combinatorTree.eventCount()).isEqualTo(directTree.eventCount()),
                () -> assertThat(renderedCombinatorTree.eventCount())
                        .isEqualTo(renderedDirectTree.eventCount()),
                () -> assertThat(renderedCombinatorTree.dumpLength())
                        .isEqualTo(renderedDirectTree.dumpLength()));
    }

    /**
     * Retains only value-mode observations so the large parse result can be reclaimed before event parsing.
     *
     * @param result the completed benchmark result
     * @return compact value metrics
     */
    @NotNull
    private static ResultMetrics valueMetrics(@NotNull final ParseResult<Long> result) {
        return new ResultMetrics(result.value(), result.diagnostics().size());
    }

    /**
     * Retains only event-mode observations so successive event streams are not live together.
     *
     * <p>Rendering is limited to the bounded fixture because indentation makes a deeply left-associated dump quadratic
     * in output size. The full benchmark fixture is compared by its linear event count.
     *
     * @param result the completed benchmark result
     * @param renderDump whether to render and measure the bounded event dump
     * @return compact event metrics
     */
    @NotNull
    private static TreeMetrics treeMetrics(@NotNull final ParseResult<Long> result, final boolean renderDump) {
        final ParseEvents events = Objects.requireNonNull(result.events());
        final int dumpLength = renderDump ? events.dump().length() : -1;
        return new TreeMetrics(result.value(), result.diagnostics().size(), events.size(), dumpLength);
    }

    /**
     * Compact value-result observations.
     *
     * @param value the parsed value
     * @param diagnosticCount visible diagnostic count
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record ResultMetrics(@Nullable Long value, int diagnosticCount) {
    }

    /**
     * Compact tree-result observations.
     *
     * @param value the parsed value
     * @param diagnosticCount visible diagnostic count
     * @param eventCount event count
     * @param dumpLength rendered dump length
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record TreeMetrics(@Nullable Long value, int diagnosticCount, int eventCount, int dumpLength) {
    }
}
