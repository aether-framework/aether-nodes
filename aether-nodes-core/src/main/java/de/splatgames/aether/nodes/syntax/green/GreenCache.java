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

package de.splatgames.aether.nodes.syntax.green;

import de.splatgames.aether.nodes.kind.SyntaxKind;
import de.splatgames.aether.nodes.syntax.green.internal.GreenHash;
import de.splatgames.aether.nodes.syntax.green.internal.InternTable;
import de.splatgames.aether.nodes.syntax.green.internal.TriviaPieces;
import org.jetbrains.annotations.CheckReturnValue;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Range;

import java.util.Arrays;
import java.util.List;
import java.util.Objects;

/**
 * Interns green tokens, trivia and eligible small green nodes within one construction session.
 *
 * <p>Tokens, trivia pieces and trivia lists produced through a cache are canonicalized. A node is interned only when it
 * has at most three children and every child was itself produced as shareable by a cache; all other nodes are returned
 * as fresh values. Interning affects only reference identity, never text, lengths, flags or structural equivalence.
 *
 * <!-- @formatter:off -->
 * {@snippet lang=java id=greenShareSubtrees :
 * final GreenCache cache = GreenCache.create();
 * final GreenToken one = cache.token(NUMBER, "1", List.of(), List.of());
 * final GreenToken plus = cache.token(PLUS, "+", List.of(), List.of());
 * final GreenToken two = cache.token(NUMBER, "2", List.of(), List.of());
 * final GreenNode first = cache.node(BINARY, List.of(one, plus, two));
 * final GreenNode second = cache.node(BINARY, List.of(one, plus, two));
 * final GreenNode wideFirst = cache.node(LIST, List.of(one, plus, two, one));
 * final GreenNode wideSecond = cache.node(LIST, List.of(one, plus, two, one));
 * final List<Boolean> result = List.of(
 *         first == second, wideFirst == wideSecond, wideFirst.isEquivalentTo(wideSecond));
 * // [true, false, true]
 * return result;
 * }
 * <!-- @formatter:on -->
 *
 * <h2>Capacity</h2>
 * An unlimited cache grows until memory is exhausted. A bounded cache clears all four tables at the start of a
 * {@link #token(SyntaxKind, String, List, List)} or {@link #node(SyntaxKind, List)} call once the configured entry
 * count has been reached. A single call may add several entries and temporarily exceed the bound; the next call then
 * clears. Clearing changes sharing only.
 *
 * <h2>Thread confinement</h2>
 * Instances are mutable, unsynchronized and confined to one thread. Sharing one cache between threads is incorrect.
 * Green elements returned by a cache are immutable and may be shared freely.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see GreenBuilder#create(GreenCache)
 */
public final class GreenCache {

    /**
     * Sets the smallest accepted bounded-cache entry limit.
     */
    private static final int MIN_ENTRIES = 16;

    /**
     * Sets the largest accepted bounded-cache entry limit.
     */
    private static final int MAX_ENTRIES = 1 << 28;

    /**
     * Selects the greatest practical growable array length.
     */
    private static final int MAX_ARRAY_SIZE = Integer.MAX_VALUE - 8;

    /**
     * Interns individual trivia records by kind identity and text value.
     */
    @NotNull
    private final InternTable triviaTable;

    /**
     * Interns trivia lists by ordered canonical piece identities.
     */
    @NotNull
    private final InternTable triviaListTable;

    /**
     * Interns tokens by kind identity, text and trivia-list identities.
     */
    @NotNull
    private final InternTable tokenTable;

    /**
     * Interns eligible nodes by kind and ordered child identities.
     */
    @NotNull
    private final InternTable nodeTable;

    /**
     * Stores the global clearing threshold, with {@link Integer#MAX_VALUE} meaning unlimited.
     */
    private final int maxEntries;

    /**
     * Reuses temporary storage while canonicalizing incoming trivia lists.
     */
    @NotNull
    private GreenTrivia[] triviaScratch;

