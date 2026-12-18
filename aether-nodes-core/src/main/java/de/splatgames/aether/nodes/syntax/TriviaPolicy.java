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

import de.splatgames.aether.nodes.kind.KindSet;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;

import java.util.Objects;

/**
 * Chooses where a lossless tree splits one trivia run between adjacent significant tokens.
 *
 * <h2>Contract</h2>
 * {@link #trailingLength(TriviaRun)} returns a UTF-16 length from the beginning of the run. The prefix becomes trailing
 * trivia of the preceding token and the remainder becomes leading trivia of the following token. A result must be in
 * {@code [0, run.length()]}. An interior result must be a piece boundary or immediately follow {@code '\n'} or
 * {@code '\r'}, and it must never separate {@code '\r'} from a following {@code '\n'}. The tree sink rejects an
 * invalid result with {@link IllegalStateException}. An exception from a policy propagates unchanged and leaves the
 * sink unusable.
 *
 * <!-- @formatter:off -->
 * {@snippet lang=java id=customTriviaPolicy :
 * final TriviaPolicy policy = run -> {
 *     int offset = 0;
 *     for (int piece = 0; piece < run.pieceCount(); piece++) {
 *         if (run.kind(piece).equals(kind(TinyKind.DOC))) {
 *             return offset;
 *         }
 *         offset += run.text(piece).length();
 *     }
 *     return run.length();
 * };
 * final SyntaxTree tree = parse("a /// docs\nb", policy);
 * return tree.root().tokens().get(1).leadingTrivia().stream().map(SyntaxTrivia::text).toList();
 * }
 * <!-- @formatter:on -->
 *
 * <h2>Built-in policies</h2>
 * {@link #sameLine()} applies the usual same-line rule: trivia through the first {@code '\n'}, {@code '\r\n'} or
 * {@code '\r'} trails the previous token and the remainder leads the next token. {@link #sameLine(KindSet)} stops
 * before a selected kind, which keeps documentation comments leading. When a selected line-feed piece completes a
 * cross-piece {@code '\r\n'}, both units lead so a split never separates that terminator. {@link #allLeading()} assigns
 * every run to the following token. Only those three line-terminator spellings are recognized.
 *
 * <h2>Thread safety</h2>
 * Built-in policies are immutable and thread-safe. Application implementations must support the threading model of
 * every sink to which they are supplied. New methods added to this callback interface will have default
 * implementations.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see TriviaRun
 * @see de.splatgames.aether.nodes.syntax.green.GreenTreeSink
 */
@ApiStatus.OverrideOnly
@FunctionalInterface
public interface TriviaPolicy {

    /**
     * Returns the run prefix attached to the preceding token.
     *
     * @param run the temporary non-empty raw-trivia view
     * @return a valid UTF-16 split offset from zero through {@code run.length()}
     * @throws NullPointerException if {@code run} is {@code null} for a built-in policy
     * @throws IllegalArgumentException if {@link #sameLine(KindSet)} receives a run kind from another registry
     */
    int trailingLength(@NotNull final TriviaRun run);

    /**
     * Returns the shared same-line policy.
     *
     * @return the immutable singleton policy
     */
    @NotNull
    @Contract(pure = true)
    static TriviaPolicy sameLine() {
        return TriviaPolicies.SAME_LINE;
    }

    /**
     * Returns a same-line policy that keeps selected trivia kinds leading.
     *
     * <p>An empty set returns the same singleton as {@link #sameLine()}. The immutable set is retained rather than
     * copied. Membership is checked by kind and therefore rejects a run whose kinds belong to another registry.
     *
     * @param neverTrailing trivia kinds that begin the leading suffix before their text is scanned, except that a
     *         selected line feed may be inspected to keep a preceding cross-piece carriage return with its line feed
     * @return the shared same-line policy for an empty set, otherwise an immutable policy retaining the set
     * @throws NullPointerException if {@code neverTrailing} is {@code null}
     */
    @NotNull
    @Contract(pure = true)
    static TriviaPolicy sameLine(@NotNull final KindSet neverTrailing) {
        Objects.requireNonNull(neverTrailing, "neverTrailing");
        return neverTrailing.isEmpty() ? TriviaPolicies.SAME_LINE : new TriviaPolicies.SameLine(neverTrailing);
    }

    /**
     * Returns the shared policy that assigns every trivia run to the following token.
     *
     * @return the immutable singleton policy
     */
    @NotNull
    @Contract(pure = true)
    static TriviaPolicy allLeading() {
        return TriviaPolicies.ALL_LEADING;
    }
}
