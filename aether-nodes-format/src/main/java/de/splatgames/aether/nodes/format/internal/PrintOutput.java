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

package de.splatgames.aether.nodes.format.internal;

import de.splatgames.aether.nodes.format.DocPrintListener;
import de.splatgames.aether.nodes.format.PrintPosition;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.util.ArrayList;
import java.util.Objects;

/**
 * Commits printer output while deferring generated whitespace until its fate is known.
 *
 * <p>Indentation and flat spaces are discarded before another line break and retained before non-empty text or at the
 * end of output. Deferred listener enters move past only the whitespace pending when they arrived, or back to the
 * committed position when that whitespace is discarded. All offsets remain within the {@code int} coordinate space.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@ApiStatus.Internal
public final class PrintOutput {

    /**
     * Chunk used when writing pending flat spaces.
     */
    @NotNull
    private static final String SPACE_CHUNK = "                                                                ";

    /**
     * Destination receiving committed characters.
     */
    @NotNull
    private final Appendable out;

    /**
     * Exact separator emitted by every line command.
     */
    @NotNull
    private final String lineSeparator;

    /**
     * Listener receiving annotation coordinates.
     */
    @NotNull
    private final DocPrintListener listener;

    /**
     * Whether position construction is needed for this output.
     */
    private final boolean listening;

    /**
     * Enters delayed until whitespace already pending at their arrival is retained or discarded.
     */
    @NotNull
    private final ArrayList<DeferredEnter> deferredEnters = new ArrayList<>();

    /**
     * Committed UTF-16 units produced by this call.
     */
    private long offset;

    /**
     * Number of separators committed by this call.
     */
    private int line;

    /**
     * Offset immediately after the most recently committed separator.
     */
    private long lineStart;

    /**
     * Pending indentation after a non-literal line, or {@code null}.
     */
    @Nullable
    private Indentation pendingIndentation;

    /**
     * Pending flat spaces after the optional indentation.
     */
    private long pendingSpaces;

    /**
     * Creates an empty output state for one print call.
     *
     * @param out the destination appendable
     * @param lineSeparator the validated output separator
     * @param listener the synchronous annotation listener
     * @throws NullPointerException if any argument is {@code null}
     */
    public PrintOutput(@NotNull final Appendable out, @NotNull final String lineSeparator,
                       @NotNull final DocPrintListener listener) {
        this(out, lineSeparator, listener, 0L, 0, 0L);
    }

    /**
     * Creates a state at explicit committed coordinates for overflow-boundary tests.
     *
     * @param out the destination appendable
     * @param lineSeparator the validated output separator
     * @param listener the synchronous annotation listener
     * @param offset the initial committed offset
     * @param line the initial line count
     * @param lineStart the initial line-start offset
     * @throws NullPointerException if a reference argument is {@code null}
     * @throws IllegalArgumentException if coordinates are negative, exceed the output bound, or are inconsistent
     */
    PrintOutput(@NotNull final Appendable out, @NotNull final String lineSeparator,
                @NotNull final DocPrintListener listener, final long offset, final int line, final long lineStart) {
        this.out = Objects.requireNonNull(out, "out");
        this.lineSeparator = Objects.requireNonNull(lineSeparator, "lineSeparator");
        this.listener = Objects.requireNonNull(listener, "listener");
        if (offset < 0L || offset > Integer.MAX_VALUE || line < 0 || lineStart < 0L || lineStart > offset) {
            throw new IllegalArgumentException("invalid initial print coordinates");
        }
        this.offset = offset;
        this.line = line;
        this.lineStart = lineStart;
        this.listening = listener != DocPrintListener.none();
    }

    /**
     * Writes non-empty text after retaining pending whitespace; empty text does nothing.
     *
     * @param text the text document contents
     * @throws NullPointerException if {@code text} is {@code null}
     * @throws IllegalArgumentException if the call's output would exceed {@link Integer#MAX_VALUE} UTF-16 units
     * @throws UncheckedIOException if the destination rejects an append
     */
    public void text(@NotNull final String text) {
        Objects.requireNonNull(text, "text");
        if (text.isEmpty()) {
            return;
        }
        this.flushPending();
        this.append(text);
    }

    /**
     * Adds one pending flat-mode space without committing it yet.
     */
    public void space() {
        this.pendingSpaces++;
    }

    /**
     * Discards pending whitespace, commits one separator, and defers the next indentation.
     *
     * @param indentation the next non-literal indentation, or {@code null} for a literal line
     * @throws IllegalArgumentException if the call's output would exceed {@link Integer#MAX_VALUE} UTF-16 units
     * @throws UncheckedIOException if the destination rejects an append
     */
    public void newline(@Nullable final Indentation indentation) {
        this.discardPending();
        this.append(this.lineSeparator);
        this.line++;
        this.lineStart = this.offset;
        this.pendingIndentation = indentation;
        this.pendingSpaces = 0L;
    }

    /**
     * Reports an annotation enter now or defers it past pending whitespace.
     *
     * @param annotation the opaque annotation instance
     * @throws NullPointerException if {@code annotation} is {@code null}
     */
    public void enter(@NotNull final Object annotation) {
        Objects.requireNonNull(annotation, "annotation");
        if (!this.listening) {
            return;
        }
        if (this.hasPendingCharacters()) {
            this.deferredEnters.add(new DeferredEnter(annotation, this.pendingLength()));
        } else {
            this.listener.enter(annotation, this.position());
        }
    }

    /**
     * Reports all delayed enters and then the matching annotation exit at the committed position.
     *
     * @param annotation the exact annotation instance from the enter command
     * @throws NullPointerException if {@code annotation} is {@code null}
     */
    public void exit(@NotNull final Object annotation) {
        Objects.requireNonNull(annotation, "annotation");
        if (!this.listening) {
            return;
        }
        this.reportDeferredEntersAtCommittedPosition();
        this.listener.exit(annotation, this.position());
    }

    /**
     * Retains trailing generated whitespace and completes deferred enter positions.
     *
     * @throws IllegalArgumentException if the call's output would exceed {@link Integer#MAX_VALUE} UTF-16 units
     * @throws UncheckedIOException if the destination rejects an append
     */
    public void finish() {
        this.flushPending();
        this.reportDeferredEntersAtCommittedPosition();
    }

    /**
     * Reports whether pending indentation or flat spaces would emit at least one character.
     *
     * @return {@code true} when an enter position must be deferred
     */
    private boolean hasPendingCharacters() {
        return this.pendingSpaces > 0L
                || this.pendingIndentation != null && this.pendingIndentation.length() > 0L;
    }

    /**
     * Commits all pending whitespace and reports delayed enters after it.
     */
    private void flushPending() {
        final long pendingStartOffset = this.offset;
        final long pendingLineStart = this.lineStart;
        if (this.pendingIndentation != null) {
            final Indentation indentation = this.pendingIndentation;
            this.pendingIndentation = null;
            this.append(indentation);
        }
        if (this.pendingSpaces > 0L) {
            final long spaces = this.pendingSpaces;
            this.pendingSpaces = 0L;
            this.appendSpaces(spaces);
        }
        this.reportDeferredEntersAfterPending(pendingStartOffset, pendingLineStart);
    }

    /**
     * Drops pending whitespace and clamps delayed enters to the committed position.
     */
    private void discardPending() {
        this.pendingIndentation = null;
        this.pendingSpaces = 0L;
        this.reportDeferredEntersAtCommittedPosition();
    }

    /**
     * Reports delayed enters at the offset immediately after the whitespace that existed when each enter arrived.
     *
     * @param pendingStartOffset the committed offset before retained whitespace was written
     * @param pendingLineStart the current line's committed start offset before retained whitespace was written
     */
    private void reportDeferredEntersAfterPending(final long pendingStartOffset, final long pendingLineStart) {
        if (!this.listening || this.deferredEnters.isEmpty()) {
            return;
        }
        for (final DeferredEnter deferred : this.deferredEnters) {
            final long positionOffset = pendingStartOffset + deferred.pendingLength();
            this.listener.enter(deferred.annotation(), new PrintPosition((int) positionOffset, this.line,
                    (int) (positionOffset - pendingLineStart)));
        }
        this.deferredEnters.clear();
    }

    /**
     * Reports delayed enters in nesting order at the current committed position.
     */
    private void reportDeferredEntersAtCommittedPosition() {
        if (!this.listening || this.deferredEnters.isEmpty()) {
            return;
        }
        final PrintPosition position = this.position();
        for (final DeferredEnter deferred : this.deferredEnters) {
            this.listener.enter(deferred.annotation(), position);
        }
        this.deferredEnters.clear();
    }

    /**
     * Returns the character count of all whitespace that would be emitted before later flat spaces.
     *
     * @return the pending indentation and flat-space character count
     */
    private long pendingLength() {
        return (this.pendingIndentation == null ? 0L : this.pendingIndentation.length()) + this.pendingSpaces;
    }

    /**
     * Builds an int-bounded position at the committed offset.
     *
     * @return the current output position
     */
    @NotNull
    private PrintPosition position() {
        return new PrintPosition((int) this.offset, this.line, (int) (this.offset - this.lineStart));
    }

    /**
     * Commits a string atomically with respect to the configured output-length guard.
     *
     * @param text the non-null text to append
     * @throws IllegalArgumentException if the output bound would be exceeded
     * @throws UncheckedIOException if the destination rejects the append
     */
    private void append(@NotNull final String text) {
        this.checkLength(text.length());
        try {
            this.out.append(text);
        } catch (final IOException exception) {
            throw new UncheckedIOException(exception);
        }
        this.offset += text.length();
    }

    /**
     * Commits one indentation after guarding its complete UTF-16 length.
     *
     * @param indentation the indentation to append
     * @throws IllegalArgumentException if the output bound would be exceeded
     * @throws UncheckedIOException if the destination rejects the append
     */
    private void append(@NotNull final Indentation indentation) {
        final long length = indentation.length();
        this.checkLength(length);
        try {
            indentation.appendTo(this.out);
        } catch (final IOException exception) {
            throw new UncheckedIOException(exception);
        }
        this.offset += length;
    }

    /**
     * Commits repeated spaces in bounded chunks.
     *
     * @param count the positive number of spaces
     * @throws IllegalArgumentException if the output bound would be exceeded
     * @throws UncheckedIOException if the destination rejects an append
     */
    private void appendSpaces(final long count) {
        this.checkLength(count);
        long remaining = count;
        try {
            while (remaining >= SPACE_CHUNK.length()) {
                this.out.append(SPACE_CHUNK);
                remaining -= SPACE_CHUNK.length();
            }
            if (remaining > 0L) {
                this.out.append(SPACE_CHUNK, 0, (int) remaining);
            }
        } catch (final IOException exception) {
            throw new UncheckedIOException(exception);
        }
        this.offset += count;
    }

    /**
     * Rejects a write before it would leave listener coordinates outside the int range.
     *
     * @param length the non-negative write length
     * @throws IllegalArgumentException if the output bound would be exceeded
     */
    private void checkLength(final long length) {
        if (length < 0L || length > Integer.MAX_VALUE - this.offset) {
            throw new IllegalArgumentException("printed output exceeds 2147483647 UTF-16 units");
        }
    }

    /**
     * Captures an enter and the generated whitespace that preceded its annotated region.
     *
     * @param annotation the opaque annotation instance
     * @param pendingLength the pending character count when the enter arrived
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record DeferredEnter(@NotNull Object annotation, long pendingLength) {
    }
}
