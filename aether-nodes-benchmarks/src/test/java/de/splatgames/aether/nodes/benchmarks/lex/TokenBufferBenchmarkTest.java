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

package de.splatgames.aether.nodes.benchmarks.lex;

import de.splatgames.aether.nodes.lex.TokenBuffer;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Smoke-tests token-buffer benchmarks and their comparison oracles.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class TokenBufferBenchmarkTest {

    @Test
    @DisplayName("benchmark lookup iteration and rebuilding agree with their literal oracles")
    void benchmarkMethodsAgree() {
        final TokenBufferBenchmark benchmark = new TokenBufferBenchmark();
        benchmark.setUp();
        final long binaryLookup = benchmark.indexAt();
        final long linearLookup = benchmark.linearIndexAt();
        final long listChecksum = benchmark.asListIteration();
        final long indexedChecksum = benchmark.indexedAccess();
        final TokenBuffer rebuilt = benchmark.buildDerivedFlags();

        assertAll(
                () -> assertThat(binaryLookup).isEqualTo(linearLookup),
                () -> assertThat(listChecksum).isEqualTo(indexedChecksum),
                () -> assertThat(rebuilt.size()).isEqualTo(100_001),
                () -> assertThat(rebuilt.start(100_000)).isEqualTo(100_000));
    }
}
