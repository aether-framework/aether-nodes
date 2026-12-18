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

package de.splatgames.aether.nodes.benchmarks.inputs;

import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies deterministic benchmark text shapes, bounds and validation.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class BenchmarkInputsTest {

    @Test
    @DisplayName("default and explicit seeds produce repeatable configuration text")
    void configurationIsDeterministic() {
        assertAll(
                () -> assertThat(BenchmarkInputs.config(4096)).isEqualTo(BenchmarkInputs.config(4096)),
                () -> assertThat(BenchmarkInputs.config(4096, 7L))
                        .isEqualTo(BenchmarkInputs.config(4096, 7L)));
    }

    @Test
    @DisplayName("different seeds change configuration text")
    void configurationUsesSeed() {
        assertThat(BenchmarkInputs.config(4096, 1L)).isNotEqualTo(BenchmarkInputs.config(4096, 2L));
    }

    @Test
    @DisplayName("the default configuration sequence has a pinned prefix")
    void configurationHasPinnedPrefix() {
        final String generated = BenchmarkInputs.config(256);

        assertThat(prefixLines(generated, 3)).isEqualTo("""
                [unadnx0ga7n]
                [ofypt9blr3a]
                # ecfch eykji
                """);
    }

    @Test
    @DisplayName("configuration text reaches its target without exceeding one maximum line")
    void configurationHonorsLengthRule() {
        final int[] targets = {1, 63, 64, 1024, 100_000};

        for (final int target : targets) {
            final String generated = BenchmarkInputs.config(target);
            assertAll(
                    () -> assertThat(generated.length()).isGreaterThanOrEqualTo(target),
                    () -> assertThat(generated.length()).isLessThan(target + 64));
        }
    }

    @Test
    @DisplayName("zero sizes produce empty text and offset arrays")
    void zeroSizesAreEmpty() {
        final String text = "abc";

        assertAll(
                () -> assertThat(BenchmarkInputs.config(0)).isEmpty(),
                () -> assertThat(BenchmarkInputs.astral(0)).isEmpty(),
                () -> assertThat(BenchmarkInputs.deepNesting(0)).isEmpty(),
                () -> assertThat(BenchmarkInputs.ascendingOffsets(text, 0)).isEmpty(),
                () -> assertThat(BenchmarkInputs.randomOffsets(text, 0, 1L)).isEmpty());
    }

    @Test
    @DisplayName("configuration text is ASCII with bounded LF-terminated lines")
    void configurationHasAsciiShape() {
        final String generated = BenchmarkInputs.config(100_000);

        assertAll(
                () -> assertThat(generated).doesNotContain("\r").endsWith("\n"),
                () -> assertThat(generated.chars().allMatch(character -> character < 0x80)).isTrue(),
                () -> assertThat(generated.lines().allMatch(line -> line.length() + 1 <= 64)).isTrue(),
                () -> assertThat(generated.lines().allMatch(line -> line.matches(
                        "(?:|# [a-z]+ [a-z]+|\\[[a-z][a-z0-9_]*]|"
                                + "[a-z][a-z0-9_]* = (?:[0-9]+|[a-z]+|\"[a-z]+ [a-z]+\"))"))).isTrue());
    }

    @Test
    @DisplayName("Unicode text contains valid supplementary and combining sequences")
    void astralTextHasUnicodeShape() {
        final String generated = BenchmarkInputs.astral(4096);
        final String sameSeed = BenchmarkInputs.astral(4096);
        final String differentSeed = BenchmarkInputs.astral(4096, 1L);

        assertAll(
                () -> assertThat(generated.length()).isBetween(4096, 4159),
                () -> assertThat(generated).isEqualTo(sameSeed).isNotEqualTo(differentSeed),
                () -> assertThat(generated).endsWith("\n"),
                () -> assertThat(generated.lines().allMatch(line -> line.length() + 1 <= 64)).isTrue(),
                () -> assertThat(generated.codePoints().anyMatch(codePoint -> codePoint > 0xFFFF)).isTrue(),
                () -> assertThat(generated).contains("\u0301").doesNotContain("\r"),
                () -> assertThat(generated.codePoints().noneMatch(codePoint ->
                        codePoint >= Character.MIN_SURROGATE && codePoint <= Character.MAX_SURROGATE)).isTrue());
    }

    @Test
    @DisplayName("LF conversion produces CRLF once and rejects existing carriage returns")
    void convertsLineEndings() {
        assertAll(
                () -> assertThat(BenchmarkInputs.crlf("a\nb\n")).isEqualTo("a\r\nb\r\n"),
                () -> assertThat(BenchmarkInputs.crlf("abc")).isEqualTo("abc"),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> BenchmarkInputs.crlf("a\r\n"))
                        .withMessageContaining("carriage return"));
    }

    @Test
    @DisplayName("deep nesting is balanced and indented toward the center")
    void deepNestingIsBalanced() {
        final String deep = BenchmarkInputs.deepNesting(1000);

        assertAll(
                () -> assertThat(BenchmarkInputs.deepNesting(3)).isEqualTo("{\n {\n  {\n  }\n }\n}\n"),
                () -> assertThat(deep.chars().filter(character -> character == '{').count()).isEqualTo(1000L),
                () -> assertThat(deep.chars().filter(character -> character == '}').count()).isEqualTo(1000L));
    }

    @Test
    @DisplayName("ascending offsets start at zero and remain inside the inclusive text range")
    void ascendingOffsetsAreOrdered() {
        final int[] offsets = BenchmarkInputs.ascendingOffsets("abcdefghij", 7);

        assertAll(
                () -> assertThat(offsets).containsExactly(0, 1, 2, 4, 5, 7, 8),
                () -> assertThat(offsets).isSorted(),
                () -> assertThat(offsets[offsets.length - 1]).isLessThanOrEqualTo(10),
                () -> assertThat(BenchmarkInputs.ascendingOffsets("abcdefghij", 1)).containsExactly(0));
    }

    @Test
    @DisplayName("random offsets are bounded and controlled entirely by their seed")
    void randomOffsetsAreDeterministicAndBounded() {
        final int[] first = BenchmarkInputs.randomOffsets("abcdefghij", 1000, 7L);
        final int[] equal = BenchmarkInputs.randomOffsets("abcdefghij", 1000, 7L);
        final int[] different = BenchmarkInputs.randomOffsets("abcdefghij", 1000, 8L);
        final boolean bounded = java.util.Arrays.stream(first).allMatch(offset -> offset >= 0 && offset <= 10);

        assertAll(
                () -> assertThat(bounded).isTrue(),
                () -> assertThat(first).contains(0, 10),
                () -> assertThat(first).isEqualTo(equal),
                () -> assertThat(first).isNotEqualTo(different));
    }

    @Test
    @DisplayName("text parameters reject null with the parameter name")
    void rejectsNullText() {
        assertAll(
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> BenchmarkInputs.crlf(null))
                        .withMessage("text"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> BenchmarkInputs.ascendingOffsets(null, 1))
                        .withMessage("text"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> BenchmarkInputs.randomOffsets(null, 1, 1L))
                        .withMessage("text"));
    }

    @Test
    @DisplayName("negative sizes reject the argument and value")
    void rejectsNegativeSizes() {
        assertAll(
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> BenchmarkInputs.config(-1))
                        .withMessage("targetChars must not be negative: -1"),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> BenchmarkInputs.config(-1, 7L))
                        .withMessage("targetChars must not be negative: -1"),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> BenchmarkInputs.astral(-1))
                        .withMessage("targetChars must not be negative: -1"),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> BenchmarkInputs.astral(-1, 7L))
                        .withMessage("targetChars must not be negative: -1"),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> BenchmarkInputs.deepNesting(-1))
                        .withMessage("depth must not be negative: -1"),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> BenchmarkInputs.ascendingOffsets("text", -1))
                        .withMessage("count must not be negative: -1"),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> BenchmarkInputs.randomOffsets("text", -1, 7L))
                        .withMessage("count must not be negative: -1"));
    }

    /**
     * Extracts a literal count of complete LF-terminated lines.
     *
     * @param text the text containing at least the requested number of lines
     * @param count the positive number of lines to retain
     * @return the prefix ending immediately after the requested LF
     */
    @NotNull
    private static String prefixLines(@NotNull final String text, final int count) {
        int end = 0;
        for (int line = 0; line < count; line++) {
            end = text.indexOf('\n', end) + 1;
        }
        return text.substring(0, end);
    }
}
