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

package de.splatgames.aether.nodes.ir.dataflow;

import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.Debug;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Range;

import java.util.Arrays;
import java.util.Objects;
import java.util.function.IntConsumer;

/**
 * Represents an immutable set of non-negative integer facts as dense membership bits.
 *
 * <h2>Usage</h2>
 * Values support persistent single-bit updates and the three common bit-vector operations. Operations reuse an operand
 * when its membership already equals the result.
 *
 * <!-- @formatter:off -->
 * {@snippet lang=java id=denseBits :
 * final DenseBits live = DenseBits.of(1, 3).with(5).minus(DenseBits.of(1));
 * return live.toString();
 * }
 * <!-- @formatter:on -->
 *
 * <h2>Contract</h2>
 * Bit indices range from zero through {@link Integer#MAX_VALUE}. A high bit allocates every intervening 64-bit word;
 * storing bit {@code Integer.MAX_VALUE} alone therefore requires 33,554,432 words, approximately 256 MiB for the word
 * array. {@link #empty()} is canonical, and every operation producing the empty set returns that shared instance.
 *
 * <p>{@link #union(DenseBits)} returns its receiver when the argument is a subset, returns the argument when the
 * receiver is a proper subset, and otherwise returns a new value. {@link #intersection(DenseBits)} and
 * {@link #minus(DenseBits)} return their receiver when membership is unchanged. Hashes are derived from all membership
 * words, are deterministic and remain stable within a release.
 *
 * <h2>Thread safety</h2>
 * Values are immutable and thread-safe. They are safe map keys and suitable states for {@link DataflowAnalysis}.
 *
 * <h2>Performance</h2>
 * Membership is constant time. Persistent updates copy the represented words. Set operations, equality, hashing and
 * cardinality are linear in the number of represented words. {@link #forEach(IntConsumer)} takes
 * {@code O(words + cardinality)} time and visits members in ascending order.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see DataflowAnalysis
 */
@Debug.Renderer(text = "toString()")
public final class DenseBits {

    /**
     * Golden-ratio increment used to distinguish and initialize membership words.
     */
    private static final long MIX_INCREMENT = 0x9E3779B97F4A7C15L;

    /**
     * First multiplication constant of the splitmix64 finalizer.
     */
    private static final long MIX_FIRST = 0xBF58476D1CE4E5B9L;

    /**
     * Second multiplication constant of the splitmix64 finalizer.
     */
    private static final long MIX_SECOND = 0x94D049BB133111EBL;

    /**
     * FNV-1a prime used to fold independently mixed words.
     */
    private static final long FOLD_PRIME = 0x100000001B3L;

    /**
     * Maximum number of members rendered before the textual form is elided.
     */
    private static final int STRING_MEMBER_LIMIT = 32;

    /**
     * Shared canonical value with no represented words.
     */
    @NotNull
    private static final DenseBits EMPTY = new DenseBits(new long[0]);

    /**
     * Canonical membership words, with no trailing zero word.
     */
    @NotNull
    private final long[] words;

    /**
     * Takes ownership of a canonical membership-word array.
     *
     * @param words the non-null words with no trailing zero word
     */
    private DenseBits(@NotNull final long[] words) {
        this.words = words;
    }

    /**
     * Returns the shared empty set.
     *
     * @return the canonical empty value
     */
    @NotNull
    @Contract(pure = true)
    public static DenseBits empty() {
        return EMPTY;
    }

    /**
     * Creates a set containing the supplied bit indices.
     *
     * <p>Input order and duplicates do not affect the result. No arguments produce {@link #empty()}.
     *
     * @param bits the non-negative bit indices to include
     * @return the canonical immutable membership value
     * @throws NullPointerException if {@code bits} is {@code null}
     * @throws IllegalArgumentException if an index is negative
     */
    @NotNull
    @Contract(pure = true)
    public static DenseBits of(final int @NotNull ... bits) {
        Objects.requireNonNull(bits, "bits");
        if (bits.length == 0) {
            return EMPTY;
        }
        int greatest = 0;
        for (final int bit : bits) {
            requireBit(bit);
            greatest = Math.max(greatest, bit);
        }
        final long[] words = new long[(greatest >>> 6) + 1];
        for (final int bit : bits) {
            words[bit >>> 6] |= 1L << bit;
        }
        return new DenseBits(words);
    }

    /**
     * Reports whether one bit belongs to the set.
     *
     * @param bit the non-negative bit index
     * @return {@code true} when the bit is present; {@code false} beyond the represented words
     * @throws IllegalArgumentException if {@code bit} is negative
     */
    @Contract(pure = true)
    public boolean get(@Range(from = 0, to = Integer.MAX_VALUE) final int bit) {
        requireBit(bit);
        final int word = bit >>> 6;
        return word < this.words.length && (this.words[word] & (1L << bit)) != 0L;
    }

