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

package de.splatgames.aether.nodes.benchmarks.diagnostic;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies that display-width benchmark methods execute every deterministic shape correctly.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class TextWidthBenchmarkTest {

    @Test
    @DisplayName("all text shapes produce their literal Unicode and ASCII widths")
    void runsTextShapes() {
        final TextWidthBenchmark benchmark = new TextWidthBenchmark();

        benchmark.shape = "ASCII_120";
        benchmark.setUp();
        final int asciiUnicode = benchmark.unicodeWidth();
        final int asciiAscii = benchmark.asciiWidth();

        benchmark.shape = "CJK";
        benchmark.setUp();
        final int cjkUnicode = benchmark.unicodeWidth();
        final int cjkAscii = benchmark.asciiWidth();

        benchmark.shape = "EMOJI";
        benchmark.setUp();
        final int emojiUnicode = benchmark.unicodeWidth();
        final int emojiAscii = benchmark.asciiWidth();

        benchmark.shape = "BIDI_ESCAPE";
        benchmark.setUp();
        final int bidiUnicode = benchmark.unicodeWidth();
        final int bidiAscii = benchmark.asciiWidth();

        assertAll(
                () -> assertThat(asciiUnicode).isEqualTo(120),
                () -> assertThat(asciiAscii).isEqualTo(120),
                () -> assertThat(cjkUnicode).isEqualTo(216),
                () -> assertThat(cjkAscii).isEqualTo(216),
                () -> assertThat(emojiUnicode).isEqualTo(72),
                () -> assertThat(emojiAscii).isEqualTo(72),
                () -> assertThat(bidiUnicode).isEqualTo(264),
                () -> assertThat(bidiAscii).isEqualTo(264));
    }

    @Test
    @DisplayName("unsupported text shapes are rejected before measurement")
    void rejectsUnsupportedShape() {
        final TextWidthBenchmark benchmark = new TextWidthBenchmark();
        benchmark.shape = "UNKNOWN";

        assertThatIllegalArgumentException()
                .isThrownBy(benchmark::setUp)
                .withMessage("unknown text shape: UNKNOWN");
    }
}
