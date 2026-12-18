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

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;

/**
 * Verifies frozen token-sequence draws, separators and output limits.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class TokenSequenceGeneratorTest {

    /**
     * Compatibility vocabulary in sorted order.
     */
    private static final FragmentVocabulary VOCABULARY =
            FragmentVocabulary.of(List.of("+", "let", "x"));

    @Test
    @DisplayName("seed 42 produces the frozen text sequence")
    void seedFortyTwoSequence() {
        final TokenSequenceGenerator generator = TokenSequenceGenerator.of(VOCABULARY, 42L);

        assertThat(generator.next(6)).isEqualTo("+letxxlet");
        assertThat(generator.next(6)).isEqualTo("let");
        assertThat(generator.next(6)).isEqualTo("let +let");
    }

    @Test
    @DisplayName("zero maximum consumes exactly one count draw")
    void zeroMaximumConsumesCountDraw() {
        final TokenSequenceGenerator generator = TokenSequenceGenerator.of(VOCABULARY, 7L);

        assertThat(generator.next(0)).isEmpty();
        assertThat(generator.next(3)).isEmpty();
    }

    @Test
    @DisplayName("generated text never exceeds the hard UTF-16 length bound")
    void enforcesOutputLengthBound() {
        final FragmentVocabulary vocabulary =
                FragmentVocabulary.of(List.of("x".repeat(FragmentVocabulary.MAX_FRAGMENT_LENGTH)));
        final TokenSequenceGenerator generator = TokenSequenceGenerator.of(vocabulary, 42L);

        final String text = generator.next(TokenSequenceGenerator.MAX_FRAGMENTS_PER_TEXT);

        assertThat(text.length()).isLessThanOrEqualTo(TokenSequenceGenerator.MAX_LENGTH);
    }

    @Test
    @DisplayName("only the five documented separators occur between fragments")
    void usesDocumentedSeparators() {
        final TokenSequenceGenerator generator = TokenSequenceGenerator.of(
                FragmentVocabulary.of(List.of("F")), 19L);
        final Set<String> allowed = Set.of("", " ", "\n", "\r\n", "\t");

        for (int iteration = 0; iteration < 1_000; iteration++) {
            final String text = generator.next(100);
            final String[] pieces = text.split("F", -1);
            assertThat(pieces[0]).isEmpty();
            assertThat(pieces[pieces.length - 1]).isEmpty();
            for (int index = 1; index + 1 < pieces.length; index++) {
                assertThat(allowed).contains(pieces[index]);
            }
        }
    }

    @Test
    @DisplayName("rejects invalid maximums, empty vocabulary and null vocabulary")
    void validatesArguments() {
        final TokenSequenceGenerator generator = TokenSequenceGenerator.of(VOCABULARY, 1L);

        assertThatIllegalArgumentException()
                .isThrownBy(() -> generator.next(-1))
                .withMessage("maxFragments must be between 0 and 100000: -1");
        assertThatIllegalArgumentException()
                .isThrownBy(() -> generator.next(100_001))
                .withMessage("maxFragments must be between 0 and 100000: 100001");
        assertThatIllegalArgumentException()
                .isThrownBy(() -> TokenSequenceGenerator.of(FragmentVocabulary.of(List.of()), 1L))
                .withMessage("vocabulary is empty");
        assertThatNullPointerException()
                .isThrownBy(() -> TokenSequenceGenerator.of(null, 1L))
                .withMessage("vocabulary");
    }

    @Test
    @DisplayName("string form exposes vocabulary size and current random state")
    void rendersState() {
        final TokenSequenceGenerator generator = TokenSequenceGenerator.of(VOCABULARY, 42L);

        assertThat(generator.toString()).isEqualTo(
                "TokenSequenceGenerator[fragments=3, SplitMix64[state=0x000000000000002a]]");
    }
}
