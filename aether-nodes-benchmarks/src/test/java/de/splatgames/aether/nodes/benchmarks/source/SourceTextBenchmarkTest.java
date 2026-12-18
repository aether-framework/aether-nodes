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

package de.splatgames.aether.nodes.benchmarks.source;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies that source-text benchmark methods execute their smallest parameter set correctly.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class SourceTextBenchmarkTest {

    @Test
    @DisplayName("ASCII source operations match the raw scan and every prepared region")
    void runsSmallestParameters() {
        final SourceTextBenchmark benchmark = new SourceTextBenchmark();
        benchmark.shape = "ASCII_LF";
        benchmark.setUp();
        final long wrapped = benchmark.charAtSum();
        final long raw = benchmark.charAtSumRaw();

        assertAll(
                () -> assertThat(wrapped).isEqualTo(raw),
                () -> assertThat(benchmark.slice()).isPositive(),
                () -> assertThat(benchmark.regionEquals()).isEqualTo(256));
    }

    @Test
    @DisplayName("Unicode-rich source operations preserve UTF-16 regions")
    void runsAstralParameters() {
        final SourceTextBenchmark benchmark = new SourceTextBenchmark();
        benchmark.shape = "ASTRAL_LF";
        benchmark.setUp();
        final long wrapped = benchmark.charAtSum();
        final long raw = benchmark.charAtSumRaw();

        assertAll(
                () -> assertThat(wrapped).isEqualTo(raw),
                () -> assertThat(benchmark.slice()).isPositive(),
                () -> assertThat(benchmark.regionEquals()).isEqualTo(256));
    }

    @Test
    @DisplayName("unsupported text shapes are rejected before measurement")
    void rejectsUnsupportedShape() {
        final SourceTextBenchmark benchmark = new SourceTextBenchmark();
        benchmark.shape = "UNKNOWN";

        assertThatIllegalArgumentException()
                .isThrownBy(benchmark::setUp)
                .withMessage("unknown text shape: UNKNOWN");
    }

}
