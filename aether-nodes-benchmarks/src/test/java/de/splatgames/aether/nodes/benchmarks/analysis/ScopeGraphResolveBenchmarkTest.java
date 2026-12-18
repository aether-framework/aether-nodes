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

import de.splatgames.aether.nodes.analysis.Resolution;
import de.splatgames.aether.nodes.analysis.graph.BuildResult;
import de.splatgames.aether.nodes.analysis.graph.Candidate;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Smoke-tests every scope-graph benchmark path at bounded sizes.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class ScopeGraphResolveBenchmarkTest {

    @Test
    @DisplayName("small scope graph benchmark state exercises every measured operation")
    void runsEveryBenchmarkPath() {
        final ScopeGraphResolveBenchmark benchmark = new ScopeGraphResolveBenchmark(4, 3, 3, 10);
        benchmark.setUp();

        final Resolution<?> local = benchmark.resolveLocal();
        final Resolution<?> parent = benchmark.resolveThroughParents();
        final Resolution<?> named = benchmark.resolveNamedImport();
        final Resolution<?> star = benchmark.resolveStarImport();
        final Resolution<?> missing = benchmark.resolveMissing();
        final List<? extends Candidate<?, ?>> candidates = benchmark.candidatesStarImport();
        final BuildResult<?, ?> built = benchmark.buildWithDeferredImports();

        assertAll(
                () -> assertThat(local).isInstanceOf(Resolution.Found.class),
                () -> assertThat(parent).isInstanceOf(Resolution.Found.class),
                () -> assertThat(named).isInstanceOf(Resolution.Found.class),
                () -> assertThat(star).isInstanceOf(Resolution.Found.class),
                () -> assertThat(missing).isInstanceOf(Resolution.NotFound.class),
                () -> assertThat(candidates).isNotEmpty(),
                () -> assertThat(candidates.getFirst().path()).isNotEmpty(),
                () -> assertThat(built.deferredEdgeCount()).isEqualTo(10),
                () -> assertThat(built.unresolved()).isEmpty(),
                () -> assertThat(built.unstable()).isEmpty(),
                () -> assertThat(built.iterations()).isEqualTo(1));
    }
}
