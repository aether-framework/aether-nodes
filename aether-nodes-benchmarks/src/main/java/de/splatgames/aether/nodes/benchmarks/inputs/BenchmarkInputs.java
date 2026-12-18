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

package de.splatgames.aether.nodes.benchmarks.inputs;

import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Range;

import java.util.Objects;

/**
 * Creates deterministic synthetic text and offset sequences for benchmarks.
 *
 * <p>Every generator depends only on its arguments. Text generators append complete lines until they reach the
 * requested lower bound, so a positive result has a length from {@code targetChars} through
 * {@code targetChars + 63}. Offset generators use UTF-16 code-unit positions and may include the end position.
 *
 * <h2>Thread safety</h2>
 * All methods are stateless and thread-safe. Each invocation owns its mutable generator state and result storage.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class BenchmarkInputs {

    /**
     * Defines the default seed used by overloads without an explicit seed.
     */
    public static final long DEFAULT_SEED = 0x6A09E667F3BCC909L;

    /**
     * Prevents construction of the stateless input factory.
     */
    private BenchmarkInputs() {
        throw new AssertionError("no instances");
    }

    /**
     * Creates deterministic ASCII configuration-like text with the default seed.
     *
     * @param targetChars the requested minimum number of UTF-16 code units; zero returns an empty string
     * @return complete LF-terminated lines whose total length reaches the requested lower bound
     * @throws IllegalArgumentException if {@code targetChars} is negative
     */
    @NotNull
    @Contract(pure = true)
    public static String config(@Range(from = 0, to = Integer.MAX_VALUE) final int targetChars) {
        return config(targetChars, DEFAULT_SEED);
    }

    /**
     * Creates deterministic ASCII configuration-like text with an explicit seed.
     *
     * <p>Lines are comments, sections, assignments or empty lines. Keys and sections contain lowercase ASCII letters,
     * digits and underscores, and every line including its LF terminator is at most 64 UTF-16 code units.
     *
     * @param targetChars the requested minimum number of UTF-16 code units; zero returns an empty string
     * @param seed the complete deterministic generator seed
     * @return complete LF-terminated lines whose total length reaches the requested lower bound
     * @throws IllegalArgumentException if {@code targetChars} is negative
     */
    @NotNull
    @Contract(pure = true)
    public static String config(@Range(from = 0, to = Integer.MAX_VALUE) final int targetChars, final long seed) {
        requireNonNegative("targetChars", targetChars);
        final StringBuilder result = new StringBuilder(capacityFor(targetChars));
        final SplitMix64 random = new SplitMix64(seed);
        while (result.length() < targetChars) {
            appendConfigLine(result, random);
        }
        return result.toString();
    }

    /**
     * Creates deterministic Unicode configuration-like text with the default seed.
     *
     * @param targetChars the requested minimum number of UTF-16 code units; zero returns an empty string
     * @return complete LF-terminated lines containing representative Unicode spellings
     * @throws IllegalArgumentException if {@code targetChars} is negative
     */
    @NotNull
    @Contract(pure = true)
    public static String astral(@Range(from = 0, to = Integer.MAX_VALUE) final int targetChars) {
        return astral(targetChars, DEFAULT_SEED);
    }

    /**
     * Creates deterministic Unicode configuration-like text with an explicit seed.
     *
     * <p>The text mixes ASCII, Latin-1, combining sequences and valid supplementary code points. A request of at least
     * 256 UTF-16 code units always contains a combining mark and a supplementary code point. Every generated line is
     * complete, contains no carriage return and is at most 64 UTF-16 code units including its LF terminator.
     *
     * @param targetChars the requested minimum number of UTF-16 code units; zero returns an empty string
     * @param seed the complete deterministic generator seed
     * @return complete LF-terminated lines whose total length reaches the requested lower bound
     * @throws IllegalArgumentException if {@code targetChars} is negative
     */
    @NotNull
    @Contract(pure = true)
    public static String astral(@Range(from = 0, to = Integer.MAX_VALUE) final int targetChars, final long seed) {
        requireNonNegative("targetChars", targetChars);
        final StringBuilder result = new StringBuilder(capacityFor(targetChars));
        final SplitMix64 random = new SplitMix64(seed);
        if (targetChars > 0) {
            result.append("# alpha é é ").appendCodePoint(0x1F600).append('\n');
        }
        while (result.length() < targetChars) {
            appendAstralLine(result, random);
        }
        return result.toString();
    }

    /**
     * Converts LF line terminators to CRLF without accepting already normalized carriage returns.
     *
     * @param text the text containing no carriage return
     * @return a string in which every LF is preceded by one carriage return
     * @throws NullPointerException if {@code text} is {@code null}
     * @throws IllegalArgumentException if {@code text} already contains a carriage return
     */
    @NotNull
    @Contract(value = "_ -> new", pure = true)
    public static String crlf(@NotNull final String text) {
        Objects.requireNonNull(text, "text");
        if (text.indexOf('\r') >= 0) {
            throw new IllegalArgumentException("text must not contain a carriage return");
        }
        final StringBuilder result = new StringBuilder(capacityFor(text.length()));
        for (int index = 0; index < text.length(); index++) {
            final char character = text.charAt(index);
            if (character == '\n') {
                result.append('\r');
            }
            result.append(character);
        }
        return result.toString();
    }

    /**
     * Creates balanced brace lines with increasing indentation toward the center.
     *
     * @param depth the number of opening and closing brace lines; zero returns an empty string
     * @return balanced LF-terminated brace lines at the requested depth
     * @throws IllegalArgumentException if {@code depth} is negative
     */
    @NotNull
    @Contract(pure = true)
    public static String deepNesting(@Range(from = 0, to = Integer.MAX_VALUE) final int depth) {
        requireNonNegative("depth", depth);
        final StringBuilder result = new StringBuilder((int) Math.min((long) depth * 4L, 1_048_576L));
        for (int level = 0; level < depth; level++) {
            result.append(" ".repeat(level)).append('{').append('\n');
        }
        for (int level = depth - 1; level >= 0; level--) {
            result.append(" ".repeat(level)).append('}').append('\n');
        }
        return result.toString();
    }

    /**
     * Creates evenly spaced offsets in ascending order, including zero when the result is non-empty.
     *
     * @param text the text whose inclusive end position bounds every result
     * @param count the requested number of offsets; zero returns an empty array
     * @return a fresh non-decreasing array of offsets in {@code [0, text.length()]}
     * @throws NullPointerException if {@code text} is {@code null}
     * @throws IllegalArgumentException if {@code count} is negative
     */
    @NotNull
    @Contract(value = "_, _ -> new", pure = true)
    public static int[] ascendingOffsets(@NotNull final String text,
                                         @Range(from = 0, to = Integer.MAX_VALUE) final int count) {
        Objects.requireNonNull(text, "text");
        requireNonNegative("count", count);
        final int[] result = new int[count];
        for (int index = 0; index < count; index++) {
            result[index] = (int) ((long) index * text.length() / count);
        }
        return result;
    }

    /**
     * Creates deterministic pseudo-random offsets over the inclusive text range.
     *
     * @param text the text whose inclusive end position bounds every result
     * @param count the requested number of offsets; zero returns an empty array
     * @param seed the complete deterministic generator seed
     * @return a fresh array of offsets in {@code [0, text.length()]}
     * @throws NullPointerException if {@code text} is {@code null}
     * @throws IllegalArgumentException if {@code count} is negative
     */
    @NotNull
    @Contract(value = "_, _, _ -> new", pure = true)
    public static int[] randomOffsets(@NotNull final String text,
                                      @Range(from = 0, to = Integer.MAX_VALUE) final int count, final long seed) {
        Objects.requireNonNull(text, "text");
        requireNonNegative("count", count);
        final int[] result = new int[count];
        final SplitMix64 random = new SplitMix64(seed);
        final long bound = (long) text.length() + 1L;
        for (int index = 0; index < count; index++) {
            result[index] = (int) Math.floorMod(random.nextLong(), bound);
        }
        return result;
    }

    /**
     * Appends one bounded ASCII line selected by the generator.
     *
     * @param result the target text builder
     * @param random the deterministic generator
     */
    private static void appendConfigLine(@NotNull final StringBuilder result, @NotNull final SplitMix64 random) {
        switch (random.nextInt(4)) {
            case 0 -> result.append('\n');
            case 1 -> {
                result.append("# ");
                appendAsciiWord(result, random, 4 + random.nextInt(7));
                result.append(' ');
                appendAsciiWord(result, random, 4 + random.nextInt(7));
                result.append('\n');
            }
            case 2 -> {
                result.append('[');
                appendIdentifier(result, random, 4 + random.nextInt(9));
                result.append("]\n");
            }
            default -> {
                appendIdentifier(result, random, 4 + random.nextInt(9));
                result.append(" = ");
                appendAsciiValue(result, random);
                result.append('\n');
            }
        }
    }

    /**
     * Appends one bounded Unicode-rich line selected by the generator.
     *
     * @param result the target text builder
     * @param random the deterministic generator
     */
    private static void appendAstralLine(@NotNull final StringBuilder result, @NotNull final SplitMix64 random) {
        switch (random.nextInt(4)) {
            case 0 -> result.append('\n');
            case 1 -> {
                result.append("# ");
                appendUnicodeWord(result, random, 3 + random.nextInt(4));
                result.append(' ');
                appendUnicodeWord(result, random, 3 + random.nextInt(4));
                result.append('\n');
            }
            case 2 -> {
                result.append('[');
                appendIdentifier(result, random, 4 + random.nextInt(9));
                result.append("]\n");
            }
            default -> {
                appendIdentifier(result, random, 4 + random.nextInt(9));
                result.append(" = \"");
                appendUnicodeWord(result, random, 3 + random.nextInt(4));
                result.append("\"\n");
            }
        }
    }

    /**
     * Appends a lowercase identifier accepted by the generated configuration shape.
     *
     * @param result the target text builder
     * @param random the deterministic generator
     * @param length the positive identifier length
     */
    private static void appendIdentifier(@NotNull final StringBuilder result, @NotNull final SplitMix64 random,
                                         final int length) {
        result.append((char) ('a' + random.nextInt(26)));
        for (int index = 1; index < length; index++) {
            final int choice = random.nextInt(37);
            if (choice < 26) {
                result.append((char) ('a' + choice));
            } else if (choice < 36) {
                result.append((char) ('0' + choice - 26));
            } else {
                result.append('_');
            }
        }
    }

    /**
     * Appends a lowercase ASCII word of the requested length.
     *
     * @param result the target text builder
     * @param random the deterministic generator
     * @param length the positive word length
     */
    private static void appendAsciiWord(@NotNull final StringBuilder result, @NotNull final SplitMix64 random,
                                        final int length) {
        for (int index = 0; index < length; index++) {
            result.append((char) ('a' + random.nextInt(26)));
        }
    }

    /**
     * Appends one decimal, bare-word or quoted-word value.
     *
     * @param result the target text builder
     * @param random the deterministic generator
     */
    private static void appendAsciiValue(@NotNull final StringBuilder result, @NotNull final SplitMix64 random) {
        switch (random.nextInt(3)) {
            case 0 -> result.append(Math.floorMod(random.nextLong(), 1_000_000L));
            case 1 -> appendAsciiWord(result, random, 4 + random.nextInt(7));
            default -> {
                result.append('"');
                appendAsciiWord(result, random, 3 + random.nextInt(5));
                result.append(' ');
                appendAsciiWord(result, random, 3 + random.nextInt(5));
                result.append('"');
            }
        }
    }

    /**
     * Appends a word made from ASCII, Latin-1, combining and supplementary units.
     *
     * @param result the target text builder
     * @param random the deterministic generator
     * @param units the number of independently selected word units
     */
    private static void appendUnicodeWord(@NotNull final StringBuilder result, @NotNull final SplitMix64 random,
                                          final int units) {
        for (int index = 0; index < units; index++) {
            switch (random.nextInt(4)) {
                case 0 -> result.append((char) ('a' + random.nextInt(26)));
                case 1 -> result.append('é');
                case 2 -> result.append('e').append('́');
                default -> result.appendCodePoint(0x1F600 + random.nextInt(0x50));
            }
        }
    }

    /**
     * Returns a bounded initial builder capacity without overflowing an integer.
     *
     * @param targetChars the non-negative requested text size
     * @return the requested size plus one maximum line, saturated at the largest array size
     */
    private static int capacityFor(final int targetChars) {
        return targetChars <= Integer.MAX_VALUE - 64 ? targetChars + 64 : Integer.MAX_VALUE;
    }

    /**
     * Rejects a negative size with its argument name and value.
     *
     * @param name the argument name included in the failure
     * @param value the value to validate
     * @throws IllegalArgumentException if {@code value} is negative
     */
    private static void requireNonNegative(@NotNull final String name, final int value) {
        if (value < 0) {
            throw new IllegalArgumentException(name + " must not be negative: " + value);
        }
    }

    /**
     * Implements a pinned SplitMix64 sequence independent of JDK random-generator contracts.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class SplitMix64 {

        /**
         * Holds the state advanced once for each generated value.
         */
        private long state;

        /**
         * Starts the sequence at the supplied seed.
         *
         * @param seed the initial state
         */
        private SplitMix64(final long seed) {
            this.state = seed;
        }

        /**
         * Returns the next mixed 64-bit value.
         *
         * @return the next deterministic value
         */
        private long nextLong() {
            this.state += 0x9E3779B97F4A7C15L;
            long value = this.state;
            value = (value ^ value >>> 30) * 0xBF58476D1CE4E5B9L;
            value = (value ^ value >>> 27) * 0x94D049BB133111EBL;
            return value ^ value >>> 31;
        }

        /**
         * Returns a non-negative value below a positive bound.
         *
         * @param bound the exclusive positive upper bound
         * @return the next deterministic bounded value
         * @throws IllegalArgumentException if {@code bound} is not positive
         */
        private int nextInt(final int bound) {
            if (bound <= 0) {
                throw new IllegalArgumentException("bound must be positive: " + bound);
            }
            return (int) Math.floorMod(nextLong(), bound);
        }
    }
}
