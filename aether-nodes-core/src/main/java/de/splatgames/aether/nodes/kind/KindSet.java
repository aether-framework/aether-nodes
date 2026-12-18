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

package de.splatgames.aether.nodes.kind;

import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.Debug;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Range;
import org.jetbrains.annotations.Unmodifiable;

import java.util.Arrays;
import java.util.Collection;
import java.util.Iterator;
import java.util.List;
import java.util.Objects;

/**
 * Represents an immutable set of kinds bound to one {@link KindRegistry}.
 *
 * <h2>Usage</h2>
 * Factories infer the registry from a member, while {@link #empty(KindRegistry)} creates an explicitly bound empty set.
 * Union and copy operations require the same registry identity. A kind registered after a set is created is not a
 * member until a new set is returned by {@link #with(SyntaxKind)} or {@link #union(KindSet)}.
 *
 * <!-- @formatter:off -->
 * {@snippet lang=java id=kindSet :
 * final KindSet operators = CalcKind.KINDS.setOf(CalcKind.PLUS, CalcKind.MINUS, CalcKind.STAR);
 * final boolean containsStar = operators.contains(CalcKind.KINDS.kind(CalcKind.STAR));
 * // true
 * return containsStar;
 * }
 * <!-- @formatter:on -->
 *
 * <h2>Identity and ordering</h2>
 * Equality compares registry identity and membership. The hash excludes registry identity so identical registration
 * sequences remain deterministic across isolated registries; unequal cross-registry sets may share a hash. Lists and
 * summaries use ascending kind id order.
 *
 * <h2>Performance and thread safety</h2>
 * Membership uses a compact bitset and is constant time. {@link #containsId(int)} omits a registry check for hot paths
 * and returns {@code false} for negative or out-of-range ids. Instances are immutable and thread-safe. Updates always
 * return a new object, including updates that leave membership unchanged.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see SyntaxKind
 * @see KindRegistry
 */
@Debug.Renderer(text = "toString()")
public final class KindSet {

    /**
     * Limits rendered member names before a bounded omission marker is appended.
     */
    private static final int SUMMARY_LIMIT = 32;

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
     * Retains the registry whose dense ids index the bitset.
     */
    @NotNull
    private final KindRegistry registry;

    /**
     * Stores bits in ascending groups of 64 ids with every trailing zero word removed.
     */
    @NotNull
    private final long[] words;

    /**
     * Takes ownership of internal bitset storage and canonicalizes its length.
     *
     * @param registry the registry whose ids index {@code words}
     * @param words the exclusively owned words to trim and retain
     */
    KindSet(@NotNull final KindRegistry registry, @NotNull final long[] words) {
        this.registry = registry;
        this.words = trim(words);
    }

    /**
     * Creates an empty set bound to a known registry.
     *
     * @param registry the registry accepted by membership-changing operations
     * @return a new empty set bound to {@code registry}
     * @throws NullPointerException if {@code registry} is {@code null}
     */
    @NotNull
    @Contract(value = "_ -> new", pure = true)
    public static KindSet empty(@NotNull final KindRegistry registry) {
        Objects.requireNonNull(registry, "registry");
        return new KindSet(registry, new long[0]);
    }

    /**
     * Creates a set from one or more kinds of the same registry.
     *
     * <p>Duplicate arguments are accepted and contribute one member.
     *
     * @param first the first kind, which establishes the registry
     * @param rest additional kinds from the same registry
     * @return a new set containing every supplied kind
     * @throws NullPointerException if {@code first}, {@code rest} or an element of {@code rest} is {@code null}
     * @throws IllegalArgumentException if a supplied kind belongs to another registry
     */
    @NotNull
    @Contract(value = "_, _ -> new", pure = true)
    public static KindSet of(@NotNull final SyntaxKind first, @NotNull final SyntaxKind... rest) {
        Objects.requireNonNull(first, "first");
        Objects.requireNonNull(rest, "rest");
        final KindRegistry registry = first.registry();
        long[] words = new long[(first.id() >>> 6) + 1];
        words[first.id() >>> 6] |= 1L << first.id();
        for (final SyntaxKind candidate : rest) {
            final SyntaxKind kind = Objects.requireNonNull(candidate, "rest");
            requireRegistry(registry, kind);
            final int wordIndex = kind.id() >>> 6;
            if (wordIndex >= words.length) {
                words = Arrays.copyOf(words, wordIndex + 1);
            }
            words[wordIndex] |= 1L << kind.id();
        }
        return new KindSet(registry, words);
    }

