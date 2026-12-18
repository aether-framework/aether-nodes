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
import de.splatgames.aether.nodes.preprocess.pattern.internal.StructuralEquality;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

import java.util.List;
import java.util.Objects;

/**
 * Represents one significant token or one delimiter group in a token input.
 *
 * <p>Leaf indices and delimiter indices refer to the original {@code TokenInput}. Trivia does not appear in the tree.
 * An unmatched closing delimiter is a leaf. An unclosed opening delimiter is a group whose {@link Group#close()} is
 * {@code -1}. Values are immutable and thread-safe; equality and hashing are structural and iterative at every depth.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see TokenTrees
 */
@ApiStatus.Experimental
public sealed interface TokenTree permits TokenTree.Leaf, TokenTree.Group {

    /**
     * Represents one significant non-opening token by its original input index.
     *
     * @param index the non-negative token-input index
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @ApiStatus.Experimental
    record Leaf(int index) implements TokenTree {

        /**
         * Validates the input index.
         *
         * @throws IllegalArgumentException if {@code index} is negative
         */
        @SuppressWarnings("RequireJavadocComplete")
        public Leaf {
            if (index < 0) {
                throw new IllegalArgumentException("leaf index must be non-negative: " + index);
            }
        }
    }

    /**
     * Represents a real delimiter group or the synthetic root of a token-tree range.
     *
     * <p>The synthetic root has a {@code null} pair and both indices equal to {@code -1}. A real group has a non-null
     * pair and a non-negative opening index. Its closing index is greater than the opening index, or {@code -1} when
     * the opener has no matching closer. The child list is copied and contains no {@code null} elements.
     *
     * @param pair the delimiter pair, or {@code null} for the synthetic root
     * @param open the opening token index, or {@code -1} for the root
     * @param close the closing token index, or {@code -1} for a root or unclosed group
     * @param children the significant children in input order
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @ApiStatus.Experimental
    record Group(@Nullable BracketPair pair,
            int open,
            int close,
            @NotNull @Unmodifiable List<TokenTree> children) implements TokenTree {

        /**
         * Validates delimiter indices and snapshots the child list.
         *
         * @throws NullPointerException if {@code children} or one of its elements is {@code null}
         * @throws IllegalArgumentException if the root or real-group index invariants do not hold
         */
        @SuppressWarnings("RequireJavadocComplete")
        public Group {
            children = List.copyOf(Objects.requireNonNull(children, "children"));
            if (open < -1) {
                throw new IllegalArgumentException("group open index must be at least -1: " + open);
            }
            if (close < -1) {
                throw new IllegalArgumentException("group close index must be at least -1: " + close);
            }
            if (pair == null && (open != -1 || close != -1)) {
                throw new IllegalArgumentException("the root group needs open and close index -1");
            }
            if (pair != null && open == -1) {
                throw new IllegalArgumentException("a delimiter group needs a non-negative open index");
            }
            if (close != -1 && close <= open) {
                throw new IllegalArgumentException(
                        "group close index " + close + " must be greater than open index " + open);
            }
        }

        /**
         * Compares complete tree structure without using the Java call stack.
         *
         * @param other the candidate value
         * @return {@code true} when pair, indices, child order, and every descendant are equal
         */
        @Override
        public boolean equals(@Nullable final Object other) {
            return StructuralEquality.tokenTreeEquals(this, other);
        }

        /**
         * Hashes complete tree structure without using the Java call stack.
         *
         * @return a deterministic structural hash consistent with {@link #equals(Object)}
         */
        @Override
        public int hashCode() {
            return StructuralEquality.tokenTreeHash(this);
        }

        /**
         * Returns a shallow description that never traverses descendants.
         *
         * @return root or delimiter metadata and the direct child count
         */
        @NotNull
        @Override
        public String toString() {
            if (this.pair == null) {
                return "Group[root, " + this.children.size() + " children]";
            }
            return "Group[" + this.pair.open().name() + ".." + this.pair.close().name()
                    + ", open=" + this.open + ", close=" + this.close + ", " + this.children.size() + " children]";
        }
    }
}