    /**
     * Creates an empty cache with the selected global threshold.
     *
     * @param maxEntries the threshold or {@link Integer#MAX_VALUE} for unlimited growth
     */
    private GreenCache(final int maxEntries) {
        this.triviaTable = InternTable.create();
        this.triviaListTable = InternTable.create();
        this.tokenTable = InternTable.create();
        this.nodeTable = InternTable.create();
        this.maxEntries = maxEntries;
        this.triviaScratch = new GreenTrivia[16];
    }

    /**
     * Creates an empty cache without an entry-count clearing threshold.
     *
     * @return a new thread-confined cache
     */
    @NotNull
    @Contract(value = "-> new", pure = true)
    public static GreenCache create() {
        return new GreenCache(Integer.MAX_VALUE);
    }

    /**
     * Creates an empty cache that clears all tables between calls after reaching a global entry limit.
     *
     * @param max the inclusive clearing threshold from 16 through 268435456
     * @return a new bounded thread-confined cache
     * @throws IllegalArgumentException if {@code max} is outside 16 through 268435456
     */
    @NotNull
    @Contract(value = "_ -> new", pure = true)
    public static GreenCache withMaxEntries(@Range(from = MIN_ENTRIES, to = MAX_ENTRIES) final int max) {
        if (max < MIN_ENTRIES || max > MAX_ENTRIES) {
            throw new IllegalArgumentException(
                    "max must be between 16 and 268435456, got " + max);
        }
        return new GreenCache(max);
    }

    /**
     * Returns the canonical token for a complete value key, canonicalizing trivia first.
     *
     * <p>The operation is linear in the number of supplied trivia pieces plus expected constant-time table probes.
     *
     * @param kind the non-trivia token kind
     * @param text exact token text, which may be empty
     * @param leading leading trivia in document order
     * @param trailing trailing trivia in document order
     * @return a shareable token, possibly returned by an earlier equivalent call
     * @throws NullPointerException if an argument or trivia element is {@code null}
     * @throws IllegalArgumentException if {@code kind} is not a non-trivia token or the total text length overflows
     */
    @NotNull
    @CheckReturnValue
    public GreenToken token(@NotNull final SyntaxKind kind, @NotNull final String text,
                            @NotNull final List<GreenTrivia> leading,
                            @NotNull final List<GreenTrivia> trailing) {
        this.clearIfFull();
        GreenToken.validateInputs(kind, text, leading, trailing);
        final TriviaPieces canonicalLeading = this.canonicalTrivia(leading);
        final TriviaPieces canonicalTrailing = this.canonicalTrivia(trailing);
        final int hash = storedHash(GreenElements.tokenHash(kind, text, canonicalLeading, canonicalTrailing));
        int slot = this.tokenTable.slotFor(hash);
        Object entry = this.tokenTable.entryAt(slot);
        while (entry != null) {
            if (this.tokenTable.hashAt(slot) == hash) {
                final GreenToken token = (GreenToken) entry;
                if (token.matches(kind, text, canonicalLeading, canonicalTrailing)) {
                    return token;
                }
            }
            slot = this.tokenTable.next(slot);
            entry = this.tokenTable.entryAt(slot);
        }
        final GreenToken token = new GreenToken(kind, text, canonicalLeading, canonicalTrailing, true);
        this.tokenTable.insert(slot, hash, token);
        return token;
    }

    /**
     * Returns an interned eligible node or a fresh non-shareable node for an ineligible shape.
     *
     * <p>The operation is linear in child count for validation and metadata folds. Nodes above arity three and nodes
     * containing any non-shareable child are never interned.
     *
     * @param kind the node kind
     * @param children children in document order
     * @return an immutable node with the supplied value
     * @throws NullPointerException if {@code kind}, {@code children} or an element is {@code null}
     * @throws IllegalArgumentException if {@code kind} is not a node or the full text length overflows
     */
    @NotNull
    @CheckReturnValue
    public GreenNode node(@NotNull final SyntaxKind kind,
                          @NotNull final List<? extends GreenElement> children) {
        this.clearIfFull();
        Objects.requireNonNull(kind, "kind");
        Objects.requireNonNull(children, "children");
        GreenNode.requireNodeKind(kind);
        final GreenElement[] copy = GreenNode.copyChildren(children, "children");
        validateTextLength(copy, 0, copy.length);
        return this.internNode(kind, copy, 0, copy.length);
    }