    /**
     * Copies a non-empty collection into an immutable registry-bound set.
     *
     * <p>The collection is traversed once. Its first iteration element establishes the registry, and duplicate elements
     * are accepted.
     *
     * @param kinds the non-empty collection of kinds from one registry
     * @return a new set containing every iteration element
     * @throws NullPointerException if {@code kinds} or an iteration element is {@code null}
     * @throws IllegalArgumentException if {@code kinds} is empty or contains kinds from different registries
     */
    @NotNull
    @Contract(value = "_ -> new", pure = true)
    public static KindSet copyOf(@NotNull final Collection<SyntaxKind> kinds) {
        Objects.requireNonNull(kinds, "kinds");
        final Iterator<SyntaxKind> iterator = kinds.iterator();
        if (!iterator.hasNext()) {
            throw new IllegalArgumentException(
                    "cannot infer the registry of an empty collection; use KindSet.empty(registry)");
        }
        final SyntaxKind first = Objects.requireNonNull(iterator.next(), "kinds");
        final KindRegistry registry = first.registry();
        long[] words = new long[(first.id() >>> 6) + 1];
        words[first.id() >>> 6] |= 1L << first.id();
        while (iterator.hasNext()) {
            final SyntaxKind kind = Objects.requireNonNull(iterator.next(), "kinds");
            requireRegistry(registry, kind);
            final int wordIndex = kind.id() >>> 6;
            if (wordIndex >= words.length) {
                words = Arrays.copyOf(words, wordIndex + 1);
            }
            words[wordIndex] |= 1L << kind.id();
        }
        return new KindSet(registry, words);
    }

    /**
     * Returns the registry that gives meaning to the membership bits.
     *
     * @return the bound registry
     */
    @NotNull
    @Contract(pure = true)
    public KindRegistry registry() {
        return this.registry;
    }

    /**
     * Reports whether a kind from the bound registry is a member.
     *
     * @param kind the kind whose registry and id are tested
     * @return {@code true} when the kind's id bit is set
     * @throws NullPointerException if {@code kind} is {@code null}
     * @throws IllegalArgumentException if {@code kind} belongs to another registry
     */
    @Contract(pure = true)
    public boolean contains(@NotNull final SyntaxKind kind) {
        Objects.requireNonNull(kind, "kind");
        requireRegistry(this.registry, kind);
        return containsId(kind.id());
    }

    /**
     * Reports membership by registry-local id without checking a registry.
     *
     * <p>Negative ids and ids beyond the represented words return {@code false}; the method never throws.
     *
     * @param id the registry-local id to test
     * @return {@code true} when the corresponding bit is set
     */
    @Contract(pure = true)
    public boolean containsId(final int id) {
        if (id < 0) {
            return false;
        }
        final int wordIndex = id >>> 6;
        return wordIndex < this.words.length && (this.words[wordIndex] & 1L << id) != 0;
    }

    /**
     * Returns the union with another set from the same registry.
     *
     * @param other the set whose members are added
     * @return a new set containing members of both operands
     * @throws NullPointerException if {@code other} is {@code null}
     * @throws IllegalArgumentException if the sets belong to different registries
     */
    @NotNull
    @Contract(value = "_ -> new", pure = true)
    public KindSet union(@NotNull final KindSet other) {
        Objects.requireNonNull(other, "other");
        if (this.registry != other.registry) {
            throw new IllegalArgumentException("kind sets belong to different registries");
        }
        final long[] result = new long[Math.max(this.words.length, other.words.length)];
        for (int index = 0; index < result.length; index++) {
            final long left = index < this.words.length ? this.words[index] : 0L;
            final long right = index < other.words.length ? other.words[index] : 0L;
            result[index] = left | right;
        }
        return new KindSet(this.registry, result);
    }

    /**
     * Returns a copy containing one additional kind.
     *
     * @param kind the kind to include
     * @return a new set with {@code kind}'s bit set, even when it was already set
     * @throws NullPointerException if {@code kind} is {@code null}
     * @throws IllegalArgumentException if {@code kind} belongs to another registry
     */
    @NotNull
    @Contract(value = "_ -> new", pure = true)
    public KindSet with(@NotNull final SyntaxKind kind) {
        Objects.requireNonNull(kind, "kind");
        requireRegistry(this.registry, kind);
        final int wordIndex = kind.id() >>> 6;
        final long[] result = Arrays.copyOf(this.words, Math.max(this.words.length, wordIndex + 1));
        result[wordIndex] |= 1L << kind.id();
        return new KindSet(this.registry, result);
    }

    /**
     * Returns a copy without one kind.
     *
     * @param kind the kind to exclude
     * @return a new set with {@code kind}'s bit cleared, even when it was already clear
     * @throws NullPointerException if {@code kind} is {@code null}
     * @throws IllegalArgumentException if {@code kind} belongs to another registry
     */
    @NotNull
    @Contract(value = "_ -> new", pure = true)
    public KindSet without(@NotNull final SyntaxKind kind) {
        Objects.requireNonNull(kind, "kind");
        requireRegistry(this.registry, kind);
        final long[] result = this.words.clone();
        final int wordIndex = kind.id() >>> 6;
        if (wordIndex < result.length) {
            result[wordIndex] &= ~(1L << kind.id());
        }
        return new KindSet(this.registry, result);
    }

