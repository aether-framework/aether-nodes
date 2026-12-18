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

package de.splatgames.aether.nodes.benchmarks.tree;

import de.splatgames.aether.nodes.syntax.SyntaxNode;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies cold, warm, identity, value and circular attribute result sums.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class AttributeBenchmarkTest {

    @Test
    @DisplayName("attribute variants retain pinned sums, cold resets and warm cursor memoization")
    void evaluatesPreparedAttributes() {
        final AttributeBenchmark benchmark = new AttributeBenchmark();
        benchmark.setUp();
        final SyntaxNode first = benchmark.firstCursor();
        final SyntaxNode second = benchmark.secondCursor();
        final long firstIdentityCold = benchmark.identityCold();
        final long secondIdentityCold = benchmark.identityCold();
        final long identityWarm = benchmark.identityWarm();
        final long firstValueCold = benchmark.byValueCold();
        final long secondValueCold = benchmark.byValueCold();
        final long valueWarm = benchmark.byValueWarm();
        final long circular = benchmark.circular();

        assertAll(
                () -> assertThat(firstIdentityCold).isEqualTo(99_990_000L),
                () -> assertThat(secondIdentityCold).isEqualTo(99_990_000L),
                () -> assertThat(identityWarm).isEqualTo(99_990_000L),
                () -> assertThat(firstValueCold).isEqualTo(99_990_000L),
                () -> assertThat(secondValueCold).isEqualTo(99_990_000L),
                () -> assertThat(valueWarm).isEqualTo(99_990_000L),
                () -> assertThat(circular).isEqualTo(5_696_900L),
                () -> assertThat(first).isEqualTo(second).isNotSameAs(second),
                () -> assertThat(benchmark.identityWarmAttribute().isComputed(first)).isTrue(),
                () -> assertThat(benchmark.identityWarmAttribute().isComputed(second)).isFalse(),
                () -> assertThat(benchmark.valueWarmAttribute().isComputed(first)).isTrue(),
                () -> assertThat(benchmark.valueWarmAttribute().isComputed(second)).isTrue());
    }
}
