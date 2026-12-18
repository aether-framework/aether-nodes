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

package de.splatgames.aether.nodes.syntax;

import de.splatgames.aether.nodes.kind.SyntaxKind;
import de.splatgames.aether.nodes.source.text.TextRange;
import de.splatgames.aether.nodes.syntax.green.GreenTrivia;
import de.splatgames.aether.nodes.syntax.green.internal.TextExcerpt;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Range;

import java.util.List;
import java.util.Objects;

/**
 * Represents one positioned trivia piece attached to a significant token.
 *
 * <p>Leading pieces occupy the token's complete range before token text; trailing pieces occupy it afterwards. The
 * index is local to the selected leading or trailing list. Equality combines the token's red value position, side and
 * index, so independently materialized trivia lists compare by value.
 *
 * <h2>Thread safety</h2>
 * Instances are immutable and thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see SyntaxToken
 * @see de.splatgames.aether.nodes.syntax.green.GreenTrivia
 */
public final class SyntaxTrivia {

    /**
     * Significant token carrying the piece.
     */
    @NotNull
    private final SyntaxToken token;

    /**
     * Whether the index addresses the token's leading list.
     */
    private final boolean leading;

    /**
     * Zero-based index within the selected trivia list.
     */
    private final int index;

    /**
     * Creates one positioned piece from a validated token-side index.
     *
     * @param token the carrying token
     * @param leading whether the piece is leading
     * @param index the index within the selected list
     * @throws NullPointerException if {@code token} is {@code null}
     */
    SyntaxTrivia(@NotNull final SyntaxToken token, final boolean leading, final int index) {
        this.token = Objects.requireNonNull(token, "token");
        this.leading = leading;
        this.index = index;
    }

    /**
     * Returns the significant token carrying the trivia piece.
     *
     * @return the positioned token
     */
    @NotNull
    @Contract(pure = true)
    public SyntaxToken token() {
        return this.token;
    }

    /**
     * Reports which side of the token carries the piece.
     *
     * @return {@code true} for leading trivia and {@code false} for trailing trivia
     */
    @Contract(pure = true)
    public boolean isLeading() {
        return this.leading;
    }

    /**
     * Returns the zero-based index within the selected trivia list.
     *
     * @return the non-negative local index
     */
    @Contract(pure = true)
    public @Range(from = 0, to = Integer.MAX_VALUE) int index() {
        return this.index;
    }

    /**
     * Returns the registered trivia category.
     *
     * @return the trivia kind
     */
    @NotNull
    @Contract(pure = true)
    public SyntaxKind kind() {
        return this.green().kind();
    }

    /**
     * Returns exact trivia text.
     *
     * @return the text stored by the green piece
     */
    @NotNull
    @Contract(pure = true)
    public String text() {
        return this.green().text();
    }

    /**
     * Returns the absolute half-open range of the trivia text.
     *
     * @return the UTF-16 range within the token's complete range
     */
    @NotNull
    @Contract(pure = true)
    public TextRange range() {
        int start = this.token.fullRange().start();
        if (!this.leading) {
            start = Math.addExact(start, this.token.green().leadingLength());
            start = Math.addExact(start, this.token.green().tokenText().length());
        }
        final List<GreenTrivia> pieces = this.leading
                ? this.token.green().leadingTrivia() : this.token.green().trailingTrivia();
        for (int pieceIndex = 0; pieceIndex < this.index; pieceIndex++) {
            start = Math.addExact(start, pieces.get(pieceIndex).text().length());
        }
        return TextRange.of(start, Math.addExact(start, this.text().length()));
    }

    /**
     * Returns the position-independent trivia value.
     *
     * @return the green piece selected by side and index
     */
    @NotNull
    @Contract(pure = true)
    public GreenTrivia green() {
        final List<GreenTrivia> pieces = this.leading
                ? this.token.green().leadingTrivia() : this.token.green().trailingTrivia();
        return pieces.get(this.index);
    }

    /**
     * Compares token position, side and local trivia index.
     *
     * @param object the candidate positioned trivia
     * @return {@code true} when both values identify the same trivia position
     */
    @Override
    public boolean equals(@Nullable final Object object) {
        return this == object || (object instanceof SyntaxTrivia other
                && this.leading == other.leading && this.index == other.index && this.token.equals(other.token));
    }

    /**
     * Returns the deterministic hash paired with positioned trivia equality.
     *
     * @return the positioned trivia hash
     */
    @Override
    public int hashCode() {
        int result = this.token.hashCode();
        result = 31 * result + Boolean.hashCode(this.leading);
        result = 31 * result + this.index;
        return result;
    }

    /**
     * Returns a one-line description with a bounded escaped text excerpt.
     *
     * @return the kind, absolute range and at most 32 UTF-16 units of trivia text
     */
    @NotNull
    @Override
    public String toString() {
        final TextRange range = this.range();
        final StringBuilder result = new StringBuilder(80);
        result.append(this.kind().name()).append('@').append(range.start()).append("..").append(range.end())
                .append(' ');
        TextExcerpt.append(result, this.text(), 32);
        return result.toString();
    }
}
