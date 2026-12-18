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

package de.splatgames.aether.nodes.benchmarks.tree;

import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies generic traversal, rewriting and dump results on small balanced trees.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class RecordTraversalBenchmarkTest {

    @Test
    @DisplayName("height four operations retain pinned traversal and rewrite results")
    void traversesHeightFour() {
        final RecordTraversalBenchmark benchmark = benchmark(4);
        final BenchmarkExpr noOp = benchmark.rewriteNoOp();
        final BenchmarkExpr changed = benchmark.rewriteTenPercent();

        assertAll(
                () -> assertThat(benchmark.foldGeneric()).isEqualTo(744L),
                () -> assertThat(benchmark.foldHandWritten()).isEqualTo(744L),
                () -> assertThat(benchmark.preorderGeneric()).isEqualTo(31),
                () -> assertThat(noOp).isSameAs(benchmark.root()),
                () -> assertThat(BenchmarkExpr.evaluate(changed)).isEqualTo(753L),
                () -> assertThat(changed).isNotSameAs(benchmark.root()),
                () -> assertThat(benchmark.dump()).hasSize(666));
    }

    @Test
    @DisplayName("height one has no leaf selected by the ten-percent rewrite")
    void leavesHeightOneUnchanged() {
        final RecordTraversalBenchmark benchmark = benchmark(1);

        assertAll(
                () -> assertThat(benchmark.rewriteTenPercent()).isSameAs(benchmark.root()),
                () -> assertThat(benchmark.dump()).isEqualTo("""
                        Mul
                          left: Num(value=1)
                          right: Num(value=2)
                        """));
    }

    @Test
    @DisplayName("height ten generic fold retains its pinned arithmetic result")
    void foldsHeightTen() {
        final RecordTraversalBenchmark benchmark = benchmark(10);

        assertThat(benchmark.foldGeneric()).isEqualTo(179_218_944L);
    }

    /**
     * Creates and sets up a record traversal benchmark at the selected height.
     *
     * @param height the valid balanced-tree height
     * @return prepared benchmark state
     */
    @NotNull
    private static RecordTraversalBenchmark benchmark(final int height) {
        final RecordTraversalBenchmark benchmark = new RecordTraversalBenchmark();
        benchmark.height = height;
        benchmark.setUp();
        return benchmark;
    }
}
