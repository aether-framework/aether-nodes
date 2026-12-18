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

package de.splatgames.aether.nodes.tree;

import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalStateException;

/**
 * Verifies iterative structural equality and hash consistency across record component shapes.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class RecordTreesEqualityTest {

    @Test
    @DisplayName("independently built equal trees compare equal and have identical stable hashes")
    void comparesEqualTrees() {
        final RecordFixtures.Expr first = tree(2, true, 9);
        final RecordFixtures.Expr second = tree(2, true, 9);

        assertThat(RecordFixtures.TREES.equal(first, second)).isTrue();
        assertThat(RecordFixtures.TREES.hash(first)).isEqualTo(RecordFixtures.TREES.hash(second));
        assertThat(RecordFixtures.TREES.hash(first)).isEqualTo(RecordFixtures.TREES.hash(first));
    }

    @Test
    @DisplayName("detects differing runtime class, leaf, list size, optional presence and array length")
    void detectsStructuralDifferences() {
        final RecordFixtures.Expr baseline = tree(2, true, 9);

        assertThat(RecordFixtures.TREES.equal(baseline, new RecordFixtures.Num(1))).isFalse();
        assertThat(RecordFixtures.TREES.equal(baseline, tree(3, true, 9))).isFalse();
        assertThat(RecordFixtures.TREES.equal(baseline, tree(1, true, 9))).isFalse();
        assertThat(RecordFixtures.TREES.equal(baseline, tree(2, false, 9))).isFalse();
        assertThat(RecordFixtures.TREES.equal(baseline, tree(2, true))).isFalse();
        assertThat(RecordFixtures.TREES.equal(
                new RecordFixtures.Wrap("x"), new RecordFixtures.Wrap(new RecordFixtures.Num(1)))).isFalse();
    }

    @Test
    @DisplayName("identity comparison returns immediately for a cyclic mutable component graph")
    void identityShortcutHandlesCycle() {
        final ArrayList<RecordFixtures.Expr> cyclic = new ArrayList<>();
        final RecordFixtures.Call call = new RecordFixtures.Call(
                "cycle", cyclic, Optional.empty(), new RecordFixtures.Expr[0], RecordFixtures.Op.PLUS);
        cyclic.add(call);

        assertThat(RecordFixtures.TREES.equal(call, call)).isTrue();
    }

    @Test
    @DisplayName("equal and hash propagate unchecked overridden-accessor failures")
    void propagatesUncheckedAccessorFailures() {
        final RecordFixtures.ThrowingAccessor first = new RecordFixtures.ThrowingAccessor(new RecordFixtures.Num(1));
        final RecordFixtures.ThrowingAccessor second = new RecordFixtures.ThrowingAccessor(new RecordFixtures.Num(1));

        assertThatIllegalStateException()
                .isThrownBy(() -> RecordFixtures.TREES.equal(first, second))
                .withMessage("accessor failed");
        assertThatIllegalStateException()
                .isThrownBy(() -> RecordFixtures.TREES.hash(first))
                .withMessage("accessor failed");
    }

    @Test
    @DisplayName("non-identical cyclic graphs are rejected before equality or hashing exhausts heap")
    void rejectsCyclicGraphs() {
        final ArrayList<RecordFixtures.Expr> firstChildren = new ArrayList<>();
        final RecordFixtures.Call first = new RecordFixtures.Call(
                "cycle", firstChildren, Optional.empty(), new RecordFixtures.Expr[0], RecordFixtures.Op.PLUS);
        firstChildren.add(first);
        final ArrayList<RecordFixtures.Expr> secondChildren = new ArrayList<>();
        final RecordFixtures.Call second = new RecordFixtures.Call(
                "cycle", secondChildren, Optional.empty(), new RecordFixtures.Expr[0], RecordFixtures.Op.PLUS);
        secondChildren.add(second);

        assertThatIllegalStateException()
                .isThrownBy(() -> RecordFixtures.TREES.equal(first, second))
                .withMessageContaining("acyclic");
        assertThatIllegalStateException()
                .isThrownBy(() -> RecordFixtures.TREES.hash(first))
                .withMessageContaining("acyclic");
    }

    @Test
    @DisplayName("equal implies equal hashes over a matrix of records, containers and atomic nodes")
    void equalityImpliesEqualHashAcrossFixtureMatrix() {
        final List<RecordFixtures.Expr> values = List.of(
                new RecordFixtures.Num(1),
                new RecordFixtures.Num(1),
                new RecordFixtures.Neg(null),
                new RecordFixtures.Neg(null),
                new RecordFixtures.Call(
                        "f", List.of(new RecordFixtures.Num(1)), Optional.of(RecordFixtures.Nil.INSTANCE),
                        new RecordFixtures.Expr[]{new RecordFixtures.Num(2)}, RecordFixtures.Op.PLUS),
                new RecordFixtures.Call(
                        "f", List.of(new RecordFixtures.Num(1)), Optional.of(RecordFixtures.Nil.INSTANCE),
                        new RecordFixtures.Expr[]{new RecordFixtures.Num(2)}, RecordFixtures.Op.PLUS),
                new RecordFixtures.LeafBox("x", 'x', new int[]{1, 2}),
                new RecordFixtures.LeafBox("x", 'x', new int[]{1, 2}),
                RecordFixtures.Nil.INSTANCE);

        for (final RecordFixtures.Expr first : values) {
            for (final RecordFixtures.Expr second : values) {
                if (RecordFixtures.TREES.equal(first, second)) {
                    assertThat(RecordFixtures.TREES.hash(first))
                            .as("hashes for equal %s and %s", first.getClass(), second.getClass())
                            .isEqualTo(RecordFixtures.TREES.hash(second));
                }
            }
        }
    }

    @Test
    @DisplayName("positive and negative floating zero remain distinct shallow leaf values")
    void distinguishesSignedFloatingZero() {
        final RecordFixtures.Wrap positive = new RecordFixtures.Wrap(Double.valueOf(0.0));
        final RecordFixtures.Wrap negative = new RecordFixtures.Wrap(Double.valueOf(-0.0));

        assertThat(RecordFixtures.TREES.equal(positive, negative)).isFalse();
        assertThat(RecordFixtures.TREES.hash(positive)).isNotEqualTo(RecordFixtures.TREES.hash(negative));
    }

    /**
     * Builds one container-rich call fixture from literal shape controls.
     *
     * @param argumentCount the list child count
     * @param receiver whether an optional child is present
     * @param extras numeric values for the array children
     * @return the call fixture
     */
    @NotNull
    private static RecordFixtures.Expr tree(final int argumentCount,
            final boolean receiver,
            @NotNull final int... extras) {
        final List<RecordFixtures.Expr> arguments = new ArrayList<>();
        for (int index = 0; index < argumentCount; index++) {
            arguments.add(new RecordFixtures.Num(index));
        }
        final RecordFixtures.Expr[] extraNodes = new RecordFixtures.Expr[extras.length];
        for (int index = 0; index < extras.length; index++) {
            extraNodes[index] = new RecordFixtures.Num(extras[index]);
        }
        return new RecordFixtures.Call(
                "f",
                arguments,
                receiver ? Optional.of(new RecordFixtures.Num(5)) : Optional.empty(),
                extraNodes,
                RecordFixtures.Op.PLUS);
    }
}
