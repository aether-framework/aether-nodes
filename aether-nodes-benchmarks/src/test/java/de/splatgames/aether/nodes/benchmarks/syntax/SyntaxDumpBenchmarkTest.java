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
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies pinned dump lengths and the indented dump prefix.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class SyntaxDumpBenchmarkTest {

    @Test
    @DisplayName("indented and S-expression dumps retain their pinned shapes")
    void dumpsPreparedTree() {
        final SyntaxDumpBenchmark benchmark = new SyntaxDumpBenchmark();
        benchmark.sourceChars = 4096;
        benchmark.setUp();
        final String indented = benchmark.indented();

        assertAll(
                () -> assertThat(indented).hasSize(40_640)
                        .startsWith("FILE@0..4099\n  SECTION@0..14\n"),
                () -> assertThat(benchmark.sexpr()).hasSize(13_324));
    }
}
