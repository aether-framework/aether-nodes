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

package de.splatgames.aether.nodes.benchmarks.ir;

import de.splatgames.aether.nodes.ir.cfg.CfgVerifier;
import de.splatgames.aether.nodes.ir.dataflow.DataflowResult;
import de.splatgames.aether.nodes.ir.dataflow.DenseBits;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Smoke-tests the liveness benchmark at a bounded unit-test size.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class LivenessBenchmarkTest {

    @Test
    @DisplayName("small liveness benchmark shape verifies and converges with positive live-in")
    void smallShapeIsValid() {
        final LivenessBenchmark benchmark = new LivenessBenchmark(256, 128);
        benchmark.setUp();

        final DataflowResult<DenseBits> result = benchmark.solveResult();

        assertAll(
                () -> assertThat(CfgVerifier.verify(benchmark.cfg())).isEmpty(),
                () -> assertThat(benchmark.cfg().blockCapacity()).isEqualTo(128),
                () -> assertThat(result.converged()).isTrue(),
                () -> assertThat(benchmark.solve()).isPositive());
    }
}
