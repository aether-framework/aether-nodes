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

package de.splatgames.aether.nodes.benchmarks.kind;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies that kind lookup benchmark methods preserve their prepared hit counts.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class KindLookupBenchmarkTest {

    @Test
    @DisplayName("kind probes cover every declaration and balance keyword hits with misses")
    void runsPreparedLookups() {
        final KindLookupBenchmark benchmark = new KindLookupBenchmark();
        benchmark.setUp();

        assertAll(
                () -> assertThat(benchmark.kindByConstant()).isEqualTo(1920),
                () -> assertThat(benchmark.kindById()).isEqualTo(1920),
                () -> assertThat(benchmark.containsId()).isEqualTo(256),
                () -> assertThat(benchmark.keyword()).isEqualTo(128));
    }
}
