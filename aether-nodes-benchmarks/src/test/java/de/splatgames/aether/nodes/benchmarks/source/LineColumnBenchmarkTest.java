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

import de.splatgames.aether.nodes.source.text.ColumnUnit;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies that line-column benchmark methods execute their smallest parameter set correctly.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class LineColumnBenchmarkTest {

    @Test
    @DisplayName("ASCII UTF-16 column conversions produce bounded non-negative sums")
    void runsSmallestParameters() {
        final LineColumnBenchmark benchmark = new LineColumnBenchmark();
        benchmark.shape = "ASCII_LF";
        benchmark.unit = ColumnUnit.UTF16;
        benchmark.setUp();

        assertAll(
                () -> assertThat(benchmark.column()).isNotNegative(),
                () -> assertThat(benchmark.offsetOf()).isNotNegative());
    }

    @ParameterizedTest
    @EnumSource(ColumnUnit.class)
    @DisplayName("astral column conversions support every column unit")
    void runsAstralParameters(@NotNull final ColumnUnit unit) {
        final LineColumnBenchmark benchmark = new LineColumnBenchmark();
        benchmark.shape = "ASTRAL_LF";
        benchmark.unit = unit;
        benchmark.setUp();

        assertAll(
                () -> assertThat(benchmark.column()).isPositive(),
                () -> assertThat(benchmark.offsetOf()).isPositive());
    }

    @Test
    @DisplayName("unsupported text shapes are rejected before measurement")
    void rejectsUnsupportedShape() {
        final LineColumnBenchmark benchmark = new LineColumnBenchmark();
        benchmark.shape = "UNKNOWN";

        assertThatIllegalArgumentException()
                .isThrownBy(benchmark::setUp)
                .withMessage("unknown text shape: UNKNOWN");
    }

}
