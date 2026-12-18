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
import de.splatgames.aether.nodes.syntax.SyntaxDump;
import de.splatgames.aether.nodes.syntax.SyntaxTree;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies the sink benchmark's six parameter combinations and validation.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class GreenTreeSinkBenchmarkTest {

    @Test
    @DisplayName("all trivia and cache combinations build the pinned lossless tree")
    void buildsEveryCombination() {
        final String expected = BenchmarkInputs.config(4096);
        final String[] policies = {"SAME_LINE", "ALL_LEADING"};
        final String[] caches = {"FRESH", "SHARED", "BOUNDED"};

        for (final String policy : policies) {
            for (final String cache : caches) {
                final GreenTreeSinkBenchmark benchmark = new GreenTreeSinkBenchmark();
                benchmark.sourceChars = 4096;
                benchmark.policy = policy;
                benchmark.cache = cache;
                benchmark.setUp();

                final SyntaxTree first = benchmark.build();
                final SyntaxTree second = benchmark.build();
                assertAll(
                        () -> assertThat(first.text()).isEqualTo(expected),
                        () -> assertThat(second.text()).isEqualTo(expected),
                        () -> assertThat(first.root().elementCount()).isEqualTo(81),
                        () -> assertThat(SyntaxDump.indented(first.root())).hasSize(
                                policy.equals("SAME_LINE") ? 40_640 : 40_635),
                        () -> assertThat(benchmark.bounded()).isEqualTo(cache.equals("BOUNDED")));
                if (cache.equals("SHARED")) {
                    assertThat(first.root().element(0).green()).isSameAs(second.root().element(0).green());
                } else {
                    assertThat(first.root().element(0).green()).isNotSameAs(second.root().element(0).green());
                }
            }
        }
    }

    @Test
    @DisplayName("unknown policy and cache names are rejected during setup")
    void rejectsUnknownModes() {
        final GreenTreeSinkBenchmark unknownPolicy = new GreenTreeSinkBenchmark();
        unknownPolicy.sourceChars = 32;
        unknownPolicy.policy = "UNKNOWN";
        unknownPolicy.cache = "FRESH";
        final GreenTreeSinkBenchmark unknownCache = new GreenTreeSinkBenchmark();
        unknownCache.sourceChars = 32;
        unknownCache.policy = "SAME_LINE";
        unknownCache.cache = "UNKNOWN";

        assertAll(
                () -> assertThatIllegalArgumentException().isThrownBy(unknownPolicy::setUp)
                        .withMessageContaining("UNKNOWN"),
                () -> assertThatIllegalArgumentException().isThrownBy(unknownCache::setUp)
                        .withMessageContaining("UNKNOWN"));
    }
}
