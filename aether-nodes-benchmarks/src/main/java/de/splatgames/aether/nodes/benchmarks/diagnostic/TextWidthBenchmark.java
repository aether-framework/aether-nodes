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

import de.splatgames.aether.nodes.diagnostic.render.GlyphSet;
import de.splatgames.aether.nodes.diagnostic.render.TextWidth;
import org.jetbrains.annotations.NotNull;
import org.openjdk.jmh.annotations.Benchmark;
import org.openjdk.jmh.annotations.BenchmarkMode;
import org.openjdk.jmh.annotations.Fork;
import org.openjdk.jmh.annotations.Level;
import org.openjdk.jmh.annotations.Measurement;
import org.openjdk.jmh.annotations.Mode;
import org.openjdk.jmh.annotations.Param;
import org.openjdk.jmh.annotations.Scope;
import org.openjdk.jmh.annotations.Setup;
import org.openjdk.jmh.annotations.State;
import org.openjdk.jmh.annotations.Warmup;

/**
 * Measures display-width calculation for printable ASCII, wide text, emoji clusters and escaped bidi controls.
 *
 * <p>Each benchmark invocation measures one deterministic line. The two methods separate Unicode renderer glyphs from
 * ASCII fallbacks because controls and orphan marks have different prepared widths. Input constants are built in the
 * benchmark rather than shared with tests, keeping the measured shapes explicit.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see TextWidth#displayWidth(CharSequence, int, int, int, GlyphSet)
 */
@State(Scope.Benchmark)
@BenchmarkMode(Mode.AverageTime)
@Fork(2)
@Warmup(iterations = 5, time = 1)
@Measurement(iterations = 5, time = 1)
public class TextWidthBenchmark {

    /**
     * Exactly 120 printable ASCII code units for the allocation-free path.
     */
    @NotNull
    private static final String ASCII_120 = "0123456789".repeat(12);

    /**
     * Mixed wide characters whose cluster boundaries remain simple.
     */
    @NotNull
    private static final String CJK = "配置鍵值日本語中文".repeat(12);

    /**
     * Emoji-presentation, variation-selector and joiner clusters.
     */
    @NotNull
    private static final String EMOJI = "😀❤️👨‍👩‍👧".repeat(12);

    /**
     * Text forcing visible escapes for both directional override and isolate controls.
     */
    @NotNull
    private static final String BIDI_ESCAPE = ("prefix" + Character.toString(0x202E)
            + "value" + Character.toString(0x2066) + "suffix").repeat(8);

    /**
     * Input shape selected by the JMH harness.
     */
    @NotNull
    @Param({"ASCII_120", "CJK", "EMOJI", "BIDI_ESCAPE"})
    public String shape = "ASCII_120";

    /**
     * Immutable line selected for the current trial.
     */
    @NotNull
    private String text = ASCII_120;

    /**
     * Creates state for the JMH harness.
     */
    public TextWidthBenchmark() {
        // JMH creates benchmark state through the public no-argument constructor.
    }

    /**
     * Selects the deterministic line associated with {@link #shape}.
     *
     * @throws IllegalArgumentException if {@link #shape} is not a declared parameter
     */
    @Setup(Level.Trial)
    public void setUp() {
        this.text = switch (this.shape) {
            case "ASCII_120" -> ASCII_120;
            case "CJK" -> CJK;
            case "EMOJI" -> EMOJI;
            case "BIDI_ESCAPE" -> BIDI_ESCAPE;
            default -> throw new IllegalArgumentException("unknown text shape: " + this.shape);
        };
    }

    /**
     * Measures the selected line with Unicode renderer glyphs.
     *
     * @return the deterministic display width
     */
    @Benchmark
    public int unicodeWidth() {
        return TextWidth.displayWidth(this.text, 0, this.text.length(), 4, GlyphSet.UNICODE);
    }

    /**
     * Measures the selected line with US-ASCII renderer fallbacks.
     *
     * @return the deterministic display width
     */
    @Benchmark
    public int asciiWidth() {
        return TextWidth.displayWidth(this.text, 0, this.text.length(), 4, GlyphSet.ASCII);
    }
}
