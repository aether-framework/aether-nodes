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
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Range;

/**
 * Exposes a temporary flyweight view of consecutive raw trivia tokens to a {@link TriviaPolicy}.
 *
 * <h2>Coordinates</h2>
 * {@link #length()} and policy split offsets count UTF-16 code units from the beginning of the run. Piece text retains
 * exact source spelling. {@link #previousTokenKind()} is the kind recorded by the parser for the token already
 * delivered, after any remapping or gluing. {@link #nextTokenKind()} is the raw token-buffer kind of the next
 * significant token because its parser event has not yet been delivered. The framework does not represent virtual
 * trivia: every sink-supplied piece has non-empty text, so every sink-supplied run has a positive length.
 *
 * <h2>Lifetime</h2>
 * The view is valid only while the receiving {@link TriviaPolicy#trailingLength(TriviaRun)} call is active. Every
 * method throws {@link IllegalStateException} after that call returns or throws. Character sequences already returned
 * by the view remain readable because they refer to immutable source text.
 *
 * <h2>Thread safety</h2>
 * Instances are framework-provided, confined to the thread running the tree sink and not thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see TriviaPolicy
 */
@ApiStatus.NonExtendable
public interface TriviaRun {

    /**
     * Returns the number of consecutive raw trivia pieces.
     *
     * @return a positive piece count
     * @throws IllegalStateException if the policy call has ended
     */
    @Contract(pure = true)
    @Range(from = 1, to = Integer.MAX_VALUE)
    int pieceCount();

    /**
     * Returns one raw trivia kind.
     *
     * @param piece the zero-based piece index
     * @return the trivia kind at {@code piece}
     * @throws IndexOutOfBoundsException if {@code piece} is outside {@code [0, pieceCount())}
     * @throws IllegalStateException if the policy call has ended
     */
    @NotNull
    @Contract(pure = true)
    SyntaxKind kind(@Range(from = 0, to = Integer.MAX_VALUE) final int piece);

    /**
     * Returns one piece's exact source spelling without requiring concatenation of the run.
     *
     * @param piece the zero-based piece index
     * @return a stable non-empty character sequence containing the exact piece text
     * @throws IndexOutOfBoundsException if {@code piece} is outside {@code [0, pieceCount())}
     * @throws IllegalStateException if the policy call has ended
     */
    @NotNull
    @Contract(pure = true)
    CharSequence text(@Range(from = 0, to = Integer.MAX_VALUE) final int piece);

    /**
     * Returns the sum of all piece lengths in UTF-16 code units.
     *
     * @return the positive sum of all piece lengths
     * @throws IllegalStateException if the policy call has ended
     */
    @Contract(pure = true)
    @Range(from = 1, to = Integer.MAX_VALUE)
    int length();

    /**
     * Returns every piece concatenated in source order.
     *
     * <p>The implementation may allocate on first use and cache the result for the active policy call. Policies that
     * only classify kinds should use {@link #text(int)} instead.
     *
     * @return a stable non-empty character sequence containing the complete run
     * @throws IllegalStateException if the policy call has ended
     */
    @NotNull
    @Contract(pure = true)
    CharSequence text();

    /**
     * Returns the parser-recorded kind of the significant token immediately before the run.
     *
     * @return the delivered kind after parser remapping or gluing
     * @throws IllegalStateException if the policy call has ended
     */
    @NotNull
    @Contract(pure = true)
    SyntaxKind previousTokenKind();

    /**
     * Returns the raw buffer kind of the significant token immediately after the run.
     *
     * @return the following raw kind, including the buffer's EOF kind at end of input
     * @throws IllegalStateException if the policy call has ended
     */
    @NotNull
    @Contract(pure = true)
    SyntaxKind nextTokenKind();
}
