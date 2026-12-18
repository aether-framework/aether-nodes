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

package de.splatgames.aether.nodes.kit.config.suggest;

import de.splatgames.aether.nodes.diagnostic.EditDistance;
import org.jetbrains.annotations.NotNull;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.Iterator;
import java.util.List;
import java.util.Locale;
import java.util.SplittableRandom;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;

/**
 * Verifies the configuration name-suggestion adapter and its delegation contract.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class NameSuggesterTest {

    @Test
    @DisplayName("distance counts an adjacent transposition as one edit")
    void distanceCountsAdjacentTranspositionAsOneEdit() {
        assertEquals(1, NameSuggester.distance("ab", "ba", 3));
    }

    @Test
    @DisplayName("distance uses optimal string alignment rather than unrestricted Damerau-Levenshtein distance")
    void distanceIsOptimalStringAlignment() {
        assertEquals(3, NameSuggester.distance("ca", "abc", 3));
    }

    @Test
    @DisplayName("distance reports limit plus one when the exact distance exceeds the limit")
    void distanceReportsLimitPlusOneWhenExceeded() {
        assertAll(
                () -> assertEquals(3, NameSuggester.distance("kitten", "sitting", 256)),
                () -> assertEquals(3, NameSuggester.distance("kitten", "sitting", 2)),
                () -> assertEquals(3, NameSuggester.distance("", "abc", 2)),
                () -> assertEquals(1, NameSuggester.distance("a", "b", 0)),
                () -> assertEquals(0, NameSuggester.distance("", "", 0)));
    }

    @Test
    @DisplayName("distance counts UTF-16 units without Unicode normalization")
    void distanceCountsUtf16Units() {
        assertAll(
                () -> assertEquals(1, NameSuggester.distance("😀", "😁", 256)),
                () -> assertEquals(2, NameSuggester.distance("é", "é", 256)));
    }

    @Test
    @DisplayName("distance treats strings longer than 256 UTF-16 units as exceeded")
    void distanceTreatsOverlongStringsAsExceeded() {
        assertAll(
                () -> assertEquals(257, NameSuggester.distance("x".repeat(257), "x".repeat(257), 256)),
                () -> assertEquals(256, NameSuggester.distance("x".repeat(256), "y".repeat(256), 256)));
    }

    @Test
    @DisplayName("distance rejects limits outside zero through 256 and accepts both endpoints")
    void distanceRejectsLimitOutsideRange() {
        assertAll(
                () -> assertEquals(
                        "edit distance limit must be in 0..256: 257",
                        assertThrows(
                                IllegalArgumentException.class,
                                () -> NameSuggester.distance("a", "a", 257)).getMessage()),
                () -> assertEquals(
                        "edit distance limit must be in 0..256: -1",
                        assertThrows(
                                IllegalArgumentException.class,
                                () -> NameSuggester.distance("a", "a", -1)).getMessage()),
                () -> assertEquals(0, NameSuggester.distance("a", "a", 0)),
                () -> assertEquals(0, NameSuggester.distance("a", "a", 256)));
    }

    @Test
    @DisplayName("distance rejects null strings with their public parameter names")
    void distanceRejectsNulls() {
        assertAll(
                () -> assertEquals(
                        "a",
                        assertThrows(
                                NullPointerException.class,
                                () -> NameSuggester.distance(null, "b", 1)).getMessage()),
                () -> assertEquals(
                        "b",
                        assertThrows(
                                NullPointerException.class,
                                () -> NameSuggester.distance("a", null, 1)).getMessage()));
    }

    @Test
    @DisplayName("best match prefers the first ASCII-case-equal candidate")
    void bestMatchPrefersAsciiCaseEquality() {
        assertAll(
                () -> assertEquals("port", NameSuggester.bestMatch("PORT", List.of("port", "prot"))),
                () -> assertEquals("AB", NameSuggester.bestMatch("ab", List.of("ba", "AB"))),
                () -> assertEquals("A", NameSuggester.bestMatch("a", List.of("A", "a"))));
    }

    @Test
    @DisplayName("best match breaks equal-distance ties by candidate order")
    void bestMatchBreaksDistanceTiesByCandidateOrder() {
        assertAll(
                () -> assertEquals("xa", NameSuggester.bestMatch("xy", List.of("xa", "ay"))),
                () -> assertEquals("ay", NameSuggester.bestMatch("xy", List.of("ay", "xa"))),
                () -> assertEquals("hosts", NameSuggester.bestMatch("hots", List.of("hosts", "host"))));
    }

    @Test
    @DisplayName("best match takes the candidate with the smallest distance")
    void bestMatchTakesTheSmallestDistance() {
        assertEquals("color", NameSuggester.bestMatch("colour", List.of("colr", "color")));
    }

    @Test
    @DisplayName("best match respects the lookup-length-dependent distance threshold")
    void bestMatchRespectsTheLengthDependentThreshold() {
        assertAll(
                () -> assertNull(NameSuggester.bestMatch("a", List.of("abcd"))),
                () -> assertEquals("a", NameSuggester.bestMatch("", List.of("a"))),
                () -> assertNull(NameSuggester.bestMatch("xy", List.of("yz"))));
    }

    @Test
    @DisplayName("best match falls back to comparing sorted words")
    void bestMatchFallsBackToSortedWords() {
        assertAll(
                () -> assertEquals("name_user", NameSuggester.bestMatch("user_name", List.of("name_user"))),
                () -> assertEquals("Name-User", NameSuggester.bestMatch("user_name", List.of("Name-User"))),
                () -> assertEquals("maxconn", NameSuggester.bestMatch("max_conn", List.of("conn_max", "maxconn"))));
    }

    @Test
    @DisplayName("best match skips only the distance pass for overlong names")
    void bestMatchSkipsOnlyTheDistancePassForOverlongNames() {
        final String shorter = "a".repeat(299);
        final String caseEqual = "A".repeat(300);
        final String wordsLookup = "a".repeat(150) + "_" + "b".repeat(150);
        final String sortedWordsCandidate = "B".repeat(150) + "." + "A".repeat(150);

        assertAll(
                () -> assertNull(NameSuggester.bestMatch("a".repeat(300), List.of(shorter))),
                () -> assertSame(caseEqual, NameSuggester.bestMatch("a".repeat(300), List.of(caseEqual))),
                () -> assertSame(
                        sortedWordsCandidate,
                        NameSuggester.bestMatch(wordsLookup, List.of(sortedWordsCandidate))));
    }

    @Test
    @DisplayName("best match folds ASCII only and is independent of the default locale")
    void bestMatchFoldsAsciiOnly() {
        final Locale previous = Locale.getDefault();
        try {
            Locale.setDefault(Locale.forLanguageTag("tr-TR"));
            assertAll(
                    () -> assertNull(NameSuggester.bestMatch("STRASSE", List.of("straße"))),
                    () -> assertEquals("id", NameSuggester.bestMatch("İd", List.of("id"))),
                    () -> assertEquals("title", NameSuggester.bestMatch("TITLE", List.of("title"))),
                    () -> assertEquals("TITLE", NameSuggester.bestMatch("title", List.of("TITLE"))));
        } finally {
            Locale.setDefault(previous);
        }
    }

    @Test
    @DisplayName("best match returns null without candidates and accepts an empty candidate")
    void bestMatchReturnsNullWithoutCandidates() {
        assertAll(
                () -> assertNull(NameSuggester.bestMatch("x", List.of())),
                () -> assertEquals("", NameSuggester.bestMatch("", List.of(""))));
    }

    @Test
    @DisplayName("best match returns the caller-supplied candidate instance")
    void bestMatchReturnsTheCandidateInstance() {
        final String candidate = new String("port");
        assertSame(candidate, NameSuggester.bestMatch("prot", List.of(candidate)));
    }

    @Test
    @DisplayName("best match iterates a single-use candidate iterable exactly once")
    void bestMatchIteratesCandidatesOnce() {
        final Iterable<String> candidates = new SingleUseIterable(List.of("xa", "ay"));
        assertEquals("xa", NameSuggester.bestMatch("xy", candidates));
    }

    @Test
    @DisplayName("best match rejects null arguments and null candidates with their parameter names")
    void bestMatchRejectsNulls() {
        assertAll(
                () -> assertEquals(
                        "lookup",
                        assertThrows(
                                NullPointerException.class,
                                () -> NameSuggester.bestMatch(null, List.of())).getMessage()),
                () -> assertEquals(
                        "candidates",
                        assertThrows(
                                NullPointerException.class,
                                () -> NameSuggester.bestMatch("a", null)).getMessage()),
                () -> assertEquals(
                        "candidate",
                        assertThrows(
                                NullPointerException.class,
                                () -> NameSuggester.bestMatch("a", Arrays.asList("a", null))).getMessage()));
    }

    @Test
    @DisplayName("adapter results agree with core edit distance for seeded inputs")
    void bestMatchAgreesWithCoreEditDistance() {
        final SplittableRandom random = new SplittableRandom(0x4B43320000000001L);
        for (int caseIndex = 0; caseIndex < 2_000; caseIndex++) {
            final String lookup = randomText(random);
            final int candidateCount = random.nextInt(7);
            final List<String> candidates = new ArrayList<>(candidateCount);
            for (int candidateIndex = 0; candidateIndex < candidateCount; candidateIndex++) {
                candidates.add(randomText(random));
            }
            final String other = randomText(random);
            final int limit = random.nextInt(5);

            assertSame(
                    EditDistance.bestMatch(lookup, candidates),
                    NameSuggester.bestMatch(lookup, candidates));
            assertEquals(
                    EditDistance.distance(lookup, other, limit),
                    NameSuggester.distance(lookup, other, limit));
        }
    }

    @Test
    @DisplayName("thousand-candidate suggestion workload stays fixed for the benchmark hook")
    void thousandCandidateWorkloadIsPinned() {
        final List<String> names = new ArrayList<>(1_000);
        for (int index = 0; index < 1_000; index++) {
            names.add(generatedName(index));
        }
        final String original = names.get(999);
        final String hit = original.substring(0, 6)
                + original.charAt(7) + original.charAt(6) + original.substring(8);

        assertAll(
                () -> assertEquals(1_000, names.size()),
                () -> assertEquals(1_000, new HashSet<>(names).size()),
                () -> assertEquals("key_vgsaaaaa", names.getFirst()),
                () -> assertEquals("key_acfljufa", original),
                () -> assertEquals("key_aclfjufa", hit),
                () -> assertEquals("key_acfljufa", NameSuggester.bestMatch(hit, names)),
                () -> assertNull(NameSuggester.bestMatch("zzzzzzzzzzzz", names)));
    }

    /**
     * Produces one deterministic differential-test string, including occasional inputs around the length bound.
     *
     * @param random the seeded random source
     * @return a string over the suggestion algorithm's separator and ASCII-case alphabet
     */
    @NotNull
    private static String randomText(@NotNull final SplittableRandom random) {
        final String alphabet = "abAB_-.";
        final int length = random.nextInt(50) == 0 ? 250 + random.nextInt(11) : random.nextInt(13);
        final StringBuilder text = new StringBuilder(length);
        for (int index = 0; index < length; index++) {
            text.append(alphabet.charAt(random.nextInt(alphabet.length())));
        }
        return text.toString();
    }

    /**
     * Generates one literal benchmark candidate from the fixed multiplicative sequence.
     *
     * @param index candidate index from zero through 999
     * @return the generated {@code key_} name
     */
    @NotNull
    private static String generatedName(final int index) {
        long value = (index * 2_654_435_761L + 12_345L) & 0xFFFF_FFFFL;
        final StringBuilder name = new StringBuilder("key_");
        for (int letter = 0; letter < 8; letter++) {
            name.append((char) ('a' + value % 26));
            value /= 26;
        }
        return name.toString();
    }

    /**
     * Supplies one iterator and fails if the adapter requests another.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class SingleUseIterable implements Iterable<String> {

        /**
         * Candidate sequence returned by the sole iterator request.
         */
        @NotNull
        private final List<String> candidates;

        /**
         * Whether an iterator has already been returned.
         */
        private boolean iterated;

        /**
         * Creates a single-use view of the candidate sequence.
         *
         * @param candidates candidate sequence to expose
         * @throws NullPointerException if {@code candidates} is {@code null}
         */
        private SingleUseIterable(@NotNull final List<String> candidates) {
            this.candidates = List.copyOf(candidates);
        }

        /**
         * Returns the sole permitted iterator.
         *
         * @return the candidate iterator
         * @throws IllegalStateException if an iterator was already returned
         */
        @Override
        @NotNull
        public Iterator<String> iterator() {
            if (this.iterated) {
                throw new IllegalStateException("candidate iterable was iterated more than once");
            }
            this.iterated = true;
            return this.candidates.iterator();
        }
    }
}
