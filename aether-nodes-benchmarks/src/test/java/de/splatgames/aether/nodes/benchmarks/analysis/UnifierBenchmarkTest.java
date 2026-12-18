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

package de.splatgames.aether.nodes.benchmarks.analysis;

import de.splatgames.aether.nodes.analysis.unify.UnifyResult;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Smoke-tests every unifier benchmark path at bounded sizes with and without undo logging.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class UnifierBenchmarkTest {

    @Test
    @DisplayName("small unifier benchmark states exercise every path with and without snapshots")
    void runsEveryBenchmarkPath() {
        for (final boolean snapshot : List.of(false, true)) {
            final UnifierBenchmark benchmark = new UnifierBenchmark(100, 3, 3);
            benchmark.snapshot = snapshot;

            final long unionFind = benchmark.unionFind();
            final UnifyResult<?> unified = benchmark.unifyTerms();
            final int sharedDepth = benchmark.resolveShared();

            assertAll(
                    () -> assertThat(unionFind).isEqualTo(100L),
                    () -> assertThat(unified).isEqualTo(new UnifyResult.Unified<>()),
                    () -> assertThat(sharedDepth).isEqualTo(3));
        }
    }

    @Test
    @DisplayName("bounded benchmark states reject every non-positive size")
    void rejectsNonPositiveSizes() {
        assertAll(
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> new UnifierBenchmark(0, 4, 4))
                        .withMessage("variableCount must be positive: 0"),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> new UnifierBenchmark(1_000, 0, 4))
                        .withMessage("termDepth must be positive: 0"),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> new UnifierBenchmark(1_000, 4, 0))
                        .withMessage("sharedDepth must be positive: 0"));
    }
}