    /**
     * Reports whether the set has no members.
     *
     * @return {@code true} only for the canonical empty representation
     */
    @Contract(pure = true)
    public boolean isEmpty() {
        return this.words.length == 0;
    }

    /**
     * Counts the represented members.
     *
     * @return the number of set bits
     */
    @Range(from = 0, to = Integer.MAX_VALUE)
    @Contract(pure = true)
    public int cardinality() {
        int count = 0;
        for (final long word : this.words) {
            count += Long.bitCount(word);
        }
        return count;
    }

    /**
     * Finds the first member at or after a starting index.
     *
     * @param from the non-negative inclusive starting index
     * @return the smallest set bit at least {@code from}, or {@code -1} when none exists
     * @throws IllegalArgumentException if {@code from} is negative
     */
    @Contract(pure = true)
    public int nextSetBit(@Range(from = 0, to = Integer.MAX_VALUE) final int from) {
        requireBit(from);
        int wordIndex = from >>> 6;
        if (wordIndex >= this.words.length) {
            return -1;
        }
        long word = this.words[wordIndex] & (-1L << from);
        while (true) {
            if (word != 0L) {
                return (wordIndex << 6) + Long.numberOfTrailingZeros(word);
            }
            wordIndex++;
            if (wordIndex >= this.words.length) {
                return -1;
            }
            word = this.words[wordIndex];
        }
    }

    /**
     * Returns membership with one bit included.
     *
     * @param bit the non-negative bit index to include
     * @return the receiver when already present, otherwise a new immutable value
     * @throws IllegalArgumentException if {@code bit} is negative
     */
    @NotNull
    @Contract(pure = true)
    public DenseBits with(@Range(from = 0, to = Integer.MAX_VALUE) final int bit) {
        requireBit(bit);
        final int wordIndex = bit >>> 6;
        if (wordIndex < this.words.length && (this.words[wordIndex] & (1L << bit)) != 0L) {
            return this;
        }
        final long[] result = Arrays.copyOf(this.words, Math.max(this.words.length, wordIndex + 1));
        result[wordIndex] |= 1L << bit;
        return new DenseBits(result);
    }

    /**
     * Returns membership with one bit excluded.
     *
     * @param bit the non-negative bit index to exclude
     * @return the receiver when absent, otherwise a canonical immutable value
     * @throws IllegalArgumentException if {@code bit} is negative
     */
    @NotNull
    @Contract(pure = true)
    public DenseBits without(@Range(from = 0, to = Integer.MAX_VALUE) final int bit) {
        requireBit(bit);
        final int wordIndex = bit >>> 6;
        if (wordIndex >= this.words.length || (this.words[wordIndex] & (1L << bit)) == 0L) {
            return this;
        }
        final long[] result = this.words.clone();
        result[wordIndex] &= ~(1L << bit);
        return fromPossiblyTrailingZeros(result);
    }

    /**
     * Returns all bits present in either operand.
     *
     * @param other the membership value to combine
     * @return the receiver, {@code other}, or a new union according to the subset rules
     * @throws NullPointerException if {@code other} is {@code null}
     */
    @NotNull
    @Contract(pure = true)
    public DenseBits union(@NotNull final DenseBits other) {
        Objects.requireNonNull(other, "other");
        if (other.words.length == 0) {
            return this;
        }
        if (this.words.length == 0) {
            return other;
        }
        final int overlap = Math.min(this.words.length, other.words.length);
        boolean otherIsSubset = other.words.length <= this.words.length;
        boolean thisIsSubset = this.words.length <= other.words.length;
        for (int index = 0; index < overlap; index++) {
            otherIsSubset &= (other.words[index] & ~this.words[index]) == 0L;
            thisIsSubset &= (this.words[index] & ~other.words[index]) == 0L;
        }
        if (otherIsSubset) {
            return this;
        }
        if (thisIsSubset) {
            return other;
        }
        final int length = Math.max(this.words.length, other.words.length);
        final long[] result = Arrays.copyOf(this.words, length);
        for (int index = 0; index < other.words.length; index++) {
            result[index] |= other.words[index];
        }
        return new DenseBits(result);
    }

    /**
     * Returns only bits present in both operands.
     *
     * @param other the membership value to intersect
     * @return the receiver when unchanged, otherwise a canonical immutable value
     * @throws NullPointerException if {@code other} is {@code null}
     */
    @NotNull
    @Contract(pure = true)
    public DenseBits intersection(@NotNull final DenseBits other) {
        Objects.requireNonNull(other, "other");
        final int length = Math.min(this.words.length, other.words.length);
        if (length == 0) {
            return EMPTY;
        }
        boolean unchanged = length == this.words.length;
        for (int index = 0; unchanged && index < length; index++) {
            unchanged = (this.words[index] & ~other.words[index]) == 0L;
        }
        if (unchanged) {
            return this;
        }
        final long[] result = new long[length];
        for (int index = 0; index < length; index++) {
            result[index] = this.words[index] & other.words[index];
        }
        return fromPossiblyTrailingZeros(result);
    }

