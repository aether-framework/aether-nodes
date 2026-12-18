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

package de.splatgames.aether.nodes.benchmarks.tree;

import de.splatgames.aether.nodes.tree.RecordTrees;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Range;

import java.lang.invoke.MethodHandles;
import java.util.Objects;

/**
 * Defines the closed record-expression family used by generic tree benchmarks.
 *
 * <p>{@link #balanced(int)} builds complete binary trees iteratively. The hand-written {@link #evaluate(BenchmarkExpr)}
 * baseline uses a recursive pattern switch whose depth is bounded by the generated height of at most 20.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
sealed interface BenchmarkExpr permits BenchmarkExpr.Num, BenchmarkExpr.Add, BenchmarkExpr.Mul {

    /**
     * Generic record-tree operations created with package access to the nested records.
     */
    @NotNull
    RecordTrees<BenchmarkExpr> TREES = RecordTrees.of(BenchmarkExpr.class, MethodHandles.lookup());

    /**
     * Largest balanced-tree height accepted by the deterministic generator.
     */
    int MAX_HEIGHT = 20;

    /**
     * Builds a complete balanced expression tree with numbered leaves.
     *
     * <p>Leaves are {@code Num(1)} through {@code Num(2^height)} from left to right. The first internal level uses
     * multiplication and every higher level uses addition. Height zero returns {@code Num(1)}.
     *
     * @param height the requested edge height from root to leaf
     * @return the generated immutable expression tree
     * @throws IllegalArgumentException if {@code height} is outside {@code 0..20}
     */
    @NotNull
    static BenchmarkExpr balanced(@Range(from = 0, to = MAX_HEIGHT) final int height) {
        if (height < 0 || height > MAX_HEIGHT) {
            throw new IllegalArgumentException("height must be in 0.." + MAX_HEIGHT + ": " + height);
        }
        final int leaves = 1 << height;
        BenchmarkExpr[] level = new BenchmarkExpr[leaves];
        for (int index = 0; index < leaves; index++) {
            level[index] = new Num(index + 1L);
        }
        boolean leafParents = true;
        while (level.length > 1) {
            final BenchmarkExpr[] parents = new BenchmarkExpr[level.length / 2];
            for (int index = 0; index < parents.length; index++) {
                final BenchmarkExpr left = level[index * 2];
                final BenchmarkExpr right = level[index * 2 + 1];
                parents[index] = leafParents ? new Mul(left, right) : new Add(left, right);
            }
            level = parents;
            leafParents = false;
        }
        return level[0];
    }

    /**
     * Evaluates an expression with a hand-written recursive pattern switch.
     *
     * <p>The benchmark passes only trees produced by {@link #balanced(int)}, bounding recursion to 20 levels.
     *
     * @param expression the expression to evaluate
     * @return the arithmetic result with Java {@code long} overflow semantics
     * @throws NullPointerException if {@code expression} is {@code null}
     */
    static long evaluate(@NotNull final BenchmarkExpr expression) {
        Objects.requireNonNull(expression, "expression");
        return switch (expression) {
            case Num(final long value) -> value;
            case Add(final BenchmarkExpr left, final BenchmarkExpr right) -> evaluate(left) + evaluate(right);
            case Mul(final BenchmarkExpr left, final BenchmarkExpr right) -> evaluate(left) * evaluate(right);
        };
    }

    /**
     * Represents a numeric leaf.
     *
     * @param value the leaf value
     * @author Erik Pförtner
     * @since 0.1.0
     */
    record Num(long value) implements BenchmarkExpr {
    }

    /**
     * Represents addition of two child expressions.
     *
     * @param left the left child
     * @param right the right child
     * @author Erik Pförtner
     * @since 0.1.0
     */
    record Add(@NotNull BenchmarkExpr left, @NotNull BenchmarkExpr right) implements BenchmarkExpr {

        /**
         * Rejects null children before the immutable record is constructed.
         *
         * @throws NullPointerException if a child is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        public Add {
            Objects.requireNonNull(left, "left");
            Objects.requireNonNull(right, "right");
        }
    }

    /**
     * Represents multiplication of two child expressions.
     *
     * @param left the left child
     * @param right the right child
     * @author Erik Pförtner
     * @since 0.1.0
     */
    record Mul(@NotNull BenchmarkExpr left, @NotNull BenchmarkExpr right) implements BenchmarkExpr {

        /**
         * Rejects null children before the immutable record is constructed.
         *
         * @throws NullPointerException if a child is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        public Mul {
            Objects.requireNonNull(left, "left");
            Objects.requireNonNull(right, "right");
        }
    }
}