    /**
     * Reports whether no kind is a member.
     *
     * @return {@code true} when the canonical word array is empty
     */
    @Contract(pure = true)
    public boolean isEmpty() {
        return this.words.length == 0;
    }

    /**
     * Counts set bits across the canonical word array.
     *
     * @return the number of members from {@code 0} through {@value KindRegistry#MAX_KINDS}
     */
    @Contract(pure = true)
    public @Range(from = 0, to = 65_535) int size() {
        int result = 0;
        for (final long word : this.words) {
            result += Long.bitCount(word);
        }
        return result;
    }

    /**
     * Returns an immutable member snapshot in ascending id order.
     *
     * @return a new immutable list of member kinds
     */
    @NotNull
    @Contract(value = "-> new", pure = true)
    public @Unmodifiable List<SyntaxKind> toList() {
        final SyntaxKind[] result = new SyntaxKind[size()];
        int resultIndex = 0;
        for (int wordIndex = 0; wordIndex < this.words.length; wordIndex++) {
            long remaining = this.words[wordIndex];
            while (remaining != 0) {
                final int bit = Long.numberOfTrailingZeros(remaining);
                result[resultIndex++] = this.registry.kind((wordIndex << 6) + bit);
                remaining &= remaining - 1;
            }
        }
        return List.of(result);
    }

    /**
     * Compares registry identity and canonical membership bits.
     *
     * @param other the value to compare
     * @return {@code true} for a set from the same registry with identical members
     */
    @Override
    @Contract(value = "null -> false", pure = true)
    public boolean equals(@Nullable final Object other) {
        if (this == other) {
            return true;
        }
        return other instanceof final KindSet that
                && this.registry == that.registry
                && Arrays.equals(this.words, that.words);
    }

    /**
     * Returns the structural hash of canonical membership bits.
     *
     * <p>Registry identity is deliberately excluded; equality still requires it.
     *
     * <p>Each word is mixed on its own before it is folded in, rather than being hashed by its own {@code long}
     * hash. That hash exclusive-ors a word's upper half onto its lower one, so a kind whose id is {@code i} and a
     * kind whose id is {@code i + 32} would land on the same value within one word, halving the distinct hashes
     * available to a registry of more than 32 kinds.
     *
     * @return the deterministic well-distributed hash of membership words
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
     * Returns a bounded ascending-id summary of declared names.
     *
     * <p>At most 32 names are included. Larger sets append the number of omitted members.
     *
     * @return a summary such as {@code {PLUS, STAR}} or {@code {}}
     */
    @NotNull
    @Override
    @Contract(pure = true)
    public String toString() {
        if (this.words.length == 0) {
            return "{}";
        }
        final int total = size();
        final StringBuilder result = new StringBuilder("{");
        int rendered = 0;
        for (int wordIndex = 0; wordIndex < this.words.length && rendered < SUMMARY_LIMIT; wordIndex++) {
            long remaining = this.words[wordIndex];
            while (remaining != 0 && rendered < SUMMARY_LIMIT) {
                final int bit = Long.numberOfTrailingZeros(remaining);
                if (rendered != 0) {
                    result.append(", ");
                }
                result.append(this.registry.kind((wordIndex << 6) + bit).name());
                rendered++;
                remaining &= remaining - 1;
            }
        }
        if (total > SUMMARY_LIMIT) {
            result.append(", ... and ").append(total - SUMMARY_LIMIT).append(" more");
        }
        return result.append('}').toString();
    }

    /**
     * Exposes canonical immutable storage to package peers that build indexed snapshots.
     *
     * <p>The returned array must never be mutated.
     *
     * @return the internally retained canonical words
     */
    @NotNull
    @Contract(pure = true)
    long[] words() {
        return this.words;
    }

    /**
     * Rejects a kind whose dense id belongs to another registry.
     *
     * @param registry the required registry identity
     * @param kind the kind to validate
     * @throws IllegalArgumentException if registry identities differ
     */
    private static void requireRegistry(@NotNull final KindRegistry registry, @NotNull final SyntaxKind kind) {
        if (kind.registry() != registry) {
            throw new IllegalArgumentException(
                    "kind " + kind.qualifiedName() + " belongs to a different registry");
        }
    }

    /**
     * Removes every trailing zero word while retaining ownership of exact-length storage.
     *
     * @param words the exclusively owned storage to canonicalize
     * @return {@code words} when already canonical, otherwise an exact-length copy
     */
    @NotNull
    private static long[] trim(@NotNull final long[] words) {
        int length = words.length;
        while (length > 0 && words[length - 1] == 0L) {
            length--;
        }
        return length == words.length ? words : Arrays.copyOf(words, length);
    }
}
