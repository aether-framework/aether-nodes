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

import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Range;
import org.jetbrains.annotations.Unmodifiable;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.function.Function;

/**
 * Provides bounded typo matching with restricted Damerau-Levenshtein distance over UTF-16 units.
 *
 * <p>The distance is optimal string alignment: adjacent transpositions count as one, but a substring cannot be edited
 * more than once. Work is bounded to strings of at most 256 UTF-16 units and three rows of at most 257 integers.
 * Longer strings report the limit as exceeded rather than allocating a larger matrix.
 *
 * <h2>Usage</h2>
 * <!-- @formatter:off -->
 * {@snippet lang=java id=didYouMean :
 * final String best = EditDistance.bestMatch("prot", List.of("port", "protocol"));
 * final List<String> ranked = EditDistance.rank(
 *         "prot", List.of("protocol", "port", "host"), value -> value, 2);
 * return best + " " + ranked;
 * }
 * <!-- @formatter:on -->
 *
 * <h2>Determinism and thread safety</h2>
 * Candidate iteration order breaks ties. ASCII-only case folding makes results independent of the default locale.
 * Methods are pure and thread-safe. Runtime is linear in the candidate count and, per distance call, quadratic in at
 * most 256 UTF-16 units.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class EditDistance {

    /**
     * Maximum accepted string length and distance limit.
     */
    private static final int MAX = 256;

    /**
     * Sentinel safely above every possible bounded cell value.
     */
    private static final int LARGE = Integer.MAX_VALUE / 4;

    /**
     * Prevents construction of the static algorithm container.
     */
    private EditDistance() {
        throw new AssertionError("no instances");
    }

    /**
     * Computes bounded optimal-string-alignment distance in UTF-16 code units.
     *
     * <p>The exact distance is returned when it is at most {@code limit}; otherwise the result is exactly
     * {@code limit + 1}. Either string longer than 256 UTF-16 units reports the limit as exceeded, including two equal
     * long strings.
     *
     * @param a the first string
     * @param b the second string
     * @param limit the largest exact distance requested, from zero to 256
     * @return the exact distance, or {@code limit + 1} when the bound is exceeded
     * @throws NullPointerException if {@code a} or {@code b} is {@code null}
     * @throws IllegalArgumentException if {@code limit} is outside {@code 0..256}
     */
    @Contract(pure = true)
    public static int distance(@NotNull final String a, @NotNull final String b,
                               @Range(from = 0, to = MAX) final int limit) {
        Objects.requireNonNull(a, "a");
        Objects.requireNonNull(b, "b");
        if (limit < 0 || limit > MAX) {
            throw new IllegalArgumentException("edit distance limit must be in 0..256: " + limit);
        }
        if (a.length() > MAX || b.length() > MAX) {
            return limit + 1;
        }
        final String longer = a.length() >= b.length() ? a : b;
        final String shorter = a.length() >= b.length() ? b : a;
        final int minimumDistance = longer.length() - shorter.length();
        if (minimumDistance > limit) {
            return limit + 1;
        }
        int prefix = 0;
        while (prefix < shorter.length() && longer.charAt(prefix) == shorter.charAt(prefix)) {
            prefix++;
        }
        int suffix = 0;
        while (suffix < shorter.length() - prefix
                && longer.charAt(longer.length() - suffix - 1)
                == shorter.charAt(shorter.length() - suffix - 1)) {
            suffix++;
        }
        final int longerLength = longer.length() - prefix - suffix;
        final int shorterLength = shorter.length() - prefix - suffix;
        if (shorterLength == 0) {
            return minimumDistance;
        }
        int[] previousPrevious = new int[shorterLength + 1];
        int[] previous = new int[shorterLength + 1];
        int[] current = new int[shorterLength + 1];
        Arrays.fill(previousPrevious, LARGE);
        for (int column = 0; column <= shorterLength; column++) {
            previous[column] = column;
        }
        for (int row = 1; row <= longerLength; row++) {
            current[0] = row;
            int rowMinimum = row;
            final char left = longer.charAt(prefix + row - 1);
            for (int column = 1; column <= shorterLength; column++) {
                final char right = shorter.charAt(prefix + column - 1);
                final int substitution = previous[column - 1] + (left == right ? 0 : 1);
                int value = Math.min(Math.min(previous[column] + 1, current[column - 1] + 1), substitution);
                if (row > 1 && column > 1
                        && left == shorter.charAt(prefix + column - 2)
                        && longer.charAt(prefix + row - 2) == right) {
                    value = Math.min(value, previousPrevious[column - 2] + 1);
                }
                current[column] = value;
                rowMinimum = Math.min(rowMinimum, value);
            }
            if (rowMinimum > limit) {
                return limit + 1;
            }
            final int[] rotation = previousPrevious;
            previousPrevious = previous;
            previous = current;
            current = rotation;
        }
        return previous[shorterLength] <= limit ? previous[shorterLength] : limit + 1;
    }

    /**
     * Finds one suggestion using ASCII-case equality, bounded edit distance and sorted-word fallback.
     *
     * <p>The first ASCII-case-insensitive equal candidate wins. Otherwise the initial threshold is
     * {@code max(lookup.length(), 3) / 3}; each accepted candidate tightens it so a later tie cannot replace the first.
     * If no distance candidate is accepted, the first candidate whose dot-, hyphen- and underscore-separated words
     * match after ASCII lower-casing and sorting wins. Candidates longer than 256 units participate only in the first
     * and fallback steps. Candidate order is therefore part of the caller's contract.
     *
     * @param lookup the misspelled or unmatched name
     * @param candidates candidates in deterministic tie-break order
     * @return the best candidate string, or {@code null} when no step finds one
     * @throws NullPointerException if {@code lookup}, {@code candidates} or a candidate is {@code null}
     */
    @Nullable
    @Contract(pure = true)
    public static String bestMatch(@NotNull final String lookup, @NotNull final Iterable<String> candidates) {
        Objects.requireNonNull(lookup, "lookup");
        Objects.requireNonNull(candidates, "candidates");
        final List<String> values = new ArrayList<>();
        for (final String candidate : candidates) {
            values.add(Objects.requireNonNull(candidate, "candidate"));
        }
        for (final String candidate : values) {
            if (equalsIgnoreAsciiCase(lookup, candidate)) {
                return candidate;
            }
        }
        if (lookup.length() <= MAX) {
            int threshold = Math.max(lookup.length(), 3) / 3;
            String best = null;
            for (final String candidate : values) {
                if (candidate.length() > MAX) {
                    continue;
                }
                final int candidateDistance = distance(lookup, candidate, threshold);
                if (candidateDistance == 0) {
                    return candidate;
                }
                if (candidateDistance <= threshold) {
                    best = candidate;
                    threshold = candidateDistance - 1;
                }
            }
            if (best != null) {
                return best;
            }
        }
        final List<String> lookupWords = sortedWords(lookup);
        for (final String candidate : values) {
            if (lookupWords.equals(sortedWords(candidate))) {
                return candidate;
            }
        }
        return null;
    }

    /**
     * Ranks distinct candidate names by bounded distance and first appearance.
     *
     * <p>The threshold is {@code max(lookup.length(), 3) / 3} and is not tightened. ASCII-case-insensitive equality has
     * distance zero. Duplicate names keep their first candidate. If no candidate passes the distance threshold, the
     * method returns sorted-word matches in candidate order. Names longer than 256 units participate only in that
     * fallback. The result contains candidate objects rather than their mapped names.
     *
     * @param <T> the candidate type
     * @param lookup the misspelled or unmatched name
     * @param candidates candidate objects in deterministic tie-break order
     * @param name the pure name mapping; results must be non-null
     * @param limit the maximum result count from zero to 64
     * @return an unmodifiable list of at most {@code limit} candidates
     * @throws NullPointerException if {@code lookup}, {@code candidates}, {@code name} or a mapped name is {@code null}
     * @throws IllegalArgumentException if {@code limit} is outside {@code 0..64}
     */
    @NotNull
    public static <T> @Unmodifiable List<T> rank(@NotNull final String lookup,
            @NotNull final Iterable<? extends T> candidates,
            @NotNull final Function<? super T, String> name,
            @Range(from = 0, to = 64) final int limit) {
        Objects.requireNonNull(lookup, "lookup");
        Objects.requireNonNull(candidates, "candidates");
        Objects.requireNonNull(name, "name");
        if (limit < 0 || limit > 64) {
            throw new IllegalArgumentException("rank limit must be in 0..64: " + limit);
        }
        if (limit == 0) {
            return List.of();
        }
        final Set<String> seenNames = new LinkedHashSet<>();
        final List<Named<T>> named = new ArrayList<>();
        int position = 0;
        for (final T candidate : candidates) {
            final String candidateName = Objects.requireNonNull(name.apply(candidate), "name result");
            if (seenNames.add(candidateName)) {
                named.add(new Named<>(candidate, candidateName, position));
            }
            position++;
        }
        final List<Ranked<T>> accepted = new ArrayList<>();
        if (lookup.length() <= MAX) {
            final int threshold = Math.max(lookup.length(), 3) / 3;
            for (final Named<T> candidate : named) {
                if (candidate.name().length() <= MAX) {
                    final int candidateDistance = equalsIgnoreAsciiCase(lookup, candidate.name())
                            ? 0 : distance(lookup, candidate.name(), threshold);
                    if (candidateDistance <= threshold) {
                        accepted.add(new Ranked<>(candidate.value(), candidateDistance, candidate.position()));
                    }
                }
            }
        }
        if (!accepted.isEmpty()) {
            accepted.sort(Comparator.comparingInt((final Ranked<T> ranked) -> ranked.distance())
                    .thenComparingInt(Ranked::position));
            final List<T> result = new ArrayList<>(Math.min(limit, accepted.size()));
            for (int index = 0; index < accepted.size() && index < limit; index++) {
                result.add(accepted.get(index).value());
            }
            return List.copyOf(result);
        }
        final List<String> lookupWords = sortedWords(lookup);
        final List<T> fallback = new ArrayList<>();
        for (final Named<T> candidate : named) {
            if (lookupWords.equals(sortedWords(candidate.name()))) {
                fallback.add(candidate.value());
                if (fallback.size() == limit) {
                    break;
                }
            }
        }
        return List.copyOf(fallback);
    }

    /**
     * Compares equal-length strings after folding only ASCII lower-case letters to upper case.
     *
     * @param left the first string
     * @param right the second string
     * @return {@code true} when every folded UTF-16 unit is equal
     */
    @Contract(pure = true)
    private static boolean equalsIgnoreAsciiCase(@NotNull final String left, @NotNull final String right) {
        if (left.length() != right.length()) {
            return false;
        }
        for (int index = 0; index < left.length(); index++) {
            if (foldAscii(left.charAt(index)) != foldAscii(right.charAt(index))) {
                return false;
            }
        }
        return true;
    }

    /**
     * Folds one lower-case ASCII unit to upper case and leaves every other unit unchanged.
     *
     * @param character the UTF-16 unit
     * @return the locale-independent folded unit
     */
    @Contract(pure = true)
    private static char foldAscii(final char character) {
        return character >= 'a' && character <= 'z' ? (char) (character - ('a' - 'A')) : character;
    }

    /**
     * Splits on dot, hyphen and underscore, ASCII-lower-cases each word and sorts naturally.
     *
     * @param value the name to normalize
     * @return a mutable-free sorted word list including empty edge words
     */
    @NotNull
    private static List<String> sortedWords(@NotNull final String value) {
        final List<String> words = new ArrayList<>();
        final StringBuilder word = new StringBuilder();
        for (int index = 0; index < value.length(); index++) {
            final char character = value.charAt(index);
            if (character == '_' || character == '-' || character == '.') {
                words.add(word.toString());
                word.setLength(0);
            } else {
                word.append(character >= 'A' && character <= 'Z'
                        ? (char) (character + ('a' - 'A')) : character);
            }
        }
        words.add(word.toString());
        words.sort(String::compareTo);
        return List.copyOf(words);
    }

    /**
     * Retains one first-occurrence candidate and its mapped name for both ranking phases.
     *
     * @param <T> the candidate type
     * @param value the candidate object
     * @param name the non-null mapped name
     * @param position the original iteration index
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record Named<T>(T value, @NotNull String name, int position) {
    }

    /**
     * Retains one accepted candidate with its stable sorting keys.
     *
     * @param <T> the candidate type
     * @param value the candidate object
     * @param distance the accepted distance
     * @param position the original iteration index
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record Ranked<T>(T value, int distance, int position) {
    }
}
