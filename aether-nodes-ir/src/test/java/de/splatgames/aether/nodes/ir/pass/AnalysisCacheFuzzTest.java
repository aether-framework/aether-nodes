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

package de.splatgames.aether.nodes.ir.pass;

import com.code_intelligence.jazzer.junit.FuzzTest;
import de.splatgames.aether.nodes.ir.cfg.BlockId;
import org.jetbrains.annotations.NotNull;

import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Fuzzes cache operations against direct recomputation of two small analyses.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class AnalysisCacheFuzzTest {

    /**
     * Maximum operations consumed from one input.
     */
    private static final int MAX_OPERATIONS = 256;

    @FuzzTest
    void fuzzCache(@NotNull final byte[] input) {
        final TestUnit unit = TestUnit.single("fuzz");
        final Analysis<TestUnit, Integer> blocks = blockCountAnalysis();
        final Analysis<TestUnit, Integer> doubled = doubledAnalysis(blocks);
        final AnalysisCache<TestUnit> cache = AnalysisCache.create(TestUnit::id);
        final int operations = Math.min(input.length, MAX_OPERATIONS);

        for (int index = 0; index < operations; index++) {
            switch (Byte.toUnsignedInt(input[index]) % 8) {
                case 0 -> assertThat(cache.get(blocks, unit)).isEqualTo(unit.cfg().blockCapacity());
                case 1 -> assertThat(cache.get(doubled, unit)).isEqualTo(unit.cfg().blockCapacity() * 2);
                case 2 -> cache.invalidate(unit, PreservedAnalyses.none());
                case 3 -> cache.invalidate(unit, PreservedAnalyses.all());
                case 4 -> cache.invalidate(unit, PreservedAnalyses.of(blocks));
                case 5 -> cache.invalidate(unit, PreservedAnalyses.ofSets(AnalysisSet.CFG_SHAPE));
                case 6 -> cache.clear(unit);
                case 7 -> {
                    final BlockId added = unit.cfg().addBlock();
                    unit.cfg().append(added, new PassInst.Return());
                    cache.invalidate(unit, PreservedAnalyses.none());
                }
                default -> throw new AssertionError("unreachable operation");
            }
            assertThat(cache.cachedResults()).isBetween(0, 2);
        }
    }

    /**
     * Creates an analysis of current block index-space size.
     *
     * @return the block-count analysis
     */
    @NotNull
    private static Analysis<TestUnit, Integer> blockCountAnalysis() {
        return new Analysis<>() {
            /**
             * Returns the stable test name.
             *
             * @return the stable name
             */
            @NotNull
            @Override
            public String name() {
                return "blocks";
            }

            /**
             * Computes the test result.
             *
             * @param context active analysis context
             * @param unit current test unit
             * @return the computed result
             */
            @NotNull
            @Override
            public Integer compute(@NotNull final AnalysisContext<TestUnit> context,
                    @NotNull final TestUnit unit) {
                return unit.cfg().blockCapacity();
            }

            /**
             * Returns the test preservation sets.
             *
             * @return the declared sets
             */
            @NotNull
            @Override
            public Set<AnalysisSet> sets() {
                return Set.of(AnalysisSet.CFG_SHAPE);
            }
        };
    }

    /**
     * Creates an analysis depending on and doubling the block-count result.
     *
     * @param blocks block-count dependency
     * @return the dependent analysis
     */
    @NotNull
    private static Analysis<TestUnit, Integer> doubledAnalysis(@NotNull final Analysis<TestUnit, Integer> blocks) {
        return new Analysis<>() {
            /**
             * Returns the stable test name.
             *
             * @return the stable name
             */
            @NotNull
            @Override
            public String name() {
                return "doubled";
            }

            /**
             * Computes the test result.
             *
             * @param context active analysis context
             * @param unit current test unit
             * @return the computed result
             */
            @NotNull
            @Override
            public Integer compute(@NotNull final AnalysisContext<TestUnit> context,
                    @NotNull final TestUnit unit) {
                return context.get(blocks, unit) * 2;
            }

            /**
             * Returns the test preservation sets.
             *
             * @return the declared sets
             */
            @NotNull
            @Override
            public Set<AnalysisSet> sets() {
                return Set.of(AnalysisSet.CFG_SHAPE);
            }
        };
    }
}
