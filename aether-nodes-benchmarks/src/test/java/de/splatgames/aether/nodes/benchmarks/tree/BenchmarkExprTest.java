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

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies balanced expression generation, evaluation and record-tree metadata.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class BenchmarkExprTest {

    @Test
    @DisplayName("balanced generation retains pinned leaf and first-parent shapes")
    void buildsPinnedShapes() {
        assertAll(
                () -> assertThat(BenchmarkExpr.balanced(0)).isEqualTo(new BenchmarkExpr.Num(1)),
                () -> assertThat(BenchmarkExpr.balanced(1)).isEqualTo(
                        new BenchmarkExpr.Mul(new BenchmarkExpr.Num(1), new BenchmarkExpr.Num(2))));
    }

    @Test
    @DisplayName("generic metadata and hand-written evaluation agree on the balanced family")
    void traversesBalancedTree() {
        final BenchmarkExpr expression = BenchmarkExpr.balanced(4);

        assertAll(
                () -> assertThat(BenchmarkExpr.evaluate(expression)).isEqualTo(744L),
                () -> assertThat(BenchmarkExpr.TREES.traversal().size(expression)).isEqualTo(31),
                () -> assertThat(BenchmarkExpr.TREES.dump(BenchmarkExpr.balanced(1))).isEqualTo("""
                        Mul
                          left: Num(value=1)
                          right: Num(value=2)
                        """));
    }

    @Test
    @DisplayName("balanced generation rejects heights outside zero through twenty")
    void rejectsInvalidHeights() {
        assertAll(
                () -> assertThatIllegalArgumentException().isThrownBy(() -> BenchmarkExpr.balanced(-1))
                        .withMessageContaining("-1"),
                () -> assertThatIllegalArgumentException().isThrownBy(() -> BenchmarkExpr.balanced(21))
                        .withMessageContaining("21"));
    }

    @Test
    @DisplayName("expression construction and evaluation reject null inputs")
    void rejectsNullInputs() {
        assertAll(
                () -> assertThatNullPointerException().isThrownBy(() ->
                        new BenchmarkExpr.Add(null, new BenchmarkExpr.Num(1))).withMessageContaining("left"),
                () -> assertThatNullPointerException().isThrownBy(() ->
                        new BenchmarkExpr.Mul(new BenchmarkExpr.Num(1), null)).withMessageContaining("right"),
                () -> assertThatNullPointerException().isThrownBy(() -> BenchmarkExpr.evaluate(null))
                        .withMessageContaining("expression"));
    }
}
