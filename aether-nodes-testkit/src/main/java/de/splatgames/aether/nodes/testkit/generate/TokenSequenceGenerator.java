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

import de.splatgames.aether.nodes.testkit.internal.SplitMix64;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Range;

import java.util.List;
import java.util.Objects;

/**
 * Generates bounded text from vocabulary fragments and a fixed separator distribution.
 *
 * <p>Each text first draws a count from zero through the caller's maximum. Adjacent fragments are separated by nothing
 * with probability one half, one space for five of sixteen draws, or LF, CRLF or tab for one draw each. A candidate
 * that would exceed {@value #MAX_LENGTH} UTF-16 units is not appended, and generation stops after consuming its
 * draws.
 *
 * <!-- @formatter:off -->
 * {@snippet lang=java id=tokenSequences :
 * final FragmentVocabulary vocabulary = FragmentVocabulary.of(List.of("+", "let", "x"));
 * final long seed = Seed.forTest("PropertySnippets.tokenSequences");
 * final TokenSequenceGenerator generator = TokenSequenceGenerator.of(vocabulary, seed);
 * final List<Invariant<String>> invariants = List.of(
 *         Invariants.lossless(text -> DumpSnippets.parseTiny(text).value()),
 *         Invariants.rangeConsistency(text -> DumpSnippets.parseTiny(text).value()),
 *         Invariants.total(DumpSnippets::parseTiny));
 * for (int index = 0; index < 8; index++) {
 *     FuzzChecks.check(generator.next(12), invariants, seed);
 * }
 * }
 * <!-- @formatter:on -->
 *
 * <h2>Compatibility</h2>
 * The SplitMix64 draw order, separator table and length-stop rule are compatibility contracts. The same vocabulary and
 * seed produce the same sequence across JVM runs.
 *
 * <h2>Performance and thread safety</h2>
 * Work is linear in candidate fragments and returned UTF-16 units. Output contains at most
 * {@value #MAX_FRAGMENTS_PER_TEXT} fragments and {@value #MAX_LENGTH} units. The generator is mutable and confined to
 * one thread.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see FragmentVocabulary
 * @see Seed
 */
public final class TokenSequenceGenerator {

    /**
     * Maximum caller-selected fragment count for one generated text.
     */
    public static final int MAX_FRAGMENTS_PER_TEXT = 100_000;

    /**
     * Maximum generated text length in UTF-16 units.
     */
    public static final int MAX_LENGTH = 1_048_576;

    /**
     * Immutable vocabulary.
     */
    @NotNull
    private final FragmentVocabulary vocabulary;

    /**
     * Mutable compatibility random stream.
     */
    @NotNull
    private final SplitMix64 random;

    /**
     * Creates one generator before its first count draw.
     *
     * @param vocabulary non-empty vocabulary
     * @param seed initial SplitMix64 state
     */
    private TokenSequenceGenerator(@NotNull final FragmentVocabulary vocabulary, final long seed) {
        this.vocabulary = vocabulary;
        this.random = SplitMix64.of(seed);
    }

    /**
     * Creates a generator at a reproducible initial state.
     *
     * @param vocabulary fragments available for each generated position
     * @param seed initial generator state
     * @return a new mutable generator
     * @throws NullPointerException if {@code vocabulary} is {@code null}
     * @throws IllegalArgumentException if {@code vocabulary} is empty
     */
    @NotNull
    @Contract(value = "_, _ -> new", pure = true)
    public static TokenSequenceGenerator of(@NotNull final FragmentVocabulary vocabulary, final long seed) {
        Objects.requireNonNull(vocabulary, "vocabulary");
        if (vocabulary.isEmpty()) {
            throw new IllegalArgumentException("vocabulary is empty");
        }
        return new TokenSequenceGenerator(vocabulary, seed);
    }

    /**
     * Generates one text containing at most the requested number of fragments.
     *
     * <p>A maximum of zero returns the empty string but still consumes the count draw. The returned text never exceeds
     * {@value #MAX_LENGTH} UTF-16 units.
     *
     * @param maxFragments inclusive upper bound on generated fragment count
     * @return the next bounded text in the seeded sequence
     * @throws IllegalArgumentException if {@code maxFragments} is outside {@code 0..100000}
     */
    @NotNull
    @Contract(mutates = "this")
    public String next(@Range(from = 0, to = MAX_FRAGMENTS_PER_TEXT) final int maxFragments) {
        if (maxFragments < 0 || maxFragments > MAX_FRAGMENTS_PER_TEXT) {
            throw new IllegalArgumentException(
                    "maxFragments must be between 0 and " + MAX_FRAGMENTS_PER_TEXT + ": " + maxFragments);
        }
        final int count = this.random.nextInt(maxFragments + 1);
        final StringBuilder result = new StringBuilder(Math.min(MAX_LENGTH, count * 4));
        final List<String> fragments = this.vocabulary.fragments();
        for (int index = 0; index < count; index++) {
            final String separator = index == 0 ? "" : separator(this.random.nextInt(16));
            final String fragment = fragments.get(this.random.nextInt(fragments.size()));
            if ((long) result.length() + separator.length() + fragment.length() > MAX_LENGTH) {
                break;
            }
            result.append(separator).append(fragment);
        }
        return result.toString();
    }

    /**
     * Renders vocabulary size and current random state without consuming a draw.
     *
     * @return bounded generator state
     */
    @Override
    @NotNull
    public String toString() {
        return "TokenSequenceGenerator[fragments=" + this.vocabulary.size() + ", " + this.random + ']';
    }

    /**
     * Maps one four-bit draw to the fixed separator distribution.
     *
     * @param draw value from zero through fifteen
     * @return selected separator
     */
    @NotNull
    private static String separator(final int draw) {
        return switch (draw) {
            case 0, 1, 2, 3, 4, 5, 6, 7 -> "";
            case 8, 9, 10, 11, 12 -> " ";
            case 13 -> "\n";
            case 14 -> "\r\n";
            case 15 -> "\t";
            default -> throw new AssertionError("separator draw outside 0..15: " + draw);
        };
    }
}
