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

package de.splatgames.aether.nodes.diagnostic;

import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies restricted Damerau-Levenshtein parity, bounds and deterministic candidate ranking.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class EditDistanceTest {

    /**
     * Maximum exact distance limit.
     */
    private static final int MAX = 256;

    @Test
    @DisplayName("distance reproduces the multilingual reference table symmetrically")
    void reproducesReferenceTable() {
        final String a = "\nMäry häd ä little lämb\n\nLittle lämb\n";
        final String b = "\nMary häd ä little lämb\n\nLittle lämb\n";
        final String c = "Mary häd ä little lämb\n\nLittle lämb\n";

        assertAll(
                () -> assertThat(EditDistance.distance(a, b, MAX)).isOne(),
                () -> assertThat(EditDistance.distance(b, a, MAX)).isOne(),
                () -> assertThat(EditDistance.distance(a, c, MAX)).isEqualTo(2),
                () -> assertThat(EditDistance.distance(c, a, MAX)).isEqualTo(2),
                () -> assertThat(EditDistance.distance(b, c, MAX)).isOne(),
                () -> assertThat(EditDistance.distance(c, b, MAX)).isOne());
    }

    @Test
    @DisplayName("distance reproduces bounded insertion substitution and empty cases")
    void handlesBasicReferenceCases() {
        assertAll(
                () -> assertThat(EditDistance.distance("abc", "abcd", 1)).isOne(),
                () -> assertThat(EditDistance.distance("abc", "abcd", 0)).isOne(),
                () -> assertThat(EditDistance.distance("abc", "xyz", 3)).isEqualTo(3),
                () -> assertThat(EditDistance.distance("abc", "xyz", 2)).isEqualTo(3),
                () -> assertThat(EditDistance.distance("empty", "is_empty", MAX)).isEqualTo(3),
                () -> assertThat(EditDistance.distance("kitten", "sitting", MAX)).isEqualTo(3),
                () -> assertThat(EditDistance.distance("", "", 0)).isZero(),
                () -> assertThat(EditDistance.distance("", "abc", MAX)).isEqualTo(3));
    }

    @Test
    @DisplayName("distance counts adjacent transpositions but remains restricted")
    void computesOptimalStringAlignment() {
        assertAll(
                () -> assertThat(EditDistance.distance("ab", "ba", MAX)).isOne(),
                () -> assertThat(EditDistance.distance("abde", "bcaed", MAX)).isEqualTo(4));
    }

    @Test
    @DisplayName("distance counts UTF-16 units and refuses names longer than the bound")
    void countsUtf16AndBoundsWork() {
        assertAll(
                () -> assertThat(EditDistance.distance("a😀b", "a😀b", MAX)).isZero(),
                () -> assertThat(EditDistance.distance("😀", "", MAX)).isEqualTo(2),
                () -> assertThat(EditDistance.distance("x".repeat(257), "x".repeat(257), 0)).isOne(),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> EditDistance.distance("a", "b", -1)),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> EditDistance.distance("a", "b", 300)),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> EditDistance.distance(null, "b", 1)).withMessage("a"));
    }

    @Test
    @DisplayName("best match prioritizes ASCII case then strict distance improvements")
    void findsBestDistanceMatch() {
        assertAll(
                () -> assertThat(EditDistance.bestMatch("aaaa", List.of("aaab", "aaabc"))).isEqualTo("aaab"),
                () -> assertThat(EditDistance.bestMatch("1111111111", List.of("aaab", "aaabc"))).isNull(),
                () -> assertThat(EditDistance.bestMatch("aaaa", List.of("AAAA"))).isEqualTo("AAAA"),
                () -> assertThat(EditDistance.bestMatch("xyz", List.of("abc"))).isNull(),
                () -> assertThat(EditDistance.bestMatch("", List.of("a"))).isEqualTo("a"),
                () -> assertThat(EditDistance.bestMatch("x", List.of())).isNull());
    }

    @Test
    @DisplayName("best match keeps the first candidate when distances tie")
    void preservesTieOrder() {
        assertAll(
                () -> assertThat(EditDistance.bestMatch("cat", List.of("bat", "hat"))).isEqualTo("bat"),
                () -> assertThat(EditDistance.bestMatch("cat", List.of("hat", "bat"))).isEqualTo("hat"));
    }

    @Test
    @DisplayName("best match falls back to first equal sorted-word candidate")
    void matchesSortedWords() {
        assertThat(EditDistance.bestMatch(
                "a_variable_longer_name", List.of("a_longer_variable_name", "variable_a_name_longer")))
                .isEqualTo("a_longer_variable_name");
    }

    @Test
    @DisplayName("rank drops duplicate names and orders by distance then first appearance")
    void ranksDistinctNames() {
        final Candidate firstPort = new Candidate("first-port", "port");
        final Candidate duplicatePort = new Candidate("second-port", "port");
        final Candidate protocol = new Candidate("protocol", "protocol");
        final Candidate part = new Candidate("part", "prat");
        final List<Candidate> ranked = EditDistance.rank(
                "prot", List.of(protocol, firstPort, duplicatePort, part), Candidate::name, 10);

        assertThat(ranked).containsExactly(firstPort, part);
    }

    @Test
    @DisplayName("rank respects result limits and returns an unmodifiable list")
    void limitsRankedResults() {
        final List<String> ranked = EditDistance.rank(
                "cat", List.of("bat", "hat", "cut", "dog"), value -> value, 2);

        assertAll(
                () -> assertThat(ranked).containsExactly("bat", "hat"),
                () -> assertThat(EditDistance.rank("x", List.of("x"), value -> value, 0)).isEmpty(),
                () -> assertThatThrownBy(() -> ranked.add("x")).isInstanceOf(UnsupportedOperationException.class),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> EditDistance.rank("x", List.<String>of(), value -> value, -1)),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> EditDistance.rank("x", List.<String>of(), value -> value, 65)));
    }

    @Test
    @DisplayName("rank falls back to sorted words when distance accepts nothing")
    void ranksSortedWordFallback() {
        assertThat(EditDistance.rank(
                "a_variable_longer_name", List.of("other", "a_longer_variable_name"), value -> value, 3))
                .containsExactly("a_longer_variable_name");
    }

    @Test
    @DisplayName("candidate APIs reject null containers elements mappings and names")
    void rejectsNullCandidateInputs() {
        final List<String> withNull = new ArrayList<>();
        withNull.add(null);

        assertAll(
                () -> assertThatNullPointerException().isThrownBy(() -> EditDistance.bestMatch(null, List.of()))
                        .withMessage("lookup"),
                () -> assertThatNullPointerException().isThrownBy(() -> EditDistance.bestMatch("x", null))
                        .withMessage("candidates"),
                () -> assertThatNullPointerException().isThrownBy(() -> EditDistance.bestMatch("x", withNull))
                        .withMessage("candidate"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> EditDistance.rank("x", List.of("x"), null, 1)).withMessage("name"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> EditDistance.rank("x", List.of("x"), value -> null, 1))
                        .withMessage("name result"));
    }

    @Test
    @DisplayName("repeated matching over fixed order is deterministic")
    void matchesDeterministically() {
        final List<String> candidates = List.of("proto", "port", "protocol", "part");
        assertThat(EditDistance.bestMatch("prot", candidates))
                .isEqualTo(EditDistance.bestMatch("prot", candidates));
    }

    /**
     * Associates an object identity with the name supplied to ranking.
     *
     * @param id the test identity
     * @param name the mapped candidate name
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record Candidate(@NotNull String id, @NotNull String name) {
    }
}
