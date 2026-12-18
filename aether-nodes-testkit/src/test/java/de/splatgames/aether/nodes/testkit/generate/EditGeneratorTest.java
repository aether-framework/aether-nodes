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

package de.splatgames.aether.nodes.testkit.generate;

import de.splatgames.aether.nodes.testkit.invariant.IncrementalCase;
import de.splatgames.aether.nodes.testkit.internal.Utf16Boundaries;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;

/**
 * Verifies frozen edit draw sequences, boundaries and lazy case reproduction.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class EditGeneratorTest {

    /**
     * Shared sorted vocabulary used by compatibility goldens.
     */
    private static final FragmentVocabulary VOCABULARY =
            FragmentVocabulary.of(List.of("+", "let", "x"));

    @Test
    @DisplayName("seed 42 produces the frozen direct-draw sequence")
    void seedFortyTwoDirectSequence() {
        final String text = "let x = 1;\r\ny = x + 2;\r\n";
        final EditGenerator generator = EditGenerator.of(VOCABULARY, 42L);

        final List<GeneratedEdit> edits = draw(generator, text, 5);

        assertThat(edits).containsExactly(
                new GeneratedEdit(3, 8, "let"),
                new GeneratedEdit(21, 21, "+"),
                new GeneratedEdit(8, 18, "+"),
                new GeneratedEdit(12, 21, ""),
                new GeneratedEdit(4, 6, "let"));
    }

    @Test
    @DisplayName("seed 42 case seeds and edits match the compatibility goldens")
    void seedFortyTwoCaseSequence() {
        final String text = "let x = 1;\r\ny = x + 2;\r\n";
        final EditGenerator generator = EditGenerator.of(VOCABULARY, 42L);

        final List<IncrementalCase> cases;
        try (Stream<IncrementalCase> stream = generator.cases(text, 3)) {
            cases = stream.toList();
        }

        assertThat(cases).containsExactly(
                new IncrementalCase(text, new GeneratedEdit(23, 23, "let"), -4767286540954276203L),
                new IncrementalCase(text, new GeneratedEdit(12, 12, "\r"), 2949826092126892291L),
                new IncrementalCase(text, new GeneratedEdit(19, 19, "+"), 5139283748462763858L));
        for (final IncrementalCase testCase : cases) {
            assertThat(EditGenerator.of(VOCABULARY, testCase.seed()).next(text)).isEqualTo(testCase.edit());
        }
    }

    @Test
    @DisplayName("disabling line-break splitting preserves the frozen seed-one sequence")
    void seedOneWithoutLineBreakSplits() {
        final String text = "x😀y\r\nz";
        final EditGenerator generator = EditGenerator.of(VOCABULARY, 1L).splitLineBreaks(false);

        assertThat(draw(generator, text, 8)).containsExactly(
                new GeneratedEdit(4, 7, ""),
                new GeneratedEdit(3, 7, ""),
                new GeneratedEdit(1, 1, "y"),
                new GeneratedEdit(1, 7, "let"),
                new GeneratedEdit(3, 6, ""),
                new GeneratedEdit(4, 7, ""),
                new GeneratedEdit(0, 0, "x"),
                new GeneratedEdit(0, 6, ""));
    }

    @Test
    @DisplayName("operations needing source text become insertions on empty input")
    void emptyInputAlwaysProducesInsertion() {
        final EditGenerator generator = EditGenerator.of(VOCABULARY, 3L);

        assertThat(draw(generator, "", 4)).containsExactly(
                new GeneratedEdit(0, 0, "let"),
                new GeneratedEdit(0, 0, "let"),
                new GeneratedEdit(0, 0, "let"),
                new GeneratedEdit(0, 0, "x"));
    }

    @Test
    @DisplayName("line-break splitting has the frozen endpoint distribution")
    void lineBreakSplitDistributionIsFrozen() {
        final String text = "a\r\nb😀c\r\nd";
        final EditGenerator splitting = EditGenerator.of(VOCABULARY, 7L);
        final EditGenerator preserving = EditGenerator.of(VOCABULARY, 7L).splitLineBreaks(false);
        int splitEndpoints = 0;
        int preservingEndpoints = 0;
        for (int index = 0; index < 10_000; index++) {
            final GeneratedEdit splitEdit = splitting.next(text);
            final GeneratedEdit preservingEdit = preserving.next(text);
            if (Utf16Boundaries.splitsCrlf(text, splitEdit.start())
                    || Utf16Boundaries.splitsCrlf(text, splitEdit.end())) {
                splitEndpoints++;
            }
            if (Utf16Boundaries.splitsCrlf(text, preservingEdit.start())
                    || Utf16Boundaries.splitsCrlf(text, preservingEdit.end())) {
                preservingEndpoints++;
            }
            assertThat(Utf16Boundaries.splitsSurrogatePair(text, splitEdit.start())).isFalse();
            assertThat(Utf16Boundaries.splitsSurrogatePair(text, splitEdit.end())).isFalse();
            assertThat(Utf16Boundaries.splitsSurrogatePair(text, preservingEdit.start())).isFalse();
            assertThat(Utf16Boundaries.splitsSurrogatePair(text, preservingEdit.end())).isFalse();
        }

        assertThat(splitEndpoints).isEqualTo(2_248);
        assertThat(preservingEndpoints).isZero();
    }

    @Test
    @DisplayName("draws stay in range and use only documented replacement categories")
    void drawsMaintainProperties() {
        final String text = "a😀\r\nb\r\uD800c\uDC00\n";
        final Set<String> allowed = replacementValues(text);
        final EditGenerator generator = EditGenerator.of(VOCABULARY, 91L);

        for (int index = 0; index < 10_000; index++) {
            final GeneratedEdit edit = generator.next(text);
            assertThat(edit.start()).isBetween(0, text.length());
            assertThat(edit.end()).isBetween(edit.start(), text.length());
            assertThat(Utf16Boundaries.splitsSurrogatePair(text, edit.start())).isFalse();
            assertThat(Utf16Boundaries.splitsSurrogatePair(text, edit.end())).isFalse();
            assertThat(allowed).contains(edit.replacement());
            assertThat(edit.applyTo(text)).isNotNull();
        }
    }

    @Test
    @DisplayName("an unpaired high surrogate can be selected as one insertion unit")
    void insertsUnpairedSurrogate() {
        final String text = "\uD800";
        final EditGenerator generator = EditGenerator.of(FragmentVocabulary.of(List.of("x")), 0L);
        boolean observed = false;
        for (int index = 0; index < 1_000; index++) {
            if (generator.next(text).replacement().equals(text)) {
                observed = true;
                break;
            }
        }

        assertThat(observed).isTrue();
    }

    @Test
    @DisplayName("case edits reproduce with CRLF splitting disabled")
    void casesReproduceWithoutLineBreakSplits() {
        final EditGenerator generator = EditGenerator.of(VOCABULARY, 17L).splitLineBreaks(false);
        final List<IncrementalCase> cases;
        try (Stream<IncrementalCase> stream = generator.cases("a\r\nb", 100)) {
            cases = stream.toList();
        }

        for (final IncrementalCase testCase : cases) {
            assertThat(EditGenerator.of(VOCABULARY, testCase.seed())
                    .splitLineBreaks(false)
                    .next(testCase.before())).isEqualTo(testCase.edit());
        }
    }

    @Test
    @DisplayName("case streams retain their CRLF-splitting setting after creation")
    void casesCaptureLineBreakSplitSetting() {
        final String text = "a\r\nb";
        final EditGenerator generator = EditGenerator.of(VOCABULARY, 42L);
        final List<IncrementalCase> cases;
        try (Stream<IncrementalCase> stream = generator.cases(text, 1_000)) {
            generator.splitLineBreaks(false);
            cases = stream.toList();
        }

        assertThat(cases).anySatisfy(testCase -> assertThat(
                Utf16Boundaries.splitsCrlf(text, testCase.edit().start())
                        || Utf16Boundaries.splitsCrlf(text, testCase.edit().end())).isTrue());
        for (final IncrementalCase testCase : cases) {
            assertThat(EditGenerator.of(VOCABULARY, testCase.seed()).next(testCase.before()))
                    .isEqualTo(testCase.edit());
        }
    }

    @Test
    @DisplayName("case streams are lazy, exact-sized and unsplittable")
    void caseStreamsAreLazyAndUnsplittable() {
        final EditGenerator generator = EditGenerator.of(VOCABULARY, 42L);
        final String before = generator.toString();

        try (Stream<IncrementalCase> stream = generator.cases("a\r\nb", EditGenerator.MAX_CASES)) {
            final java.util.Spliterator<IncrementalCase> spliterator = stream.spliterator();
            assertThat(generator.toString()).isEqualTo(before);
            assertThat(spliterator.estimateSize()).isEqualTo(EditGenerator.MAX_CASES);
            assertThat(spliterator.trySplit()).isNull();
        }
        assertThat(generator.toString()).isEqualTo(before);
    }

    @Test
    @DisplayName("parallel case consumption preserves sequential encounter order")
    void parallelConsumptionPreservesOrder() {
        final EditGenerator sequential = EditGenerator.of(VOCABULARY, 42L);
        final EditGenerator parallel = EditGenerator.of(VOCABULARY, 42L);

        final List<IncrementalCase> expected;
        final List<IncrementalCase> actual;
        try (Stream<IncrementalCase> stream = sequential.cases("a\r\nb", 1_000)) {
            expected = stream.toList();
        }
        try (Stream<IncrementalCase> stream = parallel.cases("a\r\nb", 1_000)) {
            actual = stream.parallel().toList();
        }

        assertThat(actual).containsExactlyElementsOf(expected);
    }

    @Test
    @DisplayName("rejects invalid case counts, empty vocabularies and null inputs")
    void validatesArguments() {
        final EditGenerator generator = EditGenerator.of(VOCABULARY, 1L);

        assertThatIllegalArgumentException()
                .isThrownBy(() -> generator.cases("", 0))
                .withMessage("count must be between 1 and 1000000: 0");
        assertThatIllegalArgumentException()
                .isThrownBy(() -> generator.cases("", 1_000_001))
                .withMessage("count must be between 1 and 1000000: 1000001");
        assertThatIllegalArgumentException()
                .isThrownBy(() -> EditGenerator.of(FragmentVocabulary.of(List.of()), 1L))
                .withMessage("vocabulary is empty");
        assertThatNullPointerException().isThrownBy(() -> EditGenerator.of(null, 1L)).withMessage("vocabulary");
        assertThatNullPointerException().isThrownBy(() -> generator.next(null)).withMessage("text");
        assertThatNullPointerException().isThrownBy(() -> generator.cases(null, 1)).withMessage("text");
    }

    /**
     * Draws a fixed number of edits in order.
     *
     * @param generator generator to advance
     * @param text shared input text
     * @param count edit count
     * @return generated edits
     */
    @NotNull
    private static List<GeneratedEdit> draw(@NotNull final EditGenerator generator, @NotNull final String text,
                                            final int count) {
        final List<GeneratedEdit> edits = new ArrayList<>(count);
        for (int index = 0; index < count; index++) {
            edits.add(generator.next(text));
        }
        return edits;
    }

    /**
     * Collects every replacement category permitted for one input.
     *
     * @param text input whose units may be copied
     * @return allowed replacement strings
     */
    @NotNull
    private static Set<String> replacementValues(@NotNull final String text) {
        final Set<String> values = new HashSet<>(VOCABULARY.fragments());
        values.add("");
        values.add("\n");
        values.add("\r");
        values.add("\r\n");
        for (int index = 0; index < text.length();) {
            final int end = Character.isHighSurrogate(text.charAt(index)) && index + 1 < text.length()
                    && Character.isLowSurrogate(text.charAt(index + 1)) ? index + 2 : index + 1;
            values.add(text.substring(index, end));
            index = end;
        }
        return values;
    }
}
