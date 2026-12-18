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

package de.splatgames.aether.nodes.benchmarks.diagnostic;

import de.splatgames.aether.nodes.diagnostic.render.OriginKind;
import de.splatgames.aether.nodes.diagnostic.render.ResolvedSpan;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies that provenance benchmark methods execute their smallest parameter set correctly.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class ProvenanceBenchmarkTest {

    @Test
    @DisplayName("one level with one segment resolves to editable root source")
    void runsSmallestParameters() {
        final ProvenanceBenchmark benchmark = new ProvenanceBenchmark();
        benchmark.depth = 1;
        benchmark.segmentCount = 1;
        benchmark.setUp();

        final ResolvedSpan resolved = benchmark.resolve();

        assertAll(
                () -> assertThat(resolved.display()).hasToString("#0:0..1"),
                () -> assertThat(resolved.frames()).hasSize(1),
                () -> assertThat(resolved.frames().getFirst().kind()).isEqualTo(OriginKind.EXPANDED),
                () -> assertThat(resolved.relocated()).isTrue(),
                () -> assertThat(resolved.truncated()).isFalse());
    }

    @Test
    @DisplayName("unsupported depth and segment counts are rejected before measurement")
    void rejectsUnsupportedParameters() {
        final ProvenanceBenchmark badDepth = new ProvenanceBenchmark();
        badDepth.depth = 0;
        final ProvenanceBenchmark badSegments = new ProvenanceBenchmark();
        badSegments.segmentCount = 0;

        assertAll(
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(badDepth::setUp)
                        .withMessage("depth must be in [1, 256]: 0"),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(badSegments::setUp)
                        .withMessage("segmentCount must be in [1, 1000]: 0"));
    }
}
