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

package de.splatgames.aether.nodes.ide.relex;

import de.splatgames.aether.nodes.ide.TextReplacement;
import de.splatgames.aether.nodes.source.text.TextRange;
import de.splatgames.aether.nodes.testkit.generate.Seed;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedList;
import java.util.List;
import java.util.Random;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;

/**
 * Verifies text-delta values and sequential coverage.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class TextDeltaTest {

    @Test
    @DisplayName("the constructor rejects unordered endpoints")
    void rejectsInvalidEndpoints() {
        assertThatIllegalArgumentException()
                .isThrownBy(() -> new TextDelta(-1, 0, 0))
                .withMessage("start must be non-negative: -1");
        assertThatIllegalArgumentException()
                .isThrownBy(() -> new TextDelta(3, 2, 3))
                .withMessage("oldEnd 2 precedes start 3");
        assertThatIllegalArgumentException()
                .isThrownBy(() -> new TextDelta(3, 3, 2))
                .withMessage("newEnd 2 precedes start 3");
    }

    @Test
    @DisplayName("shift is the signed suffix displacement")
    void computesShift() {
        assertThat(new TextDelta(2, 6, 3).shift()).isEqualTo(-3);
    }

    @Test
    @DisplayName("of converts one replacement and rejects endpoint overflow")
    void convertsReplacement() {
        final TextReplacement replacement = new TextReplacement(TextRange.of(2, 6), "x");

        assertThat(TextDelta.of(replacement)).isEqualTo(new TextDelta(2, 6, 3));
        assertThatNullPointerException().isThrownBy(() -> TextDelta.of(null)).withMessage("replacement");
        assertThatIllegalArgumentException()
                .isThrownBy(() -> TextDelta.of(new TextReplacement(
                        TextRange.empty(Integer.MAX_VALUE - 1), "ab")))
                .withMessage("newEnd 2147483648 exceeds 2147483647");
    }

    @Test
    @DisplayName("covering composes edits in their sequential coordinate spaces")
    void coversSequentialReplacements() {
        assertThat(TextDelta.covering(List.of(
                replacement(0, 1, "x"), replacement(5, 6, "y"))))
                .isEqualTo(new TextDelta(0, 6, 6));
        assertThat(TextDelta.covering(List.of(
                replacement(0, 1, "abc"), replacement(1, 2, ""))))
                .isEqualTo(new TextDelta(0, 1, 2));
        assertThat(TextDelta.covering(List.of(
                replacement(5, 6, "y"), replacement(0, 1, "x"))))
                .isEqualTo(new TextDelta(0, 6, 6));
        assertThat(TextDelta.covering(List.of(
                replacement(2, 4, "ab"), replacement(3, 6, ""))))
                .isEqualTo(new TextDelta(2, 6, 3));
    }

    @Test
    @DisplayName("covering one replacement equals of")
    void coversSingleReplacement() {
        final TextReplacement replacement = replacement(4, 7, "hello");

        assertThat(TextDelta.covering(List.of(replacement))).isEqualTo(TextDelta.of(replacement));
    }

    @Test
    @DisplayName("covering validates the list and every element")
    void validatesSequence() {
        final List<TextReplacement> withNull = new ArrayList<>();
        withNull.add(replacement(0, 0, "x"));
        withNull.add(null);

        assertThatNullPointerException().isThrownBy(() -> TextDelta.covering(null)).withMessage("sequential");
        assertThatIllegalArgumentException()
                .isThrownBy(() -> TextDelta.covering(List.of()))
                .withMessage("sequential must not be empty");
        assertThatNullPointerException()
                .isThrownBy(() -> TextDelta.covering(withNull))
                .withMessage("sequential[1]");
        assertThatIllegalArgumentException()
                .isThrownBy(() -> TextDelta.covering(List.of(
                        replacement(Integer.MAX_VALUE - 1, Integer.MAX_VALUE - 1, "ab"))))
                .withMessage("newEnd 2147483648 exceeds 2147483647");
    }

    @Test
    @DisplayName("covering rejects accumulated old-end overflow")
    void rejectsCoveredOldEndOverflow() {
        assertThatIllegalArgumentException()
                .isThrownBy(() -> TextDelta.covering(List.of(
                        replacement(0, Integer.MAX_VALUE, ""),
                        replacement(0, Integer.MAX_VALUE, ""))))
                .withMessage("oldEnd 4294967294 exceeds 2147483647");
    }

    @Test
    @DisplayName("covering iterates a linked list without indexed reads")
    @SuppressWarnings("JdkObsolete")
    void acceptsLinkedList() {
        final LinkedList<TextReplacement> replacements = new LinkedList<>();
        replacements.add(replacement(0, 1, "x"));
        replacements.add(replacement(5, 6, "y"));

        assertThat(TextDelta.covering(replacements)).isEqualTo(new TextDelta(0, 6, 6));
    }

    @Test
    @DisplayName("covering preserves the unchanged prefix and suffix across random edit sequences")
    void preservesUnchangedText() {
        final Random random = new Random(Seed.forTest("TextDeltaTest.preservesUnchangedText"));
        for (int sample = 0; sample < 2_000; sample++) {
            final String before = randomText(random, 1 + random.nextInt(20));
            String after = before;
            final List<TextReplacement> replacements = new ArrayList<>();
            final int count = 1 + random.nextInt(4);
            for (int edit = 0; edit < count; edit++) {
                final int start = random.nextInt(after.length() + 1);
                final int end = start + random.nextInt(after.length() - start + 1);
                final TextReplacement replacement = replacement(start, end, randomText(random, random.nextInt(6)));
                replacements.add(replacement);
                after = replacement.applyTo(after);
            }

            final TextDelta delta = TextDelta.covering(replacements);
            final String reconstructed = before.substring(0, delta.start())
                    + after.substring(delta.start(), delta.newEnd())
                    + before.substring(delta.oldEnd());
            assertThat(reconstructed).as("sample %s", sample).isEqualTo(after);
            assertThat(after.length() - before.length()).isEqualTo(delta.shift());
        }
    }

    @Test
    @DisplayName("endpoint-grid deltas hash apart")
    void hashesApart() {
        final Set<Integer> hashes = new HashSet<>();
        for (int start = 0; start < 64; start++) {
            for (int oldEnd = start; oldEnd < start + 64; oldEnd++) {
                for (int newEnd = start; newEnd < start + 64; newEnd++) {
                    assertThat(hashes.add(new TextDelta(start, oldEnd, newEnd).hashCode())).isTrue();
                }
            }
        }
        assertThat(hashes).hasSize(262_144);
    }

    @Test
    @DisplayName("equality and the generated description contain all endpoints")
    void comparesAndRendersEndpoints() {
        final TextDelta value = new TextDelta(0, 6, 6);

        assertThat(value).isEqualTo(new TextDelta(0, 6, 6));
        assertThat(value).isNotEqualTo(new TextDelta(1, 6, 6));
        assertThat(value).isNotEqualTo(new TextDelta(0, 7, 6));
        assertThat(value).isNotEqualTo(new TextDelta(0, 6, 7));
        assertThat(value).isNotEqualTo(null).isNotEqualTo("delta");
        assertThat(value.toString()).isEqualTo("TextDelta[start=0, oldEnd=6, newEnd=6]");
    }

    /**
     * Creates a replacement with concise literal endpoints.
     *
     * @param start the replacement start
     * @param end the replacement end
     * @param text the replacement text
     * @return the replacement
     */
    @NotNull
    private static TextReplacement replacement(final int start, final int end, @NotNull final String text) {
        return new TextReplacement(TextRange.of(start, end), text);
    }

    /**
     * Creates deterministic lowercase text from one random source.
     *
     * @param random the seeded random source
     * @param length the desired text length
     * @return text of exactly {@code length} UTF-16 units
     */
    @NotNull
    private static String randomText(@NotNull final Random random, final int length) {
        final StringBuilder text = new StringBuilder(length);
        for (int index = 0; index < length; index++) {
            text.append((char) ('a' + random.nextInt(4)));
        }
        return text.toString();
    }
}
