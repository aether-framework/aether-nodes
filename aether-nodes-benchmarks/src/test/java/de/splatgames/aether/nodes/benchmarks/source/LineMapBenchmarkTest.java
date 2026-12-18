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

import de.splatgames.aether.nodes.benchmarks.inputs.BenchmarkInputs;
import de.splatgames.aether.nodes.source.text.SourceText;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies that line-map benchmark methods execute their smallest parameter set correctly.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class LineMapBenchmarkTest {

    @Test
    @DisplayName("small line-map parameters build and resolve only valid lines")
    void runsSmallestParameters() {
        final LineMapBenchmark benchmark = new LineMapBenchmark();
        benchmark.size = 1024;
        benchmark.shape = "ASCII_LF";
        benchmark.setUp();
        final int lineCount = SourceText.of("benchmark", BenchmarkInputs.config(1024)).lines().lineCount();
        final int sequential = benchmark.lineOfSequential();
        final int random = benchmark.lineOfRandom();

        assertAll(
                () -> assertThat(benchmark.build()).isEqualTo(lineCount).isGreaterThan(1),
                () -> assertThat(sequential).isBetween(0, 1024 * (lineCount - 1)),
                () -> assertThat(random).isBetween(0, 1024 * (lineCount - 1)));
    }

    @ParameterizedTest
    @ValueSource(strings = {"ASCII_CRLF", "ASTRAL_LF"})
    @DisplayName("CRLF and astral line-map parameters build and resolve only valid lines")
    void runsAdditionalShapes(@NotNull final String shape) {
        final LineMapBenchmark benchmark = new LineMapBenchmark();
        benchmark.size = 1024;
        benchmark.shape = shape;
        benchmark.setUp();
        final String text = switch (shape) {
            case "ASCII_CRLF" -> BenchmarkInputs.crlf(BenchmarkInputs.config(1024));
            case "ASTRAL_LF" -> BenchmarkInputs.astral(1024);
            default -> throw new AssertionError("unlisted test shape: " + shape);
        };
        final int lineCount = SourceText.of("benchmark", text).lines().lineCount();
        final int sequential = benchmark.lineOfSequential();
        final int random = benchmark.lineOfRandom();

        assertAll(
                () -> assertThat(benchmark.build()).isEqualTo(lineCount).isGreaterThan(1),
                () -> assertThat(sequential).isBetween(0, 1024 * (lineCount - 1)),
                () -> assertThat(random).isBetween(0, 1024 * (lineCount - 1)));
    }

    @Test
    @DisplayName("unsupported text shapes are rejected before measurement")
    void rejectsUnsupportedShape() {
        final LineMapBenchmark benchmark = new LineMapBenchmark();
        benchmark.shape = "UNKNOWN";

        assertThatIllegalArgumentException()
                .isThrownBy(benchmark::setUp)
                .withMessage("unknown text shape: UNKNOWN");
    }

}
