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

package de.splatgames.aether.nodes.ide.internal;

import de.splatgames.aether.nodes.control.Cancellation;
import de.splatgames.aether.nodes.diagnostic.suggest.TextEdit;
import de.splatgames.aether.nodes.format.cst.TextDiff;
import de.splatgames.aether.nodes.ide.TextReplacement;
import de.splatgames.aether.nodes.source.SourceId;
import de.splatgames.aether.nodes.source.text.LineMap;
import de.splatgames.aether.nodes.source.text.SourceText;
import de.splatgames.aether.nodes.source.text.TextRange;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.SplittableRandom;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Verifies line-touch filtering and diff replacement invariants.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class FormatRunnerTest {

    /**
     * Fixed source id used only to obtain old-text ranges from the diff.
     */
    @NotNull
    private static final SourceId UNIT = SourceId.of(0);

    @Test
    @DisplayName("keeps exactly changed hunks touching selected old-text lines")
    void filtersChangedLines() {
        final SourceText text = SourceText.of("test", "x\ny\nz\n");
        final List<TextReplacement> replacements = replacements(text.asString(), "X\ny\nZ\n");
        final TextReplacement first = new TextReplacement(TextRange.of(0, 2), "X\n");
        final TextReplacement last = new TextReplacement(TextRange.of(4, 6), "Z\n");

        assertThat(replacements).containsExactly(first, last);
        assertThat(touching(replacements, text, TextRange.of(4, 5))).containsExactly(last);
        assertThat(touching(replacements, text, TextRange.of(0, 0))).containsExactly(first);
        assertThat(touching(replacements, text, TextRange.of(2, 4))).isEmpty();
        assertThat(touching(replacements, text, TextRange.of(2, 2))).isEmpty();
        assertThat(touching(replacements, text, TextRange.of(3, 4))).isEmpty();
        assertThat(touching(replacements, text, TextRange.of(3, 5))).containsExactly(last);
        assertThat(touching(replacements, text, TextRange.of(1, 5))).containsExactly(first, last);
        assertThat(touching(replacements, text, TextRange.of(6, 6))).isEmpty();
        assertThat(touching(replacements, text, TextRange.of(0, 6))).containsExactly(first, last);
    }

    @Test
    @DisplayName("keeps insertions at either selected-line boundary")
    void filtersInsertionsByClosedContainment() {
        final SourceText terminated = SourceText.of("terminated", "x\n");
        final List<TextReplacement> insertion = replacements("x\n", "x\n\n");
        final SourceText unterminated = SourceText.of("unterminated", "x\ny");
        final List<TextReplacement> lastLine = replacements("x\ny", "x\ny\n");
        final SourceText empty = SourceText.of("empty", "");
        final List<TextReplacement> firstText = replacements("", "a\n");

        assertThat(insertion).containsExactly(new TextReplacement(TextRange.of(2, 2), "\n"));
        assertThat(touching(insertion, terminated, TextRange.of(0, 1))).containsExactlyElementsOf(insertion);
        assertThat(touching(insertion, terminated, TextRange.of(2, 2))).containsExactlyElementsOf(insertion);
        assertThat(lastLine).containsExactly(new TextReplacement(TextRange.of(2, 3), "y\n"));
        assertThat(touching(lastLine, unterminated, TextRange.of(3, 3))).containsExactlyElementsOf(lastLine);
        assertThat(firstText).containsExactly(new TextReplacement(TextRange.of(0, 0), "a\n"));
        assertThat(touching(firstText, empty, TextRange.of(0, 0))).containsExactlyElementsOf(firstText);
    }

    @Test
    @DisplayName("seeded small texts reproduce new text and match an independent line oracle")
    void checksSeededDiffAndFilterProperties() {
        final SplittableRandom random = new SplittableRandom(0x1DE4_2026L);
        for (int sample = 0; sample < 400; sample++) {
            final String oldText = randomText(random, random.nextInt(25));
            final String newText = randomText(random, random.nextInt(25));
            final List<TextReplacement> replacements = replacements(oldText, newText);
            final int start = random.nextInt(oldText.length() + 1);
            final int end = start + random.nextInt(oldText.length() - start + 1);
            final TextRange range = TextRange.of(start, end);
            final SourceText source = SourceText.of("seed", oldText);

            assertThat(apply(oldText, replacements)).isEqualTo(newText);
            assertThat(touching(replacements, source, range))
                    .containsExactlyElementsOf(oracle(replacements, source.lines(), range));
        }
    }

    /**
     * Runs the package-visible filter with uncancelled work.
     *
     * @param replacements old-text replacements
     * @param text old source text
     * @param range selected range
     * @return the immutable filtered result
     */
    @NotNull
    private static List<TextReplacement> touching(@NotNull final List<TextReplacement> replacements,
                                                  @NotNull final SourceText text,
                                                  @NotNull final TextRange range) {
        return FormatRunner.touching(replacements, text, range, Cancellation.NONE);
    }

    /**
     * Converts production diff edits to the public replacement shape.
     *
     * @param oldText old complete text
     * @param newText new complete text
     * @return minimal replacements in old-text order
     */
    @NotNull
    private static List<TextReplacement> replacements(@NotNull final String oldText,
                                                      @NotNull final String newText) {
        final List<TextEdit> edits = TextDiff.minimalEdits(UNIT, oldText, newText, Cancellation.NONE);
        final ArrayList<TextReplacement> result = new ArrayList<>(edits.size());
        for (final TextEdit edit : edits) {
            result.add(new TextReplacement(edit.span().range(), edit.replacement()));
        }
        return List.copyOf(result);
    }

    /**
     * Applies old-coordinate replacements from last to first.
     *
     * @param text old text
     * @param replacements sorted non-overlapping replacements
     * @return the transformed text
     */
    @NotNull
    private static String apply(@NotNull final String text,
                                @NotNull final List<TextReplacement> replacements) {
        final StringBuilder result = new StringBuilder(text);
        for (int index = replacements.size() - 1; index >= 0; index--) {
            final TextReplacement replacement = replacements.get(index);
            result.replace(replacement.range().start(), replacement.range().end(), replacement.newText());
        }
        return result.toString();
    }

    /**
     * Filters by enumerating selected lines independently of the production interval calculation.
     *
     * @param replacements old-coordinate replacements
     * @param lines old-text line map
     * @param range selected range
     * @return replacements touching at least one enumerated line
     */
    @NotNull
    private static List<TextReplacement> oracle(@NotNull final List<TextReplacement> replacements,
                                                @NotNull final LineMap lines,
                                                @NotNull final TextRange range) {
        final boolean[] selected = new boolean[lines.lineCount()];
        if (range.isEmpty()) {
            selected[lines.lineOf(range.start())] = true;
        } else {
            for (int offset = range.start(); offset < range.end(); offset++) {
                selected[lines.lineOf(offset)] = true;
            }
        }
        int firstStart = Integer.MAX_VALUE;
        int lastEnd = Integer.MIN_VALUE;
        for (int line = 0; line < selected.length; line++) {
            if (selected[line]) {
                firstStart = Math.min(firstStart, lines.lineStart(line));
                lastEnd = Math.max(lastEnd, lines.lineEnd(line));
            }
        }
        final ArrayList<TextReplacement> result = new ArrayList<>();
        for (final TextReplacement replacement : replacements) {
            final int start = replacement.range().start();
            final int end = replacement.range().end();
            boolean keep = start == end && firstStart <= start && start <= lastEnd;
            for (int line = 0; !keep && line < selected.length; line++) {
                if (selected[line] && start < lines.lineEnd(line) && end > lines.lineStart(line)) {
                    keep = true;
                }
            }
            if (keep) {
                result.add(replacement);
            }
        }
        return List.copyOf(result);
    }

    /**
     * Produces a bounded deterministic text over line-sensitive characters.
     *
     * @param random fixed-seed generator
     * @param length requested UTF-16 length
     * @return generated text
     */
    @NotNull
    private static String randomText(@NotNull final SplittableRandom random, final int length) {
        final char[] alphabet = {'x', 'y', '\n', '\r'};
        final StringBuilder result = new StringBuilder(length);
        for (int index = 0; index < length; index++) {
            result.append(alphabet[random.nextInt(alphabet.length)]);
        }
        return result.toString();
    }
}
