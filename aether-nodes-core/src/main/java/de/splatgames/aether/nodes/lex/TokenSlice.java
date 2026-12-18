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

package de.splatgames.aether.nodes.lex;

import de.splatgames.aether.nodes.diagnostic.Diagnostic;
import de.splatgames.aether.nodes.kind.SyntaxKind;
import de.splatgames.aether.nodes.kind.Vocabulary;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Unmodifiable;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/**
 * Provides an immutable contiguous token-input view with a final real or synthetic EOF.
 *
 * <p>The view retains its source buffer and maps included indices without copying token storage. A synthetic EOF has an
 * empty spelling and zero flags at the selected end boundary. Diagnostics include only underlying tokens in the slice.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class TokenSlice implements TokenInput {

    /**
     * Immutable backing buffer.
     */
    @NotNull
    private final TokenBuffer buffer;

    /**
     * First included underlying index.
     */
    private final int fromIndex;

    /**
     * Number of included underlying tokens.
     */
    private final int includedSize;

    /**
     * Whether the last included token is already EOF.
     */
    private final boolean includesEof;

    /**
     * Offset of a synthetic EOF and end of the covered slice range.
     */
    private final int eofOffset;

    /**
     * Inclusive covered-range start used in the summary.
     */
    private final int startOffset;

    /**
     * Immutable filtered diagnostic sequence.
     */
    @NotNull
    private final List<Diagnostic> diagnostics;

    /**
     * Creates a validated view over one buffer index range.
     *
     * @param buffer the immutable backing buffer
     * @param fromIndex the validated inclusive index
     * @param toIndex the validated exclusive index
     */
    TokenSlice(@NotNull final TokenBuffer buffer, final int fromIndex, final int toIndex) {
        this.buffer = buffer;
        this.fromIndex = fromIndex;
        this.includedSize = toIndex - fromIndex;
        this.includesEof = this.includedSize > 0 && buffer.kind(toIndex - 1).isEof();
        this.eofOffset = this.includedSize > 0 ? buffer.end(toIndex - 1) : offsetOf(buffer, fromIndex);
        this.startOffset = this.includedSize > 0 ? buffer.start(fromIndex) : this.eofOffset;
        final List<Diagnostic> selected = new ArrayList<>();
        for (int index = fromIndex; index < toIndex; index++) {
            selected.addAll(buffer.diagnostics(index));
        }
        this.diagnostics = List.copyOf(selected);
    }

    /**
     * Returns the backing buffer's vocabulary.
     *
     * @return the shared vocabulary
     */
    @NotNull
    @Override
    @Contract(pure = true)
    public Vocabulary vocabulary() {
        return this.buffer.vocabulary();
    }

    /**
     * Returns included tokens plus a synthetic EOF when needed.
     *
     * @return a positive token count
     */
    @Override
    @Contract(pure = true)
    public int size() {
        return this.includedSize + (this.includesEof ? 0 : 1);
    }

    /**
     * Returns an underlying kind or the vocabulary EOF.
     *
     * @param index the slice token index
     * @return the mapped kind
     * @throws IndexOutOfBoundsException if {@code index} is outside the slice
     */
    @NotNull
    @Override
    @Contract(pure = true)
    public SyntaxKind kind(final int index) {
        Objects.checkIndex(index, this.size());
        return this.isSynthetic(index) ? this.vocabulary().eof() : this.buffer.kind(this.fromIndex + index);
    }

    /**
     * Returns an underlying kind id or the vocabulary EOF id.
     *
     * @param index the slice token index
     * @return the mapped registry-local kind id
     * @throws IndexOutOfBoundsException if {@code index} is outside the slice
     */
    @Override
    @Contract(pure = true)
    public int kindId(final int index) {
        Objects.checkIndex(index, this.size());
        return this.isSynthetic(index)
                ? this.vocabulary().eof().id() : this.buffer.kindId(this.fromIndex + index);
    }

    /**
     * Returns underlying flags or zero for synthetic EOF.
     *
     * @param index the slice token index
     * @return the mapped flag combination
     * @throws IndexOutOfBoundsException if {@code index} is outside the slice
     */
    @Override
    @Contract(pure = true)
    public int flags(final int index) {
        Objects.checkIndex(index, this.size());
        return this.isSynthetic(index) ? 0 : this.buffer.flags(this.fromIndex + index);
    }

    /**
     * Returns the backing buffer's source-unit index.
     *
     * @param index the slice token index
     * @return the shared non-negative unit id
     * @throws IndexOutOfBoundsException if {@code index} is outside the slice
     */
    @Override
    @Contract(pure = true)
    public int unitId(final int index) {
        Objects.checkIndex(index, this.size());
        return this.buffer.unit().index();
    }

    /**
     * Returns an underlying start or the synthetic EOF boundary.
     *
     * @param index the slice token index
     * @return the inclusive local source offset
     * @throws IndexOutOfBoundsException if {@code index} is outside the slice
     */
    @Override
    @Contract(pure = true)
    public int start(final int index) {
        Objects.checkIndex(index, this.size());
        return this.isSynthetic(index) ? this.eofOffset : this.buffer.start(this.fromIndex + index);
    }

    /**
     * Returns an underlying end or the synthetic EOF boundary.
     *
     * @param index the slice token index
     * @return the exclusive local source offset
     * @throws IndexOutOfBoundsException if {@code index} is outside the slice
     */
    @Override
    @Contract(pure = true)
    public int end(final int index) {
        Objects.checkIndex(index, this.size());
        return this.isSynthetic(index) ? this.eofOffset : this.buffer.end(this.fromIndex + index);
    }

    /**
     * Returns an underlying spelling or the empty synthetic EOF spelling.
     *
     * @param index the slice token index
     * @return the exact token text
     * @throws IndexOutOfBoundsException if {@code index} is outside the slice
     */
    @NotNull
    @Override
    @Contract(pure = true)
    public String text(final int index) {
        Objects.checkIndex(index, this.size());
        return this.isSynthetic(index) ? "" : this.buffer.text(this.fromIndex + index);
    }

    /**
     * Compares an underlying spelling allocation-free or checks the empty synthetic spelling.
     *
     * @param index the slice token index
     * @param expected the complete expected spelling
     * @return {@code true} when the complete spelling agrees
     * @throws NullPointerException if {@code expected} is {@code null}
     * @throws IndexOutOfBoundsException if {@code index} is outside the slice
     */
    @Override
    @Contract(pure = true)
    public boolean textEquals(final int index, @NotNull final String expected) {
        Objects.requireNonNull(expected, "expected");
        Objects.checkIndex(index, this.size());
        return this.isSynthetic(index)
                ? expected.isEmpty() : this.buffer.textEquals(this.fromIndex + index, expected);
    }

    /**
     * Reports that the mapped ranges and synthetic EOF retain gap-free one-unit coverage.
     *
     * @return {@code true}
     */
    @Override
    @Contract(pure = true)
    public boolean isContiguous() {
        return true;
    }

    /**
     * Returns diagnostics of included underlying tokens in token and attachment order.
     *
     * @return the immutable filtered sequence
     */
    @NotNull
    @Override
    @Contract(pure = true)
    public @Unmodifiable List<Diagnostic> diagnostics() {
        return this.diagnostics;
    }

    /**
     * Returns a bounded unit, size and covered-range summary.
     *
     * @return a string such as {@code TokenSlice[unit=3, tokens=4, 12..31]}
     */
    @NotNull
    @Override
    public String toString() {
        return "TokenSlice[unit=" + this.buffer.unit().index() + ", tokens=" + this.size() + ", "
                + this.startOffset + ".." + this.eofOffset + "]";
    }

    /**
     * Reports whether one validated slice index denotes the appended EOF.
     *
     * @param index the validated slice index
     * @return {@code true} only for the final synthetic element
     */
    @Contract(pure = true)
    private boolean isSynthetic(final int index) {
        return !this.includesEof && index == this.includedSize;
    }

    /**
     * Resolves an empty range's boundary, including the position after backing EOF.
     *
     * @param buffer the backing buffer
     * @param index a validated boundary from zero through buffer size
     * @return the source offset at that boundary
     */
    @Contract(pure = true)
    private static int offsetOf(@NotNull final TokenBuffer buffer, final int index) {
        return index < buffer.size() ? buffer.start(index) : buffer.endOffset();
    }
}
