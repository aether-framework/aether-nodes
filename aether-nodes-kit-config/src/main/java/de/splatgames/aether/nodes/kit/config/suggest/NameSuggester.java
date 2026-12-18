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
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Range;

import java.util.Objects;

/**
 * Suggests the closest declared name for a misspelled configuration key or choice.
 *
 * <h2>Usage</h2>
 *
 * <p>Candidates are the names that the lookup could have meant, in the order in which ties are to be broken, such as
 * the declaration order of a schema table.
 *
 * <!-- @formatter:off -->
 * {@snippet lang=java id=configSuggest :
 * final List<String> declared = List.of("host", "port", "timeout");
 * final String typo = NameSuggester.bestMatch("prot", declared);
 * final String caseOnly = NameSuggester.bestMatch("PORT", declared);
 * final String unrelated = NameSuggester.bestMatch("colour", declared);
 * // typo      -> port
 * // caseOnly  -> port
 * // unrelated -> null
 * }
 * <!-- @formatter:on -->
 *
 * <h2>Contract</h2>
 *
 * <p>Matching applies three passes in order. The first pass returns the first candidate equal to the lookup when ASCII
 * letters are compared without case; non-ASCII letters must match exactly. The second pass returns the candidate with
 * the smallest optimal-string-alignment distance no greater than {@code max(lookup.length(), 3) / 3}. This threshold is
 * {@code 1} for lookups of up to five UTF-16 units, {@code 2} for lookups of six to eight units, and increases with the
 * lookup length. The first candidate wins when distances tie. The third pass returns the first candidate whose words,
 * split at {@code .}, {@code -}, and {@code _}, converted to ASCII lower case, and sorted, equal the lookup's words.
 * The result is {@code null} when no pass finds a match.
 *
 * <p>Lengths and edits count UTF-16 units, so a surrogate pair occupies two units. No Unicode normalization is applied;
 * U+0065 followed by U+0301 has distance {@code 2} from U+00E9. Strings longer than 256 units participate only in the
 * case-equality and sorted-word passes. Results are independent of the default locale. Keys are compared as spelled; a
 * caller whose table normalizes keys passes spelled or normalized names consistently.
 *
 * <h2>Thread safety</h2>
 *
 * <p>The container is stateless, and all methods are pure and thread-safe. The candidate iterable is read once and is
 * not retained. Concurrent mutation of that iterable is the caller's responsibility.
 *
 * <h2>Performance</h2>
 *
 * <p>Matching is linear in the number of candidates. Each distance computation examines at most 256 by 256 cells and
 * exits early once a row exceeds the applicable limit.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see EditDistance
 */
public final class NameSuggester {

    /**
     * Prevents instantiation of the static suggestion container.
     */
    private NameSuggester() {
    }

    /**
     * Finds the closest candidate by ASCII-case equality, optimal-string-alignment distance, or sorted words.
     *
     * <p>The returned object is the candidate string instance supplied by the iterable. The iterable is traversed
     * exactly once and is not retained. Every candidate is validated before matching, so a {@code null} element fails
     * even when an earlier element would otherwise match.
     *
     * @param lookup the misspelled name to match
     * @param candidates the declared names in tie-breaking order
     * @return the best candidate, or {@code null} when no pass finds one
     * @throws NullPointerException if {@code lookup}, {@code candidates}, or any candidate is {@code null}
     */
    @Nullable
    @Contract(pure = true)
    public static String bestMatch(@NotNull final String lookup, @NotNull final Iterable<String> candidates) {
        Objects.requireNonNull(lookup, "lookup");
        Objects.requireNonNull(candidates, "candidates");
        return EditDistance.bestMatch(lookup, candidates);
    }

    /**
     * Computes the optimal-string-alignment distance between two strings in UTF-16 units.
     *
     * <p>The result is the exact distance when it is at most {@code limit}; otherwise it is {@code limit + 1}. If
     * either string is longer than 256 UTF-16 units, the result is also {@code limit + 1}, including when the strings
     * are equal. Adjacent transposition counts as one edit. Unicode normalization is not applied.
     *
     * @param a the first string
     * @param b the second string
     * @param limit the greatest exact distance to compute, in the range {@code 0..256}
     * @return the distance when it does not exceed {@code limit}; otherwise {@code limit + 1}
     * @throws NullPointerException if {@code a} or {@code b} is {@code null}
     * @throws IllegalArgumentException if {@code limit} is outside {@code 0..256}
     */
    @Contract(pure = true)
    public static int distance(@NotNull final String a, @NotNull final String b,
                               @Range(from = 0, to = 256) final int limit) {
        Objects.requireNonNull(a, "a");
        Objects.requireNonNull(b, "b");
        return EditDistance.distance(a, b, limit);
    }
}
