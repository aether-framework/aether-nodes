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

import de.splatgames.aether.nodes.control.CancelledException;
import de.splatgames.aether.nodes.kind.SyntaxKind;
import de.splatgames.aether.nodes.lex.TokenBuffer;
import de.splatgames.aether.nodes.syntax.TriviaRun;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.Arrays;
import java.util.Objects;

/**
 * Reuses scratch arrays for one live token-buffer trivia run at a time.
 *
 * <p>The policy-facing methods guard the run's narrow lifetime. Package-private inspection methods carry the same guard
 * so validation and splitting happen before invalidation without exposing scratch storage.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class BufferTriviaRun implements TriviaRun {

    /**
     * Piece kinds retained in raw-token order.
     */
    @NotNull
    private SyntaxKind[] kinds = new SyntaxKind[8];

    /**
     * Exact piece texts retained parallel to {@link #kinds}.
     */
    @NotNull
    private String[] texts = new String[8];

    /**
     * Number of live entries in the scratch arrays.
     */
    private int count;

    /**
     * Positive sum of live piece lengths in UTF-16 code units.
     */
    private int length;

    /**
     * Parser-recorded kind immediately before the run.
     */
    @Nullable
    private SyntaxKind previous;

    /**
     * Raw significant kind immediately after the run.
     */
    @Nullable
    private SyntaxKind next;

    /**
     * Lazily concatenated run text, or {@code null} until requested.
     */
    @Nullable
    private String joined;

    /**
     * Whether policy and sink inspection are currently legal.
     */
    private boolean live;

    /**
     * Creates empty reusable scratch storage.
     */
    BufferTriviaRun() {
    }

    /**
     * Fills the scratch arrays from one non-empty raw-token interval and activates the view.
     *
     * @param tokens the source token buffer
     * @param from the inclusive first trivia index
     * @param to the exclusive following significant index
     * @param previous the parser-recorded preceding token kind
     * @param next the raw following token kind
     * @param step the sink step recorded for each raw-token read
     * @throws NullPointerException if a reference argument is {@code null}
     * @throws IllegalStateException if the interval is empty or the view is already live
     * @throws CancelledException if sink cancellation is requested while the interval is copied
     */
    void reset(@NotNull final TokenBuffer tokens, final int from, final int to,
               @NotNull final SyntaxKind previous, @NotNull final SyntaxKind next,
               @NotNull final Runnable step) {
        Objects.requireNonNull(tokens, "tokens");
        Objects.requireNonNull(previous, "previous");
        Objects.requireNonNull(next, "next");
        Objects.requireNonNull(step, "step");
        if (this.live) {
            throw new IllegalStateException("trivia run is already live");
        }
        if (from >= to) {
            throw new IllegalStateException("a trivia run must contain at least one raw token");
        }
        final int required = to - from;
        this.ensureCapacity(required);
        if (required < this.count) {
            Arrays.fill(this.kinds, required, this.count, null);
            Arrays.fill(this.texts, required, this.count, null);
        }
        int total = 0;
        for (int index = 0; index < required; index++) {
            final int raw = from + index;
            final String text = tokens.text(raw);
            this.kinds[index] = tokens.kind(raw);
            this.texts[index] = text;
            total = Math.addExact(total, text.length());
            step.run();
        }
        this.count = required;
        this.length = total;
        this.previous = previous;
        this.next = next;
        this.joined = null;
        this.live = true;
    }

    /**
     * Ends the policy-facing lifetime and releases a concatenated copy.
     */
    void invalidate() {
        this.live = false;
        this.joined = null;
        this.previous = null;
        this.next = null;
    }

    /**
     * Returns the positive number of raw trivia pieces.
     *
     * @return the active piece count
     * @throws IllegalStateException if the run is not live
     */
    @Override
    public int pieceCount() {
        this.requireLive();
        return this.count;
    }

    /**
     * Returns the kind at one active piece index.
     *
     * @param piece the zero-based piece index
     * @return the corresponding trivia kind
     * @throws IndexOutOfBoundsException if {@code piece} is outside the active interval
     * @throws IllegalStateException if the run is not live
     */
    @NotNull
    @Override
    public SyntaxKind kind(final int piece) {
        this.requireLive();
        Objects.checkIndex(piece, this.count);
        return this.kinds[piece];
    }

    /**
     * Returns exact text at one active piece index.
     *
     * @param piece the zero-based piece index
     * @return the corresponding immutable string
     * @throws IndexOutOfBoundsException if {@code piece} is outside the active interval
     * @throws IllegalStateException if the run is not live
     */
    @NotNull
    @Override
    public CharSequence text(final int piece) {
        this.requireLive();
        Objects.checkIndex(piece, this.count);
        return this.texts[piece];
    }

    /**
     * Returns the active run's complete UTF-16 length.
     *
     * @return the positive length
     * @throws IllegalStateException if the run is not live
     */
    @Override
    public int length() {
        this.requireLive();
        return this.length;
    }

    /**
     * Materializes and caches all active piece text in order.
     *
     * @return the complete run text
     * @throws IllegalStateException if the run is not live
     */
    @NotNull
    @Override
    public CharSequence text() {
        this.requireLive();
        if (this.joined == null) {
            if (this.count == 1) {
                this.joined = this.texts[0];
            } else {
                final StringBuilder result = new StringBuilder(this.length);
                for (int index = 0; index < this.count; index++) {
                    result.append(this.texts[index]);
                }
                this.joined = result.toString();
            }
        }
        return this.joined;
    }

    /**
     * Returns the parser-recorded preceding token kind.
     *
     * @return the kind supplied by the preceding token event
     * @throws IllegalStateException if the run is not live
     */
    @NotNull
    @Override
    public SyntaxKind previousTokenKind() {
        this.requireLive();
        return Objects.requireNonNull(this.previous);
    }

    /**
     * Returns the raw following significant token kind.
     *
     * @return the next raw kind
     * @throws IllegalStateException if the run is not live
     */
    @NotNull
    @Override
    public SyntaxKind nextTokenKind() {
        this.requireLive();
        return Objects.requireNonNull(this.next);
    }

    /**
     * Returns one UTF-16 unit from the concatenated active run without allocating it.
     *
     * @param index the zero-based run offset
     * @return the selected UTF-16 unit
     * @throws IndexOutOfBoundsException if {@code index} is outside {@code [0, length())}
     * @throws IllegalStateException if the run is not live
     */
    char charAt(final int index) {
        this.requireLive();
        Objects.checkIndex(index, this.length);
        int remaining = index;
        for (int piece = 0; piece < this.count; piece++) {
            final String text = this.texts[piece];
            if (remaining < text.length()) {
                return text.charAt(remaining);
            }
            remaining -= text.length();
        }
        throw new AssertionError("validated trivia offset was not found");
    }

    /**
     * Reports whether an offset lies between two raw trivia pieces.
     *
     * @param offset the split offset from the run start
     * @return {@code true} for an interior or endpoint piece boundary
     * @throws IllegalStateException if the run is not live
     */
    boolean isPieceBoundary(final int offset) {
        this.requireLive();
        int boundary = 0;
        if (offset == 0) {
            return true;
        }
        for (int piece = 0; piece < this.count; piece++) {
            boundary += this.texts[piece].length();
            if (offset == boundary) {
                return true;
            }
        }
        return false;
    }

    /**
     * Grows parallel scratch arrays without discarding active entries.
     *
     * @param required the minimum array length
     */
    private void ensureCapacity(final int required) {
        if (required <= this.kinds.length) {
            return;
        }
        final int grown = Math.max(required, this.kinds.length * 2);
        this.kinds = Arrays.copyOf(this.kinds, grown);
        this.texts = Arrays.copyOf(this.texts, grown);
    }

    /**
     * Rejects access outside the receiving policy call and sink validation.
     *
     * @throws IllegalStateException if the run is not live
     */
    private void requireLive() {
        if (!this.live) {
            throw new IllegalStateException("trivia run is valid only during TriviaPolicy.trailingLength");
        }
    }
}
