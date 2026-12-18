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

package de.splatgames.aether.nodes.preprocess.text.internal;

import de.splatgames.aether.nodes.source.ExpansionBuilder;
import de.splatgames.aether.nodes.source.SegmentRole;
import de.splatgames.aether.nodes.source.SourceMap;
import de.splatgames.aether.nodes.source.Span;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/**
 * Provides piece buffers shared by assembly, macro expansion, pending rescans, and structural include caching.
 *
 * <p>Each piece retains its already materialized text plus either one-to-one copied provenance or a synthesized anchor.
 * This lets pending detail modes preserve exact argument text without registering nested source units. Appending a
 * slice adjusts copied origins and never scans outside the requested range.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@ApiStatus.Internal
public final class OutputSinks {

    /**
     * Prevents construction of the sink namespace.
     */
    private OutputSinks() {
    }

    /**
     * Chooses an anchor accepted by {@link ExpansionBuilder#appendSynthesized(String, Span)}.
     *
     * <p>An equal-length anchor that spells different text is replaced by an empty span at its start. Other anchors are
     * retained unchanged.
     *
     * @param sources the source map containing the anchor
     * @param site the live source anchor
     * @param text the synthesized text
     * @return {@code site}, or an empty span at its start for an equal-length different spelling
     * @throws NullPointerException if an argument is {@code null}
     * @throws IllegalArgumentException if {@code site} is not live and in bounds
     */
    @NotNull
    public static Span anchorFor(@NotNull final SourceMap sources,
            @NotNull final Span site,
            @NotNull final String text) {
        Objects.requireNonNull(sources, "sources");
        Objects.requireNonNull(site, "site");
        Objects.requireNonNull(text, "text");
        final String spelling = sources.text(site);
        if (site.length() == text.length() && !spelling.equals(text)) {
            return Span.empty(site.unit(), site.start());
        }
        return site;
    }

    /**
     * Accumulates ordered text pieces without applying resource limits itself.
     *
     * <p>The owning session checks limits before each append. Buffers are mutable, reusable only by that session, and
     * confined to one thread.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public static final class Buffer {

        /**
         * Stores pieces in output order.
         */
        @NotNull
        private final ArrayList<Piece> pieces = new ArrayList<>();

        /**
         * Stores the exclusive output end offset of each matching piece.
         */
        @NotNull
        private final ArrayList<Integer> pieceEnds = new ArrayList<>();

        /**
         * Stores materialized output for scanning and bounded last-character queries.
         */
        @NotNull
        private final StringBuilder text = new StringBuilder();

        /**
         * Creates an empty piece buffer.
         */
        public Buffer() {
        }

        /**
         * Returns accumulated UTF-16 length.
         *
         * @return the non-negative output length
         */
        @Contract(pure = true)
        public int length() {
            return this.text.length();
        }

        /**
         * Reports whether the buffer is empty.
         *
         * @return {@code true} when no characters were appended
         */
        @Contract(pure = true)
        public boolean isEmpty() {
            return this.text.isEmpty();
        }

        /**
         * Returns the complete accumulated text.
         *
         * @return a new immutable string
         */
        @NotNull
        public String text() {
            return this.text.toString();
        }

        /**
         * Returns one accumulated code unit.
         *
         * @param index the zero-based output index
         * @return the code unit at {@code index}
         * @throws IndexOutOfBoundsException if {@code index} is outside the buffer
         */
        public char charAt(final int index) {
            return this.text.charAt(index);
        }

        /**
         * Returns the final code unit, or a null character when empty.
         *
         * @return the last code unit, or {@code '\0'}
         */
        @Contract(pure = true)
        public char lastChar() {
            return this.text.isEmpty() ? '\0' : this.text.charAt(this.text.length() - 1);
        }

        /**
         * Appends one live copied span.
         *
         * @param sources the map used to extract exact text
         * @param origin the live source span
         * @param role definition or argument provenance
         * @throws NullPointerException if an argument is {@code null}
         * @throws IllegalArgumentException if {@code role} is synthesized or the span is invalid
         */
        public void appendCopied(@NotNull final SourceMap sources,
                @NotNull final Span origin,
                @NotNull final SegmentRole role) {
            Objects.requireNonNull(sources, "sources");
            Objects.requireNonNull(origin, "origin");
            Objects.requireNonNull(role, "role");
            if (role == SegmentRole.SYNTHESIZED) {
                throw new IllegalArgumentException("copied output cannot use SYNTHESIZED role");
            }
            final String copied = sources.text(origin);
            if (!copied.isEmpty()) {
                this.appendPiece(Piece.copied(copied, origin, role));
            }
        }

        /**
         * Appends synthesized text with an optional anchor.
         *
         * @param value the possibly empty synthesized text
         * @param anchor the optional live source anchor
         * @throws NullPointerException if {@code value} is {@code null}
         */
        public void appendSynthesized(@NotNull final String value, @Nullable final Span anchor) {
            Objects.requireNonNull(value, "value");
            if (!value.isEmpty()) {
                this.appendPiece(Piece.synthesized(value, anchor));
            }
        }

        /**
         * Appends every piece from another buffer.
         *
         * @param source the buffer to copy
         * @throws NullPointerException if {@code source} is {@code null}
         */
        public void append(@NotNull final Buffer source) {
            Objects.requireNonNull(source, "source");
            for (final Piece piece : source.pieces) {
                this.appendPiece(piece);
            }
        }

        /**
         * Appends a bounded output slice while adjusting one-to-one copied origins.
         *
         * <p>An end-offset index locates the first overlapping piece without revisiting earlier pieces.
         *
         * @param source the source buffer
         * @param start the inclusive source offset
         * @param end the exclusive source offset
         * @throws NullPointerException if {@code source} is {@code null}
         * @throws IndexOutOfBoundsException if the range is outside {@code source}
         */
        public void appendSlice(@NotNull final Buffer source, final int start, final int end) {
            Objects.requireNonNull(source, "source");
            Objects.checkFromToIndex(start, end, source.length());
            if (start == end) {
                return;
            }
            int index = source.firstPieceEndingAfter(start);
            int outputOffset = index == 0 ? 0 : source.pieceEnds.get(index - 1);
            while (index < source.pieces.size()) {
                final Piece piece = source.pieces.get(index);
                final int pieceEnd = source.pieceEnds.get(index);
                final int from = Math.max(start, outputOffset);
                final int to = Math.min(end, pieceEnd);
                if (from < to) {
                    final int localStart = from - outputOffset;
                    final int localEnd = to - outputOffset;
                    final String sliced = piece.text.substring(localStart, localEnd);
                    if (piece.origin != null) {
                        final Span adjusted = new Span(
                                piece.origin.unit(),
                                piece.origin.start() + localStart,
                                piece.origin.start() + localEnd);
                        this.appendPiece(Piece.copied(sliced, adjusted,
                                Objects.requireNonNull(piece.role, "piece.role")));
                    } else {
                        this.appendPiece(Piece.synthesized(sliced, piece.anchor));
                    }
                }
                if (pieceEnd >= end) {
                    return;
                }
                outputOffset = pieceEnd;
                index++;
            }
        }

        /**
         * Appends one non-empty piece and updates its end-offset index.
         *
         * @param piece the immutable piece to append
         */
        private void appendPiece(@NotNull final Piece piece) {
            this.pieces.add(piece);
            this.text.append(piece.text);
            this.pieceEnds.add(this.text.length());
        }

        /**
         * Finds the first piece whose exclusive end is after one offset.
         *
         * @param offset the non-negative output offset before the requested slice end
         * @return the matching piece index, or the piece count at the output end
         */
        private int firstPieceEndingAfter(final int offset) {
            int low = 0;
            int high = this.pieceEnds.size();
            while (low < high) {
                final int middle = (low + high) >>> 1;
                if (this.pieceEnds.get(middle) <= offset) {
                    low = middle + 1;
                } else {
                    high = middle;
                }
            }
            return low;
        }

        /**
         * Copies a range into a new independent buffer.
         *
         * @param start the inclusive range start
         * @param end the exclusive range end
         * @return a new buffer holding exactly the range
         * @throws IndexOutOfBoundsException if the range is invalid
         */
        @NotNull
        @Contract(value = "_, _ -> new", pure = true)
        public Buffer slice(final int start, final int end) {
            final Buffer result = new Buffer();
            result.appendSlice(this, start, end);
            return result;
        }

        /**
         * Replays every piece into an expansion builder.
         *
         * @param sources the source map validating synthesized anchors
         * @param builder the destination expansion builder
         * @throws NullPointerException if an argument is {@code null}
         */
        public void appendTo(@NotNull final SourceMap sources,
                @NotNull final ExpansionBuilder builder) {
            Objects.requireNonNull(sources, "sources");
            Objects.requireNonNull(builder, "builder");
            for (final Piece piece : this.pieces) {
                if (piece.origin != null) {
                    builder.appendCopied(piece.origin, Objects.requireNonNull(piece.role, "piece.role"));
                } else if (piece.anchor == null) {
                    builder.appendSynthesized(piece.text);
                } else {
                    builder.appendSynthesized(piece.text, anchorFor(sources, piece.anchor, piece.text));
                }
            }
        }

        /**
         * Returns an immutable snapshot of pieces for inspection.
         *
         * @return an unmodifiable copied list
         */
        @NotNull
        @Contract(pure = true)
        public List<Piece> pieces() {
            return List.copyOf(this.pieces);
        }

        /**
         * Returns a bounded count summary without dumping text.
         *
         * @return the UTF-16 length and piece count
         */
        @NotNull
        @Override
        public String toString() {
            return "OutputBuffer[length=" + this.text.length() + ", pieces=" + this.pieces.size() + ']';
        }
    }

    /**
     * Stores one contiguous output piece and its provenance shape.
     *
     * <p>A copied piece has non-null {@link #origin()} and {@link #role()}; a synthesized piece has both null and may
     * carry an anchor. The text is never empty.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public static final class Piece {

        /**
         * Stores exact piece text.
         */
        @NotNull
        private final String text;

        /**
         * Stores one-to-one copied origin, or {@code null} for synthesized text.
         */
        @Nullable
        private final Span origin;

        /**
         * Stores copied role, or {@code null} for synthesized text.
         */
        @Nullable
        private final SegmentRole role;

        /**
         * Stores optional synthesized anchor.
         */
        @Nullable
        private final Span anchor;

        /**
         * Creates one validated piece.
         *
         * @param text the non-empty text
         * @param origin the optional copied origin
         * @param role the optional copied role
         * @param anchor the optional synthesized anchor
         */
        private Piece(@NotNull final String text,
                @Nullable final Span origin,
                @Nullable final SegmentRole role,
                @Nullable final Span anchor) {
            this.text = text;
            this.origin = origin;
            this.role = role;
            this.anchor = anchor;
        }

        /**
         * Creates one copied piece.
         *
         * @param text the exact non-empty copied text
         * @param origin the matching source span
         * @param role definition or argument provenance
         * @return a new copied piece
         */
        @NotNull
        private static Piece copied(@NotNull final String text,
                @NotNull final Span origin,
                @NotNull final SegmentRole role) {
            return new Piece(text, origin, role, null);
        }

        /**
         * Creates one synthesized piece.
         *
         * @param text the non-empty synthesized text
         * @param anchor the optional source anchor
         * @return a new synthesized piece
         */
        @NotNull
        private static Piece synthesized(@NotNull final String text, @Nullable final Span anchor) {
            return new Piece(text, null, null, anchor);
        }

        /**
         * Returns exact piece text.
         *
         * @return the non-empty text
         */
        @NotNull
        @Contract(pure = true)
        public String text() {
            return this.text;
        }

        /**
         * Returns copied origin.
         *
         * @return the one-to-one source span, or {@code null} for synthesized text
         */
        @Nullable
        @Contract(pure = true)
        public Span origin() {
            return this.origin;
        }

        /**
         * Returns copied segment role.
         *
         * @return definition or argument role, or {@code null} for synthesized text
         */
        @Nullable
        @Contract(pure = true)
        public SegmentRole role() {
            return this.role;
        }

        /**
         * Returns synthesized anchor.
         *
         * @return the optional anchor, or {@code null} for copied or unanchored text
         */
        @Nullable
        @Contract(pure = true)
        public Span anchor() {
            return this.anchor;
        }
    }
}