    /**
     * Returns the total number of entries currently retained across all four intern tables.
     *
     * @return the current global entry count
     */
    @Contract(pure = true)
    public @Range(from = 0, to = Integer.MAX_VALUE) int entryCount() {
        final int triviaCount = Math.addExact(this.triviaTable.size(), this.triviaListTable.size());
        final int elementCount = Math.addExact(this.tokenTable.size(), this.nodeTable.size());
        return Math.addExact(triviaCount, elementCount);
    }

    /**
     * Returns the current entry count and configured threshold without traversing entries.
     *
     * @return a single-line cache summary
     */
    @NotNull
    @Override
    public String toString() {
        final String maximum = this.maxEntries == Integer.MAX_VALUE
                ? "unlimited" : Integer.toString(this.maxEntries);
        return "GreenCache entries=" + this.entryCount() + " max=" + maximum;
    }

    /**
     * Probes a builder child-buffer slice without allocating a temporary list and copies only on a miss.
     *
     * @param kind the node kind
     * @param buffer the builder child buffer
     * @param from the inclusive first child
     * @param to the exclusive last child
     * @return an interned eligible node or a fresh non-shareable node
     * @throws NullPointerException if {@code kind}, {@code buffer} or a slice element is {@code null}
     * @throws IndexOutOfBoundsException if the slice is invalid
     * @throws IllegalArgumentException if {@code kind} is not a node or the full text length overflows
     */
    @NotNull
    GreenNode node(@NotNull final SyntaxKind kind, @NotNull final GreenElement[] buffer,
                   final int from, final int to) {
        this.clearIfFull();
        Objects.requireNonNull(kind, "kind");
        Objects.requireNonNull(buffer, "buffer");
        GreenNode.requireNodeKind(kind);
        Objects.checkFromToIndex(from, to, buffer.length);
        for (int index = from; index < to; index++) {
            Objects.requireNonNull(buffer[index], "children[" + (index - from) + "]");
        }
        validateTextLength(buffer, from, to);
        return this.internNode(kind, buffer, from, to);
    }

    /**
     * Canonicalizes every piece and then the ordered identity list.
     *
     * @param trivia validated incoming trivia
     * @return canonical immutable trivia storage
     */
    @NotNull
    private TriviaPieces canonicalTrivia(@NotNull final List<GreenTrivia> trivia) {
        final int count = trivia.size();
        if (count == 0) {
            return TriviaPieces.EMPTY;
        }
        this.ensureScratchCapacity(count);
        try {
            for (int index = 0; index < count; index++) {
                this.triviaScratch[index] = this.internTrivia(trivia.get(index));
            }
            final int hash = TriviaPieces.hashOf(this.triviaScratch, count);
            int slot = this.triviaListTable.slotFor(hash);
            Object entry = this.triviaListTable.entryAt(slot);
            while (entry != null) {
                if (this.triviaListTable.hashAt(slot) == hash) {
                    final TriviaPieces pieces = (TriviaPieces) entry;
                    if (pieces.matches(this.triviaScratch, count)) {
                        return pieces;
                    }
                }
                slot = this.triviaListTable.next(slot);
                entry = this.triviaListTable.entryAt(slot);
            }
            final TriviaPieces pieces = TriviaPieces.of(this.triviaScratch, count);
            this.triviaListTable.insert(slot, hash, pieces);
            return pieces;
        } finally {
            Arrays.fill(this.triviaScratch, 0, count, null);
        }
    }

