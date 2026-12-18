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
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.Objects;

/**
 * Keeps built-in trivia-policy implementation classes outside the public callback interface.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class TriviaPolicies {

    /**
     * Shared policy implementing the ordinary same-line rule.
     */
    @NotNull
    static final TriviaPolicy SAME_LINE = new SameLine(null);

    /**
     * Shared policy assigning every run to the following token.
     */
    @NotNull
    static final TriviaPolicy ALL_LEADING = new AllLeading();

    /**
     * Prevents construction of the implementation container.
     *
     * @throws AssertionError always
     */
    private TriviaPolicies() {
        throw new AssertionError("no instances");
    }

    /**
     * Scans pieces until a forced-leading kind or first recognized line terminator.
     *
     * <p>When a selected line-feed piece completes a carriage-return piece, the complete CRLF sequence leads rather
     * than producing an invalid split between its units.
     *
     * @param run the live run
     * @param neverTrailing selected kinds that force the suffix to lead, or {@code null}
     * @return a valid same-line split offset
     * @throws NullPointerException if {@code run} is {@code null}
     */
    private static int scan(@NotNull final TriviaRun run, @Nullable final KindSet neverTrailing) {
        Objects.requireNonNull(run, "run");
        int base = 0;
        for (int piece = 0; piece < run.pieceCount(); piece++) {
            if (neverTrailing != null && neverTrailing.contains(run.kind(piece))) {
                return base;
            }
            final CharSequence text = run.text(piece);
            for (int index = 0; index < text.length(); index++) {
                final char unit = text.charAt(index);
                if (unit == '\n') {
                    return base + index + 1;
                }
                if (unit == '\r') {
                    if (index + 1 < text.length()) {
                        return base + index + (text.charAt(index + 1) == '\n' ? 2 : 1);
                    }
                    for (int followingPiece = piece + 1; followingPiece < run.pieceCount(); followingPiece++) {
                        final boolean followingNeverTrailing = neverTrailing != null
                                && neverTrailing.contains(run.kind(followingPiece));
                        final CharSequence following = run.text(followingPiece);
                        if (following.isEmpty()) {
                            continue;
                        }
                        if (following.charAt(0) == '\n') {
                            if (followingNeverTrailing) {
                                return base;
                            }
                            return base + text.length() + 1;
                        }
                        break;
                    }
                    return base + index + 1;
                }
            }
            base += text.length();
        }
        return run.length();
    }

    /**
     * Implements same-line scanning with an optional forced-leading kind set.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    static final class SameLine implements TriviaPolicy {

        /**
         * Kinds that force the suffix to lead, or {@code null} for the ordinary singleton.
         */
        @Nullable
        private final KindSet neverTrailing;

        /**
         * Creates one immutable same-line policy.
         *
         * @param neverTrailing selected leading kinds, or {@code null}
         */
        SameLine(@Nullable final KindSet neverTrailing) {
            this.neverTrailing = neverTrailing;
        }

        /**
         * Finds the first recognized terminator after respecting forced-leading kinds.
         *
         * @param run the temporary non-empty run
         * @return the prefix length attached to the preceding token
         * @throws NullPointerException if {@code run} is {@code null}
         * @throws IllegalArgumentException if a run kind belongs to another registry than the configured set
         */
        @Override
        public int trailingLength(@NotNull final TriviaRun run) {
            return scan(run, this.neverTrailing);
        }

        /**
         * Returns a deterministic factory-style description.
         *
         * @return the factory call representing this policy
         */
        @NotNull
        @Override
        public String toString() {
            return this.neverTrailing == null
                    ? "TriviaPolicy.sameLine()"
                    : "TriviaPolicy.sameLine(" + this.neverTrailing + ")";
        }
    }

    /**
     * Implements the constant zero split without a lambda's unstable hidden-class name.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class AllLeading implements TriviaPolicy {

        /**
         * Creates the stateless singleton implementation.
         */
        private AllLeading() {
        }

        /**
         * Assigns the complete run to the next token.
         *
         * @param run the temporary non-empty run
         * @return zero
         * @throws NullPointerException if {@code run} is {@code null}
         */
        @Override
        public int trailingLength(@NotNull final TriviaRun run) {
            Objects.requireNonNull(run, "run");
            return 0;
        }

        /**
         * Returns a deterministic factory-style description.
         *
         * @return {@code TriviaPolicy.allLeading()}
         */
        @NotNull
        @Override
        public String toString() {
            return "TriviaPolicy.allLeading()";
        }
    }
}
