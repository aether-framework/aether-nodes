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

import de.splatgames.aether.nodes.benchmarks.inputs.BenchmarkInputs;
import de.splatgames.aether.nodes.benchmarks.inputs.ConfigSyntax;
import de.splatgames.aether.nodes.syntax.SyntaxNode;
import de.splatgames.aether.nodes.syntax.SyntaxTree;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalStateException;

/**
 * Verifies pointer distribution, resolution and empty-input validation.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class PtrResolveBenchmarkTest {

    @Test
    @DisplayName("pointer resolution returns the pinned sum of evenly distributed entry starts")
    void resolvesPreparedPointers() {
        final SyntaxTree tree = ConfigSyntax.tree(BenchmarkInputs.config(4096));
        final List<SyntaxNode> entries = ConfigSyntax.entries(tree);
        long expected = 0L;
        for (int index = 0; index < 256; index++) {
            expected += entries.get((int) ((long) index * 83L / 256L)).range().start();
        }
        final long expectedSum = expected;
        final PtrResolveBenchmark benchmark = new PtrResolveBenchmark();
        benchmark.sourceChars = 4096;
        benchmark.setUp();

        assertThat(benchmark.resolve()).isEqualTo(expectedSum);
    }

    @Test
    @DisplayName("a source without entries is rejected during setup")
    void rejectsEmptyEntrySet() {
        final PtrResolveBenchmark benchmark = new PtrResolveBenchmark();
        benchmark.sourceChars = 0;

        assertThatIllegalStateException().isThrownBy(benchmark::setUp).withMessageContaining("no entries");
    }
}
