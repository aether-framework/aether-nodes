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

import de.splatgames.aether.nodes.kind.BracketPair;
import de.splatgames.aether.nodes.kind.SyntaxKind;
import de.splatgames.aether.nodes.preprocess.pattern.internal.StructuralEquality;
import de.splatgames.aether.nodes.source.Span;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

import java.util.List;
import java.util.Objects;

/**
 * Describes one node of a pattern rule's token-tree matcher.
 *
 * <p>Definition sites are optional diagnostic anchors and do not affect matching. Recursive values copy their child
 * lists and implement structural equality and hashing with explicit stacks, so arbitrary nesting does not consume the
 * Java call stack. All nodes are immutable and thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see MacroRule
 */
@ApiStatus.Experimental
public sealed interface MatcherNode
        permits MatcherNode.Exact, MatcherNode.Bind, MatcherNode.Delimited, MatcherNode.Repeat {

    /**
     * Matches one significant non-delimiter token by kind identity and optional complete spelling.
     *
     * @param kind the required token kind
     * @param text the required spelling, or {@code null} to accept every spelling of the kind
     * @param site the optional definition-time diagnostic anchor
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @ApiStatus.Experimental
    record Exact(@NotNull SyntaxKind kind, @Nullable String text, @Nullable Span site) implements MatcherNode {

        /**
         * Validates the required kind.
         *
         * @throws NullPointerException if {@code kind} is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        public Exact {
            Objects.requireNonNull(kind, "kind");
        }

        /**
         * Creates a kind-only matcher without a definition site.
         *
         * @param kind the required token kind
         * @return a new exact matcher
         * @throws NullPointerException if {@code kind} is {@code null}
         */
        @NotNull
        @Contract(value = "_ -> new", pure = true)
        public static Exact of(@NotNull final SyntaxKind kind) {
            return new Exact(kind, null, null);
        }

        /**
         * Creates a kind-and-spelling matcher without a definition site.
         *
         * @param kind the required token kind
         * @param text the required complete spelling
         * @return a new exact matcher
         * @throws NullPointerException if {@code kind} or {@code text} is {@code null}
         */
        @NotNull
        @Contract(value = "_, _ -> new", pure = true)
        public static Exact of(@NotNull final SyntaxKind kind, @NotNull final String text) {
            return new Exact(kind, Objects.requireNonNull(text, "text"), null);
        }

        /**
         * Returns a bounded kind-and-spelling description.
         *
         * @return a description whose quoted text contains at most 64 UTF-16 code units
         */
        @NotNull
        @Override
        public String toString() {
            if (this.text == null) {
                return "Exact[" + this.kind.name() + ']';
            }
            return "Exact[" + this.kind.name() + " \"" + bounded(this.text) + "\"]";
        }

        /**
         * Truncates text without splitting a surrogate pair.
         *
         * @param value the non-null spelling
         * @return the original value or a bounded prefix followed by an ellipsis
         */
        @NotNull
        private static String bounded(@NotNull final String value) {
            if (value.length() <= 64) {
                return value;
            }
            int end = 64;
            if (Character.isHighSurrogate(value.charAt(end - 1)) && Character.isLowSurrogate(value.charAt(end))) {
                end--;
            }
            return value.substring(0, end) + "…";
        }
    }

    /**
     * Captures a language-defined fragment under one metavariable name.
     *
     * @param name the non-empty name without a dollar sign
     * @param fragment the fragment matcher
     * @param site the optional definition-time diagnostic anchor
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @ApiStatus.Experimental
    record Bind(@NotNull String name, @NotNull Fragment fragment, @Nullable Span site) implements MatcherNode {

        /**
         * Validates the metavariable declaration.
         *
         * @throws NullPointerException if {@code name} or {@code fragment} is {@code null}
         * @throws IllegalArgumentException if {@code name} is empty or contains {@code '$'}
         */
        @SuppressWarnings("RequireJavadocComplete")
        public Bind {
            Objects.requireNonNull(name, "name");
            Objects.requireNonNull(fragment, "fragment");
            if (name.isEmpty()) {
                throw new IllegalArgumentException("metavariable name must not be empty");
            }
            if (name.indexOf('$') >= 0) {
                throw new IllegalArgumentException("metavariable name must not contain '$': " + name);
            }
        }

        /**
         * Creates a fragment binding without a definition site.
         *
         * @param name the non-empty metavariable name
         * @param fragment the fragment matcher
         * @return a new binding node
         * @throws NullPointerException if {@code name} or {@code fragment} is {@code null}
         * @throws IllegalArgumentException if {@code name} is empty or contains {@code '$'}
         */
        @NotNull
        @Contract(value = "_, _ -> new", pure = true)
        public static Bind of(@NotNull final String name, @NotNull final Fragment fragment) {
            return new Bind(name, fragment, null);
        }
    }

    /**
     * Matches one bracketed token-tree group and applies a matcher sequence to its contents.
     *
     * @param pair the required delimiter family, or {@code null} to accept any vocabulary pair
     * @param body the matcher sequence for the group contents
     * @param site the optional definition-time diagnostic anchor
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @ApiStatus.Experimental
    record Delimited(@Nullable BracketPair pair,
            @NotNull @Unmodifiable List<MatcherNode> body,
            @Nullable Span site) implements MatcherNode {

        /**
         * Snapshots the body.
         *
         * @throws NullPointerException if {@code body} or one of its elements is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        public Delimited {
            body = List.copyOf(Objects.requireNonNull(body, "body"));
        }

        /**
         * Creates a delimited matcher without a definition site.
         *
         * @param pair the required pair, or {@code null} for any vocabulary pair
         * @param body the matcher sequence for the contents
         * @return a new delimited matcher
         * @throws NullPointerException if {@code body} or one of its elements is {@code null}
         */
        @NotNull
        @Contract(value = "_, _ -> new", pure = true)
        public static Delimited of(@Nullable final BracketPair pair,
                @NotNull final List<MatcherNode> body) {
            return new Delimited(pair, body, null);
        }

        /**
         * Compares complete recursive matcher structure iteratively.
         *
         * @param other the candidate value
         * @return {@code true} when every matcher field and descendant is equal
         */
        @Override
        public boolean equals(@Nullable final Object other) {
            return StructuralEquality.matcherEquals(this, other);
        }

        /**
         * Hashes complete recursive matcher structure iteratively.
         *
         * @return a deterministic structural hash
         */
        @Override
        public int hashCode() {
            return StructuralEquality.matcherHash(this);
        }

        /**
         * Returns a shallow group description.
         *
         * @return the delimiter family and direct body size
         */
        @NotNull
        @Override
        public String toString() {
            final String delimiter = this.pair == null
                    ? "any"
                    : this.pair.open().name() + ".." + this.pair.close().name();
            return "Delimited[" + delimiter + ", " + this.body.size() + " nodes]";
        }
    }

    /**
     * Repeats a non-empty matcher sequence with an optional exact separator.
     *
     * @param body the non-empty matcher sequence
     * @param separator the exact separator consumed between iterations, or {@code null}
     * @param kind the allowed repetition cardinality
     * @param site the optional definition-time diagnostic anchor
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @ApiStatus.Experimental
    record Repeat(@NotNull @Unmodifiable List<MatcherNode> body,
            @Nullable Exact separator,
            @NotNull RepeatKind kind,
            @Nullable Span site) implements MatcherNode {

        /**
         * Validates repetition progress and cardinality and snapshots the body.
         *
         * @throws NullPointerException if {@code body}, one of its elements, or {@code kind} is {@code null}
         * @throws IllegalArgumentException if the body is empty or a zero-or-one repetition has a separator
         */
        @SuppressWarnings("RequireJavadocComplete")
        public Repeat {
            body = List.copyOf(Objects.requireNonNull(body, "body"));
            Objects.requireNonNull(kind, "kind");
            if (body.isEmpty()) {
                throw new IllegalArgumentException("repetition body must not be empty");
            }
            if (kind == RepeatKind.ZERO_OR_ONE && separator != null) {
                throw new IllegalArgumentException("a zero-or-one repetition takes no separator");
            }
        }

        /**
         * Creates a repetition without a definition site.
         *
         * @param body the non-empty matcher sequence
         * @param separator the exact separator, or {@code null}
         * @param kind the allowed cardinality
         * @return a new repetition matcher
         * @throws NullPointerException if {@code body}, one of its elements, or {@code kind} is {@code null}
         * @throws IllegalArgumentException if the body is empty or a zero-or-one repetition has a separator
         */
        @NotNull
        @Contract(value = "_, _, _ -> new", pure = true)
        public static Repeat of(@NotNull final List<MatcherNode> body,
                @Nullable final Exact separator,
                @NotNull final RepeatKind kind) {
            return new Repeat(body, separator, kind, null);
        }

        /**
         * Compares complete recursive matcher structure iteratively.
         *
         * @param other the candidate value
         * @return {@code true} when every matcher field and descendant is equal
         */
        @Override
        public boolean equals(@Nullable final Object other) {
            return StructuralEquality.matcherEquals(this, other);
        }

        /**
         * Hashes complete recursive matcher structure iteratively.
         *
         * @return a deterministic structural hash
         */
        @Override
        public int hashCode() {
            return StructuralEquality.matcherHash(this);
        }

        /**
         * Returns a shallow repetition description.
         *
         * @return the cardinality, direct body size, and separator presence
         */
        @NotNull
        @Override
        public String toString() {
            return "Repeat[" + this.kind + ", " + this.body.size() + " nodes"
                    + (this.separator == null ? "" : ", separator") + ']';
        }
    }
}
