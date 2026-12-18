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

package de.splatgames.aether.nodes.benchmarks.syntax;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies wide-node lookup sums on both sides of the offset-table threshold.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class WideNodeBenchmarkTest {

    @Test
    @DisplayName("indexed and offset lookups locate expected tokens across representative arities")
    void locatesElementsAcrossArities() {
        final int[] arities = {4, 7, 8, 64};

        for (final int arity : arities) {
            final WideNodeBenchmark benchmark = new WideNodeBenchmark();
            benchmark.arity = arity;
            benchmark.setUp();
            long elementSum = 0L;
            for (final int index : benchmark.indexes()) {
                elementSum += 3L * index;
            }
            long tokenSum = 0L;
            for (final int offset : benchmark.offsets()) {
                tokenSum += offset == 3 * arity ? 3L * (arity - 1) : 3L * (offset / 3);
            }
            final long expectedElementSum = elementSum;
            final long expectedTokenSum = tokenSum;

            assertAll(
                    () -> assertThat(benchmark.element()).isEqualTo(expectedElementSum),
                    () -> assertThat(benchmark.tokenAtOffset()).isEqualTo(expectedTokenSum));
        }
    }

    @Test
    @DisplayName("zero arity is rejected during setup")
    void rejectsZeroArity() {
        final WideNodeBenchmark benchmark = new WideNodeBenchmark();
        benchmark.arity = 0;

        assertThatIllegalArgumentException().isThrownBy(benchmark::setUp).withMessageContaining("0");
    }
}