    /**
     * Canonicalizes one immutable trivia record by kind identity and text value.
     *
     * @param piece the validated incoming piece
     * @return the retained or incoming canonical identity
     */
    @NotNull
    private GreenTrivia internTrivia(@NotNull final GreenTrivia piece) {
        final int hash = GreenHash.trivia(piece);
        int slot = this.triviaTable.slotFor(hash);
        Object entry = this.triviaTable.entryAt(slot);
        while (entry != null) {
            if (this.triviaTable.hashAt(slot) == hash) {
                final GreenTrivia existing = (GreenTrivia) entry;
                if (existing.kind() == piece.kind() && existing.text().equals(piece.text())) {
                    return existing;
                }
            }
            slot = this.triviaTable.next(slot);
            entry = this.triviaTable.entryAt(slot);
        }
        this.triviaTable.insert(slot, hash, piece);
        return piece;
    }

    /**
     * Applies the arity/shareability rule and probes a complete node identity key.
     *
     * @param kind the validated node kind
     * @param children the validated child buffer
     * @param from the inclusive first child
     * @param to the exclusive last child
     * @return an interned eligible node or fresh non-shareable node
     */
    @NotNull
    private GreenNode internNode(@NotNull final SyntaxKind kind, @NotNull final GreenElement[] children,
                                 final int from, final int to) {
        final int count = to - from;
        boolean shareable = count <= 3;
        for (int index = from; shareable && index < to; index++) {
            shareable = GreenElements.isShareable(children[index]);
        }
        if (!shareable) {
            return new GreenNode(kind, GreenNode.copyChildren(children, from, to), false);
        }
        final int hash = storedHash(GreenElements.nodeHash(kind, children, from, to));
        int slot = this.nodeTable.slotFor(hash);
        Object entry = this.nodeTable.entryAt(slot);
        while (entry != null) {
            if (this.nodeTable.hashAt(slot) == hash) {
                final GreenNode node = (GreenNode) entry;
                if (node.matches(kind, children, from, to)) {
                    return node;
                }
            }
            slot = this.nodeTable.next(slot);
            entry = this.nodeTable.entryAt(slot);
        }
        final GreenNode node = new GreenNode(kind, GreenNode.copyChildren(children, from, to), true);
        this.nodeTable.insert(slot, hash, node);
        return node;
    }

    /**
     * Clears all tables before a call when a bounded cache has reached its threshold.
     */
    private void clearIfFull() {
        if (this.maxEntries != Integer.MAX_VALUE && this.entryCount() >= this.maxEntries) {
            this.triviaTable.clear();
            this.triviaListTable.clear();
            this.tokenTable.clear();
            this.nodeTable.clear();
        }
    }

    /**
     * Grows the reusable trivia buffer by doubling without integer overflow.
     *
     * @param required the required prefix capacity
     * @throws IllegalStateException if the scratch buffer cannot grow far enough
     */
    private void ensureScratchCapacity(final int required) {
        if (required <= this.triviaScratch.length) {
            return;
        }
        int capacity = this.triviaScratch.length;
        while (capacity < required) {
            if (capacity >= MAX_ARRAY_SIZE / 2) {
                capacity = MAX_ARRAY_SIZE;
                break;
            }
            capacity *= 2;
        }
        if (capacity < required) {
            throw new IllegalStateException("green cache trivia capacity exhausted");
        }
        this.triviaScratch = Arrays.copyOf(this.triviaScratch, capacity);
    }

    /**
     * Checks the sum of a validated child slice before any interner probe or insertion.
     *
     * @param children the child buffer
     * @param from the inclusive first child
     * @param to the exclusive last child
     * @throws IllegalArgumentException if the sum exceeds {@link Integer#MAX_VALUE}
     */
    private static void validateTextLength(@NotNull final GreenElement[] children, final int from, final int to) {
        int length = 0;
        for (int index = from; index < to; index++) {
            try {
                length = Math.addExact(length, children[index].textLength());
            } catch (final ArithmeticException exception) {
                throw new IllegalArgumentException("green text length exceeds Integer.MAX_VALUE", exception);
            }
        }
    }

    /**
     * Normalizes a full structural hash to the same 24 bits stored in an element.
     *
     * @param fullHash the full deterministic fold
     * @return the stored non-negative probe hash
     */
    @Contract(pure = true)
    private static int storedHash(final int fullHash) {
        return GreenHash.hashOf(GreenHash.pack(fullHash, 0));
    }
}
