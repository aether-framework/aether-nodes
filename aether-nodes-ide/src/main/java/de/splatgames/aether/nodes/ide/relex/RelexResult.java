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

package de.splatgames.aether.nodes.ide.relex;

import de.splatgames.aether.nodes.lex.TokenBuffer;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;

import java.util.Objects;

/**
 * Carries a relexed token buffer and the token interval replaced to produce it.
 *
 * <p>For a previous buffer of size {@code previousSize}, every result satisfies
 * {@code tokens().size() == previousSize - removed() + inserted()}. Tokens before {@link #firstChanged()} were copied
 * from the same indices. When {@link #resynchronized()} is true, tokens from index
 * {@code firstChanged() + inserted()} onward correspond to previous tokens from
 * {@code firstChanged() + removed()} onward, shifted by the text delta.
 *
 * <p>Token kinds, starts, lexer-settable flags, recorded states, lookahead extents and diagnostics in an unchanged
 * prefix repeat the previous buffer. Derived adjacency and line flags are recomputed when the buffer is built and can
 * change at either boundary of the replaced interval. Consumers must not use those derived flags as token-identity
 * evidence across a relex.
 *
 * <h2>Fallback</h2>
 * When {@link #incremental()} is false, the result came from full tokenization: {@link #firstChanged()} is zero,
 * {@link #removed()} is the complete previous size, {@link #inserted()} is the complete new size, and
 * {@link #resynchronized()} is false.
 *
 * <h2>Thread safety</h2>
 * Instances are immutable and thread-safe. The held {@link TokenBuffer} is immutable.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@ApiStatus.Experimental
public final class RelexResult {

    /**
     * The immutable token buffer for the edited unit.
     */
    @NotNull
    private final TokenBuffer tokens;

    /**
     * The first token index whose stored token data was not copied as the unchanged prefix.
     */
    private final int firstChanged;

    /**
     * The number of previous tokens replaced, including EOF when it was not reused.
     */
    private final int removed;

    /**
     * The number of newly produced tokens, including EOF when no tail was reused.
     */
    private final int inserted;

    /**
     * Whether a shifted suffix of the previous buffer was reused.
     */
    private final boolean resynchronized;

    /**
     * Whether incremental assembly completed without full-tokenization fallback.
     */
    private final boolean incremental;

    /**
     * Creates a result after validating its internal interval against the new buffer.
     *
     * @param tokens the complete token buffer for the edited unit
     * @param firstChanged the first changed token index
     * @param removed the number of previous tokens replaced
     * @param inserted the number of new tokens inserted
     * @param resynchronized whether a previous suffix was reused
     * @param incremental whether the result was assembled incrementally
     * @throws NullPointerException if {@code tokens} is {@code null}
     * @throws IllegalArgumentException if a count is negative or the inserted interval exceeds {@code tokens}
     */
    RelexResult(@NotNull final TokenBuffer tokens, final int firstChanged, final int removed, final int inserted,
                final boolean resynchronized, final boolean incremental) {
        this.tokens = Objects.requireNonNull(tokens, "tokens");
        if (firstChanged < 0) {
            throw new IllegalArgumentException("firstChanged must be non-negative: " + firstChanged);
        }
        if (removed < 0) {
            throw new IllegalArgumentException("removed must be non-negative: " + removed);
        }
        if (inserted < 0) {
            throw new IllegalArgumentException("inserted must be non-negative: " + inserted);
        }
        if (firstChanged > tokens.size() - inserted) {
            throw new IllegalArgumentException("changed interval " + firstChanged + " + " + inserted
                    + " exceeds token count " + tokens.size());
        }
        this.firstChanged = firstChanged;
        this.removed = removed;
        this.inserted = inserted;
        this.resynchronized = resynchronized;
        this.incremental = incremental;
    }

    /**
     * Returns the complete tokenization of the edited unit.
     *
     * <p>When the supplied text delta accurately described the edit and the owning relexer's lexer is
     * translation-local, the observable token columns and diagnostics equal a full tokenization using that relexer's
     * lexer, vocabulary and options.
     *
     * @return the immutable tokens for the edited unit
     */
    @NotNull
    @Contract(pure = true)
    public TokenBuffer tokens() {
        return this.tokens;
    }

    /**
     * Returns the first index that was not copied as part of the unchanged prefix.
     *
     * @return an index from zero through {@code tokens().size() - inserted()}
     */
    @Contract(pure = true)
    public int firstChanged() {
        return this.firstChanged;
    }

    /**
     * Returns how many tokens from the previous buffer were replaced.
     *
     * <p>The count includes the previous EOF when no old suffix was reused.
     *
     * @return a non-negative previous-token count
     */
    @Contract(pure = true)
    public int removed() {
        return this.removed;
    }

    /**
     * Returns how many tokens were produced for the replacement interval.
     *
     * <p>The count includes the new EOF when lexing reached the end rather than reusing a suffix.
     *
     * @return a non-negative new-token count
     */
    @Contract(pure = true)
    public int inserted() {
        return this.inserted;
    }

    /**
     * Reports whether a shifted suffix of the previous buffer was reused.
     *
     * @return {@code true} after matching a restart state in the unchanged suffix; {@code false} after lexing to EOF
     */
    @Contract(pure = true)
    public boolean resynchronized() {
        return this.resynchronized;
    }

    /**
     * Reports whether the result was assembled incrementally.
     *
     * @return {@code true} for an incremental result, including one that relexed to EOF; {@code false} for a full
     *         fallback
     */
    @Contract(pure = true)
    public boolean incremental() {
        return this.incremental;
    }

    /**
     * Returns a bounded summary without rendering the token buffer contents.
     *
     * @return the token count, changed interval counts and result flags
     */
    @NotNull
    @Override
    @Contract(pure = true)
    public String toString() {
        return "RelexResult[tokens=" + this.tokens.size() + ", firstChanged=" + this.firstChanged + ", removed="
                + this.removed + ", inserted=" + this.inserted + ", resynchronized=" + this.resynchronized
                + ", incremental=" + this.incremental + "]";
    }
}