    /**
     * Returns bits present in the receiver but absent from another value.
     *
     * @param other the membership value to subtract
     * @return the receiver when disjoint, otherwise a canonical immutable value
     * @throws NullPointerException if {@code other} is {@code null}
     */
    @NotNull
    @Contract(pure = true)
    public DenseBits minus(@NotNull final DenseBits other) {
        Objects.requireNonNull(other, "other");
        if (this.words.length == 0 || other.words.length == 0) {
            return this;
        }
        final int overlap = Math.min(this.words.length, other.words.length);
        boolean disjoint = true;
        for (int index = 0; disjoint && index < overlap; index++) {
            disjoint = (this.words[index] & other.words[index]) == 0L;
        }
        if (disjoint) {
            return this;
        }
        final long[] result = this.words.clone();
        for (int index = 0; index < overlap; index++) {
            result[index] &= ~other.words[index];
        }
        return fromPossiblyTrailingZeros(result);
    }

    /**
     * Invokes an action once for each member in ascending order.
     *
     * <p>The walk takes {@code O(words + cardinality)} time. An exception from the action propagates unchanged.
     *
     * @param action the action receiving each set bit
     * @throws NullPointerException if {@code action} is {@code null}
     */
    public void forEach(@NotNull final IntConsumer action) {
        Objects.requireNonNull(action, "action");
        for (int wordIndex = 0; wordIndex < this.words.length; wordIndex++) {
            long word = this.words[wordIndex];
            while (word != 0L) {
                final int offset = Long.numberOfTrailingZeros(word);
                action.accept((wordIndex << 6) + offset);
                word &= word - 1L;
            }
        }
    }

    /**
     * Compares membership structurally.
     *
     * @param object the candidate value
     * @return {@code true} when the candidate contains exactly the same bits
     */
    @Override
    @Contract(value = "null -> false", pure = true)
    public boolean equals(@Nullable final Object object) {
        return this == object
                || (object instanceof DenseBits other && Arrays.equals(this.words, other.words));
    }

    /**
     * Returns a well-distributed deterministic hash derived from every membership word.
     *
     * @return the structural membership hash
     */
    @Override
    @Contract(pure = true)
    public int hashCode() {
        long hash = MIX_INCREMENT ^ ((long) this.words.length << 32);
        for (final long word : this.words) {
            long mixed = word + MIX_INCREMENT;
            mixed = (mixed ^ (mixed >>> 30)) * MIX_FIRST;
            mixed = (mixed ^ (mixed >>> 27)) * MIX_SECOND;
            mixed ^= mixed >>> 31;
            hash = (hash ^ mixed) * FOLD_PRIME;
        }
        return (int) (hash ^ (hash >>> 32));
    }

    /**
     * Returns a bounded membership summary containing at most the first 32 members.
     *
     * @return the cardinality and ascending member prefix
     */
    @NotNull
    @Override
    @Contract(pure = true)
    public String toString() {
        final int cardinality = this.cardinality();
        final StringBuilder result = new StringBuilder(96);
        result.append("DenseBits[cardinality=").append(cardinality).append(", bits={");
        int emitted = 0;
        int bit = this.words.length == 0 ? -1 : this.nextSetBit(0);
        while (bit >= 0 && emitted < STRING_MEMBER_LIMIT) {
            if (emitted != 0) {
                result.append(", ");
            }
            result.append(bit);
            emitted++;
            bit = bit == Integer.MAX_VALUE ? -1 : this.nextSetBit(bit + 1);
        }
        if (cardinality > STRING_MEMBER_LIMIT) {
            result.append(", ... and ").append(cardinality - STRING_MEMBER_LIMIT).append(" more");
        }
        return result.append("}]").toString();
    }

    /**
     * Validates a public bit index.
     *
     * @param bit the candidate bit
     * @throws IllegalArgumentException if {@code bit} is negative
     */
    private static void requireBit(final int bit) {
        if (bit < 0) {
            throw new IllegalArgumentException("bit must not be negative: " + bit);
        }
    }

    /**
     * Restores canonical form after an operation may clear high words.
     *
     * @param words the owned result words
     * @return the shared empty value or a value with no trailing zero word
     */
    @NotNull
    private static DenseBits fromPossiblyTrailingZeros(@NotNull final long[] words) {
        int length = words.length;
        while (length > 0 && words[length - 1] == 0L) {
            length--;
        }
        if (length == 0) {
            return EMPTY;
        }
        return new DenseBits(length == words.length ? words : Arrays.copyOf(words, length));
    }
}
