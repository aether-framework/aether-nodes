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

import de.splatgames.aether.nodes.preprocess.pattern.internal.StructuralEquality;
import de.splatgames.aether.nodes.source.Span;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

import java.util.List;
import java.util.Objects;

/**
 * Describes one operation in a pattern rule's output transcription.
 *
 * <p>Copy indices refer to the rule's definition token input. Variables copy captured invocation ranges. Repetition
 * counts come from the captured variables in the repeated body rather than from a transcriber-side cardinality. Values
 * are immutable and thread-safe; recursive equality and hashing are iterative.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see MacroRule
 */
@ApiStatus.Experimental
public sealed interface TranscriberNode permits TranscriberNode.Copy, TranscriberNode.Var,
        TranscriberNode.RepeatOut, TranscriberNode.DelimitedOut {

    /**
     * Copies significant definition tokens from a half-open token range.
     *
     * @param from the inclusive definition-token index
     * @param to the exclusive definition-token index
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @ApiStatus.Experimental
    record Copy(int from, int to) implements TranscriberNode {

        /**
         * Validates the half-open range.
         *
         * @throws IllegalArgumentException if {@code from} is negative or {@code to < from}
         */
        @SuppressWarnings("RequireJavadocComplete")
        public Copy {
            if (from < 0 || to < from) {
                throw new IllegalArgumentException("invalid definition token range [" + from + ", " + to + ")");
            }
        }
    }

    /**
     * Copies one captured metavariable at the current repetition coordinates.
     *
     * @param name the non-empty metavariable name
     * @param site the optional definition-time diagnostic anchor
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @ApiStatus.Experimental
    record Var(@NotNull String name, @Nullable Span site) implements TranscriberNode {

        /**
         * Validates the metavariable reference.
         *
         * @throws NullPointerException if {@code name} is {@code null}
         * @throws IllegalArgumentException if {@code name} is empty
         */
        @SuppressWarnings("RequireJavadocComplete")
        public Var {
            Objects.requireNonNull(name, "name");
            if (name.isEmpty()) {
                throw new IllegalArgumentException("metavariable name must not be empty");
            }
        }
    }

    /**
     * Repeats a non-empty transcriber sequence using captured binding counts.
     *
     * @param body the non-empty transcriber sequence
     * @param separator the definition-token separator copied between iterations, or {@code null}
     * @param site the optional definition-time diagnostic anchor
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @ApiStatus.Experimental
    record RepeatOut(@NotNull @Unmodifiable List<TranscriberNode> body,
            @Nullable Copy separator,
            @Nullable Span site) implements TranscriberNode {

        /**
         * Validates progress and snapshots the body.
         *
         * @throws NullPointerException if {@code body} or one of its elements is {@code null}
         * @throws IllegalArgumentException if {@code body} is empty
         */
        @SuppressWarnings("RequireJavadocComplete")
        public RepeatOut {
            body = List.copyOf(Objects.requireNonNull(body, "body"));
            if (body.isEmpty()) {
                throw new IllegalArgumentException("repetition body must not be empty");
            }
        }

        /**
         * Compares complete recursive transcriber structure iteratively.
         *
         * @param other the candidate value
         * @return {@code true} when every transcriber field and descendant is equal
         */
        @Override
        public boolean equals(@Nullable final Object other) {
            return StructuralEquality.transcriberEquals(this, other);
        }

        /**
         * Hashes complete recursive transcriber structure iteratively.
         *
         * @return a deterministic structural hash
         */
        @Override
        public int hashCode() {
            return StructuralEquality.transcriberHash(this);
        }

        /**
         * Returns a shallow repetition description.
         *
         * @return the direct body size and separator presence
         */
        @NotNull
        @Override
        public String toString() {
            return "RepeatOut[" + this.body.size() + " nodes"
                    + (this.separator == null ? "" : ", separator") + ']';
        }
    }

    /**
     * Copies a definition delimiter pair around a transcriber sequence.
     *
     * @param open the opening definition-token index
     * @param close the closing definition-token index
     * @param body the transcriber sequence for the group contents
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @ApiStatus.Experimental
    record DelimitedOut(int open,
            int close,
            @NotNull @Unmodifiable List<TranscriberNode> body) implements TranscriberNode {

        /**
         * Validates delimiter indices and snapshots the body.
         *
         * @throws NullPointerException if {@code body} or one of its elements is {@code null}
         * @throws IllegalArgumentException if {@code 0 <= open < close} does not hold
         */
        @SuppressWarnings("RequireJavadocComplete")
        public DelimitedOut {
            body = List.copyOf(Objects.requireNonNull(body, "body"));
            if (open < 0 || close <= open) {
                throw new IllegalArgumentException(
                        "delimiter close index " + close + " must be greater than non-negative open index " + open);
            }
        }

        /**
         * Compares complete recursive transcriber structure iteratively.
         *
         * @param other the candidate value
         * @return {@code true} when every transcriber field and descendant is equal
         */
        @Override
        public boolean equals(@Nullable final Object other) {
            return StructuralEquality.transcriberEquals(this, other);
        }

        /**
         * Hashes complete recursive transcriber structure iteratively.
         *
         * @return a deterministic structural hash
         */
        @Override
        public int hashCode() {
            return StructuralEquality.transcriberHash(this);
        }

        /**
         * Returns a shallow delimited-output description.
         *
         * @return delimiter indices and direct body size
         */
        @NotNull
        @Override
        public String toString() {
            return "DelimitedOut[open=" + this.open + ", close=" + this.close + ", "
                    + this.body.size() + " nodes]";
        }
    }
}
