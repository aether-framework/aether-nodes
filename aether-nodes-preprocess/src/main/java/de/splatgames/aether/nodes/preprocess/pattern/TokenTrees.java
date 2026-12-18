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

package de.splatgames.aether.nodes.preprocess.pattern;

import de.splatgames.aether.nodes.control.Cancellation;
import de.splatgames.aether.nodes.lex.TokenInput;
import de.splatgames.aether.nodes.preprocess.pattern.internal.TreeIndex;
import de.splatgames.aether.nodes.source.Span;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Unmodifiable;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/**
 * Holds an immutable token-tree view of a half-open token-input range.
 *
 * <p>Building skips trivia, groups only correctly nested matching delimiter families, and retains unmatched closers as
 * leaves. {@link #unbalanced()} first lists unmatched closers in input order and then unclosed openers from outermost
 * to innermost. Indices in {@link #root()} continue to refer to {@link #tokens()}.
 *
 * <h2>Performance</h2>
 * Construction takes linear time in {@code to - from}, uses explicit stacks at any delimiter depth, and checks a
 * supplied cancellation token after each 1,024 visited input tokens. The short overload uses {@link Cancellation#NONE}.
 *
 * <h2>Thread safety</h2>
 * The view is immutable and thread-safe when its token input is immutable. Equality remains identity equality.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see TokenTree
 */
@ApiStatus.Experimental
public final class TokenTrees {

    /**
     * Stores the indexed token input.
     */
    @NotNull
    private final TokenInput tokens;

    /**
     * Stores the inclusive selected start.
     */
    private final int from;

    /**
     * Stores the exclusive selected end.
     */
    private final int to;

    /**
     * Stores the synthetic root group.
     */
    @NotNull
    private final TokenTree.Group root;

    /**
     * Stores unbalanced delimiter spans in reporting order.
     */
    @NotNull
    private final @Unmodifiable List<Span> unbalanced;

    /**
     * Captures one completed token-tree scan.
     *
     * @param tokens the indexed input
     * @param from the selected start
     * @param to the selected end
     * @param root the synthetic root
     * @param unbalanced unbalanced delimiter spans
     */
    private TokenTrees(@NotNull final TokenInput tokens,
            final int from,
            final int to,
            @NotNull final TokenTree.Group root,
            @NotNull final List<Span> unbalanced) {
        this.tokens = tokens;
        this.from = from;
        this.to = to;
        this.root = root;
        this.unbalanced = List.copyOf(unbalanced);
    }

    /**
     * Builds token trees without a cancellation source.
     *
     * @param tokens the token input whose final EOF is excluded from valid ranges
     * @param from the inclusive input index
     * @param to the exclusive input index
     * @return a new token-tree view
     * @throws NullPointerException if {@code tokens} is {@code null}
     * @throws IndexOutOfBoundsException if {@code 0 <= from <= to <= tokens.size() - 1} does not hold
     */
    @NotNull
    @Contract(value = "_, _, _ -> new", pure = true)
    public static TokenTrees build(@NotNull final TokenInput tokens, final int from, final int to) {
        return build(tokens, from, to, Cancellation.NONE);
    }

    /**
     * Builds token trees while polling cancellation at a bounded interval.
     *
     * @param tokens the token input whose final EOF is excluded from valid ranges
     * @param from the inclusive input index
     * @param to the exclusive input index
     * @param cancellation the cancellation token checked after each 1,024 visited input tokens
     * @return a new token-tree view
     * @throws NullPointerException if {@code tokens} or {@code cancellation} is {@code null}
     * @throws IndexOutOfBoundsException if {@code 0 <= from <= to <= tokens.size() - 1} does not hold
     * @throws de.splatgames.aether.nodes.control.CancelledException if cancellation is requested at a polling boundary
     */
    @NotNull
    @Contract(value = "_, _, _, _ -> new", pure = true)
    public static TokenTrees build(@NotNull final TokenInput tokens,
            final int from,
            final int to,
            @NotNull final Cancellation cancellation) {
        Objects.requireNonNull(tokens, "tokens");
        Objects.requireNonNull(cancellation, "cancellation");
        final TreeIndex index = TreeIndex.build(tokens, from, to, cancellation);
        final List<Span> unbalanced = new ArrayList<>(index.unbalancedCount());
        for (int ordinal = 0; ordinal < index.unbalancedCount(); ordinal++) {
            final int token = index.unbalanced(ordinal);
            unbalanced.add(Span.of(tokens.unitId(token), tokens.start(token), tokens.end(token)));
        }
        return new TokenTrees(tokens, from, to, index.materializeRoot(cancellation), unbalanced);
    }

    /**
     * Returns the token input to which every tree index refers.
     *
     * @return the original input
     */
    @NotNull
    public TokenInput tokens() {
        return this.tokens;
    }

    /**
     * Returns the selected inclusive token index.
     *
     * @return the range start
     */
    public int from() {
        return this.from;
    }

    /**
     * Returns the selected exclusive token index.
     *
     * @return the range end, no greater than the EOF index
     */
    public int to() {
        return this.to;
    }

    /**
     * Returns the synthetic root containing the selected range's significant token trees.
     *
     * @return the immutable root with a {@code null} delimiter pair
     */
    @NotNull
    public TokenTree.Group root() {
        return this.root;
    }

    /**
     * Returns unbalanced delimiter spans in deterministic reporting order.
     *
     * @return unmatched closer spans followed by unclosed opener spans from outermost to innermost
     */
    @NotNull
    public @Unmodifiable List<Span> unbalanced() {
        return this.unbalanced;
    }

    /**
     * Returns a bounded range and error-count summary.
     *
     * @return the selected token range and unbalanced-delimiter count
     */
    @NotNull
    @Override
    public String toString() {
        return "TokenTrees[" + this.from + ".." + this.to + ", " + this.unbalanced.size() + " unbalanced]";
    }
}
