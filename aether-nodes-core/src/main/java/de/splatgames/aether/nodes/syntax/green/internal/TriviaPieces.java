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

package de.splatgames.aether.nodes.syntax.green.internal;

import de.splatgames.aether.nodes.syntax.green.GreenTrivia;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Range;

import java.util.AbstractList;
import java.util.Arrays;
import java.util.List;
import java.util.Objects;
import java.util.RandomAccess;

/**
 * Stores an immutable trivia sequence with precomputed text length and interning hash.
 *
 * <p>The list contract uses value equality of {@link GreenTrivia} records, while {@link #matches(GreenTrivia[], int)}
 * deliberately uses piece identity for interner keys. Instances are immutable and thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@ApiStatus.Internal
public final class TriviaPieces extends AbstractList<GreenTrivia> implements RandomAccess {

    /**
     * Shares the only representation of an empty trivia sequence across factories and caches.
     */
    @NotNull
    public static final TriviaPieces EMPTY = new TriviaPieces(new GreenTrivia[0], 0, 0);

    /**
     * Retains the immutable sequence; the array is never exposed.
     */
    @NotNull
    private final GreenTrivia[] pieces;

    /**
     * Caches the sum of exact text lengths.
     */
    private final int textLength;

    /**
     * Caches the full deterministic list hash used for interning.
     */
    private final int hash;

    /**
     * Stores an owned array and its precomputed metadata.
     *
     * @param pieces the owned immutable piece array
     * @param textLength the checked total UTF-16 length
     * @param hash the deterministic interning hash
     */
    private TriviaPieces(@NotNull final GreenTrivia[] pieces, final int textLength, final int hash) {
        this.pieces = pieces;
        this.textLength = textLength;
        this.hash = hash;
    }

    /**
     * Copies and validates a caller-provided trivia list.
     *
     * @param pieces the trivia pieces in document order
     * @param name the parameter name used in null-element messages
     * @return the shared empty instance or a new immutable sequence
     * @throws NullPointerException if {@code pieces}, {@code name} or an element is {@code null}
     * @throws IllegalArgumentException if the summed text length exceeds {@link Integer#MAX_VALUE}
     */
    @NotNull
    @Contract(pure = true)
    public static TriviaPieces of(@NotNull final List<GreenTrivia> pieces, @NotNull final String name) {
        Objects.requireNonNull(pieces, "pieces");
        Objects.requireNonNull(name, "name");
        if (pieces.isEmpty()) {
            return EMPTY;
        }
        final GreenTrivia[] copy = new GreenTrivia[pieces.size()];
        int length = 0;
        for (int index = 0; index < copy.length; index++) {
            final GreenTrivia piece = Objects.requireNonNull(pieces.get(index), name + "[" + index + "]");
            copy[index] = piece;
            try {
                length = Math.addExact(length, piece.text().length());
            } catch (final ArithmeticException exception) {
                throw lengthOverflow(exception);
            }
        }
        return new TriviaPieces(copy, length, hashOf(copy, copy.length));
    }

    /**
     * Copies an already canonicalized prefix after the cache has validated every piece.
     *
     * @param canonical the canonical trivia scratch buffer
     * @param count the used prefix length
     * @return the shared empty instance or a new immutable sequence
     * @throws NullPointerException if {@code canonical} is {@code null}
     * @throws IndexOutOfBoundsException if {@code count} is outside the array bounds
     * @throws IllegalArgumentException if the summed text length exceeds {@link Integer#MAX_VALUE}
     */
    @NotNull
    @Contract(pure = true)
    public static TriviaPieces of(@NotNull final GreenTrivia[] canonical,
                                  @Range(from = 0, to = Integer.MAX_VALUE) final int count) {
        Objects.requireNonNull(canonical, "canonical");
        Objects.checkFromToIndex(0, count, canonical.length);
        if (count == 0) {
            return EMPTY;
        }
        final GreenTrivia[] copy = Arrays.copyOf(canonical, count);
        int length = 0;
        for (final GreenTrivia piece : copy) {
            try {
                length = Math.addExact(length, piece.text().length());
            } catch (final ArithmeticException exception) {
                throw lengthOverflow(exception);
            }
        }
        return new TriviaPieces(copy, length, hashOf(copy, count));
    }

    /**
     * Computes the interning hash of an already canonicalized prefix without allocating a list.
     *
     * @param canonical the canonical trivia scratch buffer
     * @param count the used prefix length
     * @return the deterministic full list hash
     * @throws NullPointerException if {@code canonical} is {@code null}
     * @throws IndexOutOfBoundsException if {@code count} is outside the array bounds
     */
    @Contract(pure = true)
    public static int hashOf(@NotNull final GreenTrivia[] canonical,
                             @Range(from = 0, to = Integer.MAX_VALUE) final int count) {
        Objects.requireNonNull(canonical, "canonical");
        Objects.checkFromToIndex(0, count, canonical.length);
        int result = count;
        for (int index = 0; index < count; index++) {
            result = GreenHash.mix(result, GreenHash.trivia(canonical[index]));
        }
        return result;
    }

    /**
     * Returns a trivia piece in document order.
     *
     * @param index the zero-based piece index
     * @return the stored trivia piece
     * @throws IndexOutOfBoundsException if {@code index} is outside {@code 0..size()-1}
     */
    @NotNull
    @Override
    public GreenTrivia get(final int index) {
        return this.pieces[Objects.checkIndex(index, this.pieces.length)];
    }

    /**
     * Returns the number of stored pieces.
     *
     * @return the piece count
     */
    @Override
    public int size() {
        return this.pieces.length;
    }

    /**
     * Returns the checked sum of piece text lengths.
     *
     * @return the UTF-16 code-unit count
     */
    @Contract(pure = true)
    public @Range(from = 0, to = Integer.MAX_VALUE) int textLength() {
        return this.textLength;
    }

    /**
     * Returns the deterministic full interning hash.
     *
     * @return the ordered structural hash
     */
    @Contract(pure = true)
    public int hash() {
        return this.hash;
    }

    /**
     * Tests whether the sequence consists of the same canonical piece identities in the same order.
     *
     * @param canonical the canonical trivia scratch buffer
     * @param count the used prefix length
     * @return {@code true} when count and every piece identity match
     * @throws NullPointerException if {@code canonical} is {@code null}
     * @throws IndexOutOfBoundsException if {@code count} is outside the array bounds
     */
    @Contract(pure = true)
    @SuppressWarnings("ReferenceEquality")
    public boolean matches(@NotNull final GreenTrivia[] canonical,
                           @Range(from = 0, to = Integer.MAX_VALUE) final int count) {
        Objects.requireNonNull(canonical, "canonical");
        Objects.checkFromToIndex(0, count, canonical.length);
        if (this.pieces.length != count) {
            return false;
        }
        for (int index = 0; index < count; index++) {
            if (this.pieces[index] != canonical[index]) {
                return false;
            }
        }
        return true;
    }

    /**
     * Compares trivia values by kind identity and exact text without relying on list implementation details.
     *
     * @param other the sequence to compare
     * @return {@code true} when piece values match in order
     * @throws NullPointerException if {@code other} is {@code null}
     */
    @Contract(pure = true)
    @SuppressWarnings("ReferenceEquality")
    public boolean isEquivalentTo(@NotNull final TriviaPieces other) {
        Objects.requireNonNull(other, "other");
        if (this == other) {
            return true;
        }
        if (this.pieces.length != other.pieces.length || this.hash != other.hash) {
            return false;
        }
        for (int index = 0; index < this.pieces.length; index++) {
            final GreenTrivia first = this.pieces[index];
            final GreenTrivia second = other.pieces[index];
            if (first.kind() != second.kind() || !first.text().equals(second.text())) {
                return false;
            }
        }
        return true;
    }

    /**
     * Appends every trivia text in document order without changing existing destination contents.
     *
     * @param out the destination builder
     * @throws NullPointerException if {@code out} is {@code null}
     */
    public void writeText(@NotNull final StringBuilder out) {
        Objects.requireNonNull(out, "out");
        for (final GreenTrivia piece : this.pieces) {
            out.append(piece.text());
        }
    }

    /**
     * Creates the stable public overflow exception while retaining the arithmetic cause.
     *
     * @param cause the checked-addition failure
     * @return the public contract exception
     */
    @NotNull
    private static IllegalArgumentException lengthOverflow(@NotNull final ArithmeticException cause) {
        return new IllegalArgumentException("green text length exceeds Integer.MAX_VALUE", cause);
    }
}
