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

package de.splatgames.aether.nodes.preprocess.pattern.internal;

import de.splatgames.aether.nodes.kind.SyntaxKind;
import de.splatgames.aether.nodes.kind.Vocabulary;
import de.splatgames.aether.nodes.lex.TokenInput;
import de.splatgames.aether.nodes.source.Span;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.Objects;

/**
 * Presents a half-open range of any token input with a synthetic EOF at its end.
 *
 * <p>The view retains source locations, trivia, and flags of original tokens. Its EOF is zero-width at the end of the
 * last included token, or at the next token's start for an empty range. The view is deliberately non-contiguous because
 * row inputs may span unrelated units.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@ApiStatus.Internal
final class WindowInput implements TokenInput {

    /**
     * Stores the underlying input.
     */
    @Nullable
    private final TokenInput tokens;

    /**
     * Stores the vocabulary independently for a standalone empty window.
     */
    @NotNull
    private final Vocabulary vocabulary;

    /**
     * Stores the inclusive underlying start.
     */
    private final int from;

    /**
     * Stores the exclusive underlying end.
     */
    private final int to;

    /**
     * Stores a standalone empty window's EOF unit, or {@code -1} for an input-backed window.
     */
    private final int standaloneUnit;

    /**
     * Stores a standalone empty window's EOF offset.
     */
    private final int standaloneOffset;

    /**
     * Creates a validated window that excludes the underlying EOF.
     *
     * @param tokens the underlying token input
     * @param from the inclusive underlying index
     * @param to the exclusive underlying index
     * @throws NullPointerException if {@code tokens} is {@code null}
     * @throws IndexOutOfBoundsException if the range is invalid or contains the underlying EOF
     */
    WindowInput(@NotNull final TokenInput tokens, final int from, final int to) {
        this.tokens = Objects.requireNonNull(tokens, "tokens");
        Objects.checkFromToIndex(from, to, tokens.size() - 1);
        this.vocabulary = tokens.vocabulary();
        this.from = from;
        this.to = to;
        this.standaloneUnit = -1;
        this.standaloneOffset = 0;
    }

    /**
     * Creates a standalone empty window anchored at the end of a macro name.
     *
     * @param vocabulary the active engine vocabulary
     * @param anchor the macro-name span
     * @throws NullPointerException if an argument is {@code null}
     */
    WindowInput(@NotNull final Vocabulary vocabulary, @NotNull final Span anchor) {
        this.tokens = null;
        this.vocabulary = Objects.requireNonNull(vocabulary, "vocabulary");
        Objects.requireNonNull(anchor, "anchor");
        this.from = 0;
        this.to = 0;
        this.standaloneUnit = anchor.unit().index();
        this.standaloneOffset = anchor.end();
    }

    /**
     * Returns the underlying vocabulary.
     *
     * @return the shared vocabulary
     */
    @NotNull
    @Override
    public Vocabulary vocabulary() {
        return this.vocabulary;
    }

    /**
     * Returns the viewed token count plus the synthetic EOF.
     *
     * @return {@code to - from + 1}
     */
    @Override
    public int size() {
        return this.to - this.from + 1;
    }

    /**
     * Returns an underlying kind or the synthetic EOF kind.
     *
     * @param index the window index
     * @return the indexed kind
     * @throws IndexOutOfBoundsException if {@code index} is outside the window
     */
    @NotNull
    @Override
    public SyntaxKind kind(final int index) {
        this.checkIndex(index);
        if (index == this.to - this.from) {
            return this.vocabulary.eof();
        }
        return this.input().kind(this.from + index);
    }

    /**
     * Returns retained input flags or zero for synthetic EOF.
     *
     * @param index the window index
     * @return the token flags
     * @throws IndexOutOfBoundsException if {@code index} is outside the window
     */
    @Override
    public int flags(final int index) {
        this.checkIndex(index);
        if (index == this.to - this.from) {
            return 0;
        }
        return this.input().flags(this.from + index);
    }

    /**
     * Returns the original unit id or the synthetic EOF anchor's unit id.
     *
     * @param index the window index
     * @return the source-unit index
     * @throws IndexOutOfBoundsException if {@code index} is outside the window
     */
    @Override
    public int unitId(final int index) {
        this.checkIndex(index);
        if (index == this.to - this.from) {
            return this.eofUnit();
        }
        return this.input().unitId(this.from + index);
    }

    /**
     * Returns the original start offset or the synthetic EOF anchor.
     *
     * @param index the window index
     * @return the start offset
     * @throws IndexOutOfBoundsException if {@code index} is outside the window
     */
    @Override
    public int start(final int index) {
        this.checkIndex(index);
        if (index == this.to - this.from) {
            return this.eofOffset();
        }
        return this.input().start(this.from + index);
    }

    /**
     * Returns the original end offset or the synthetic EOF anchor.
     *
     * @param index the window index
     * @return the end offset
     * @throws IndexOutOfBoundsException if {@code index} is outside the window
     */
    @Override
    public int end(final int index) {
        this.checkIndex(index);
        if (index == this.to - this.from) {
            return this.eofOffset();
        }
        return this.input().end(this.from + index);
    }

    /**
     * Returns original token text or the empty synthetic EOF spelling.
     *
     * @param index the window index
     * @return the complete token spelling
     * @throws IndexOutOfBoundsException if {@code index} is outside the window
     */
    @NotNull
    @Override
    public String text(final int index) {
        this.checkIndex(index);
        if (index == this.to - this.from) {
            return "";
        }
        return this.input().text(this.from + index);
    }

    /**
     * Reports that an arbitrary input window does not promise source contiguity.
     *
     * @return {@code false}
     */
    @Override
    public boolean isContiguous() {
        return false;
    }

    /**
     * Validates a window index.
     *
     * @param index the candidate index
     * @throws IndexOutOfBoundsException if the index is outside {@code [0, size())}
     */
    private void checkIndex(final int index) {
        Objects.checkIndex(index, this.size());
    }

    /**
     * Returns the unit that owns the synthetic EOF anchor.
     *
     * @return the last included token's unit, or the next token's unit for an empty range
     */
    private int eofUnit() {
        if (this.standaloneUnit >= 0) {
            return this.standaloneUnit;
        }
        if (this.from == this.to) {
            return this.input().unitId(this.from);
        }
        return this.input().unitId(this.to - 1);
    }

    /**
     * Returns the synthetic EOF's zero-width offset.
     *
     * @return the last included token's end, or the next token's start for an empty range
     */
    private int eofOffset() {
        if (this.standaloneUnit >= 0) {
            return this.standaloneOffset;
        }
        if (this.from == this.to) {
            return this.input().start(this.from);
        }
        return this.input().end(this.to - 1);
    }

    /**
     * Returns the non-null underlying input for a non-EOF access.
     *
     * @return the input backing a range window
     * @throws IllegalStateException if called for a standalone empty window
     */
    @NotNull
    private TokenInput input() {
        if (this.tokens == null) {
            throw new IllegalStateException("standalone empty window has no underlying input");
        }
        return this.tokens;
    }
}
