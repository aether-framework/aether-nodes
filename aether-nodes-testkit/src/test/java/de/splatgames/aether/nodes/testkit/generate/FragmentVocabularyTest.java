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

import de.splatgames.aether.nodes.kind.KindRegistry;
import de.splatgames.aether.nodes.kind.KindSpec;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.stream.IntStream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;

/**
 * Verifies vocabulary normalization, extraction, limits and value semantics.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class FragmentVocabularyTest {

    @Test
    @DisplayName("sorts and deduplicates fragments into one normal form")
    void normalizesFragments() {
        final FragmentVocabulary vocabulary = FragmentVocabulary.of(List.of("x", "+", "let", "x"));

        assertThat(vocabulary.fragments()).containsExactly("+", "let", "x");
        assertThat(vocabulary.size()).isEqualTo(3);
        assertThat(vocabulary.isEmpty()).isFalse();
    }

    @Test
    @DisplayName("collection order does not change equality or generated sequences")
    void collectionOrderIsIrrelevant() {
        final FragmentVocabulary fromList = FragmentVocabulary.of(List.of("x", "+", "let"));
        final FragmentVocabulary fromSet = FragmentVocabulary.of(Set.of("x", "+", "let"));
        final TokenSequenceGenerator first = TokenSequenceGenerator.of(fromList, 42L);
        final TokenSequenceGenerator second = TokenSequenceGenerator.of(fromSet, 42L);

        assertThat(fromSet).isEqualTo(fromList).hasSameHashCodeAs(fromList);
        assertThat(IntStream.range(0, 20).mapToObj(index -> first.next(12)).toList())
                .containsExactlyElementsOf(IntStream.range(0, 20).mapToObj(index -> second.next(12)).toList());
    }

    @Test
    @DisplayName("extracts fixed, keyword and contextual kind spellings")
    void extractsFixedTextKinds() {
        final KindRegistry registry = KindRegistry.create();
        registry.register("tiny", "PLUS", KindSpec.fixed("+"));
        registry.register("tiny", "LET", KindSpec.keyword("let"));
        registry.register("tiny", "IN", KindSpec.contextual("in"));
        registry.register("tiny", "IDENT", KindSpec.token());
        registry.register("tiny", "NODE", KindSpec.node());

        final FragmentVocabulary vocabulary = FragmentVocabulary.fromFixedTextKinds(registry);

        assertThat(vocabulary.fragments()).containsExactly("+", "in", "let");
    }

    @Test
    @DisplayName("with returns a normalized union without changing the original")
    void addsFragmentsImmutably() {
        final FragmentVocabulary original = FragmentVocabulary.of(List.of("x", "+"));

        final FragmentVocabulary extended = original.with(List.of("let", "x"));

        assertThat(original.fragments()).containsExactly("+", "x");
        assertThat(extended.fragments()).containsExactly("+", "let", "x");
        assertThat(extended).isNotSameAs(original);
    }

    @Test
    @DisplayName("accepts the fragment length limit and rejects one unit over")
    void enforcesFragmentLength() {
        final String accepted = "x".repeat(FragmentVocabulary.MAX_FRAGMENT_LENGTH);
        final String rejected = accepted + "x";

        assertThat(FragmentVocabulary.of(List.of(accepted)).fragments()).containsExactly(accepted);
        assertThatIllegalArgumentException()
                .isThrownBy(() -> FragmentVocabulary.of(List.of(rejected)))
                .withMessage("fragment 0 has 1025 UTF-16 units, at most 1024 allowed");
    }

    @Test
    @DisplayName("rejects empty fragments and names null element indices")
    void rejectsInvalidElements() {
        assertThatIllegalArgumentException()
                .isThrownBy(() -> FragmentVocabulary.of(List.of("")))
                .withMessage("fragment 0 is empty");
        assertThatNullPointerException()
                .isThrownBy(() -> FragmentVocabulary.of(Arrays.asList("x", null)))
                .withMessage("fragments[1]");
    }

    @Test
    @DisplayName("rejects more than the maximum number of distinct fragments")
    void rejectsTooManyDistinctFragments() {
        final List<String> fragments = IntStream.rangeClosed(0, FragmentVocabulary.MAX_FRAGMENTS)
                .mapToObj(Integer::toString)
                .toList();

        assertThatIllegalArgumentException()
                .isThrownBy(() -> FragmentVocabulary.of(fragments))
                .withMessage("at most 65536 distinct fragments allowed");
    }

    @Test
    @DisplayName("reports an oversized registry spelling by qualified kind name")
    void rejectsOversizedFixedText() {
        final KindRegistry registry = KindRegistry.create();
        registry.register("test", "LONG", KindSpec.fixed("x".repeat(1_025)));

        assertThatIllegalArgumentException()
                .isThrownBy(() -> FragmentVocabulary.fromFixedTextKinds(registry))
                .withMessage("fixed text of test:LONG has 1025 UTF-16 units, at most 1024 allowed");
    }

    @Test
    @DisplayName("single-fragment values hash apart and string rendering stays bounded")
    void hashesAndRendersByValue() {
        final Set<Integer> hashes = new HashSet<>();
        for (char value = 'a'; value <= 'z'; value++) {
            hashes.add(FragmentVocabulary.of(List.of(String.valueOf(value))).hashCode());
        }
        final FragmentVocabulary vocabulary = FragmentVocabulary.of(List.of(
                "a".repeat(33), "b", "c", "d", "e", "f", "g", "h", "i"));

        assertThat(hashes).hasSize(26);
        assertThat(vocabulary.toString())
                .startsWith("FragmentVocabulary[size=9, fragments=[\"aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa\"...")
                .endsWith(", ...]]");
    }

    @Test
    @DisplayName("accepts an empty collection and rejects null collections")
    void handlesEmptyAndNullCollections() {
        assertThat(FragmentVocabulary.of(List.of()).isEmpty()).isTrue();
        assertThatNullPointerException()
                .isThrownBy(() -> FragmentVocabulary.of(null))
                .withMessage("fragments");
        assertThatNullPointerException()
                .isThrownBy(() -> FragmentVocabulary.fromFixedTextKinds(null))
                .withMessage("registry");
    }
}
