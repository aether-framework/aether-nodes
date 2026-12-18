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
import de.splatgames.aether.nodes.analysis.scope.Scope;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Smoke-tests every scope benchmark path at bounded sizes and both hygiene modes.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class ScopeResolveBenchmarkTest {

    @Test
    @DisplayName("small scope benchmark states exercise every path with and without active hygiene")
    void runsEveryBenchmarkPath() {
        for (final String hygiene : List.of("NONE", "ACTIVE")) {
            final ScopeResolveBenchmark benchmark = new ScopeResolveBenchmark(16, 2, 4, 8, 12);
            benchmark.hygiene = hygiene;
            benchmark.setUp();

            final Resolution<?> innermost = benchmark.resolveInnermost();
            final Resolution<?> root = benchmark.resolveRoot();
            final Resolution<?> missing = benchmark.resolveMissing();
            final Resolution<?> lexical = benchmark.lexicalEnvMiddle();
            final Scope<?> declared = benchmark.declareAndFreeze();

            assertAll(
                    () -> assertThat(innermost).isInstanceOf(Resolution.Found.class),
                    () -> assertThat(root).isInstanceOf(Resolution.Found.class),
                    () -> assertThat(missing).isInstanceOf(Resolution.NotFound.class),
                    () -> assertThat(lexical).isInstanceOf(Resolution.Found.class),
                    () -> assertThat(declared.isFrozen()).isTrue(),
                    () -> assertThat(declared.declarations()).hasSize(12));
        }
    }
}
