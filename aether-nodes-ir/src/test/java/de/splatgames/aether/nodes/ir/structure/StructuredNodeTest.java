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

package de.splatgames.aether.nodes.ir.structure;

import de.splatgames.aether.nodes.ir.cfg.BlockId;
import de.splatgames.aether.nodes.ir.cfg.ValueId;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Verifies the frozen structured node value hierarchy.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class StructuredNodeTest {

    @Test
    @DisplayName("all reference components reject null")
    void rejectsNullComponents() {
        final StructuredNode leaf = new StructuredNode.Unreachable();
        assertThatNullPointerException().isThrownBy(() -> new StructuredNode.Sequence(null));
        assertThatNullPointerException().isThrownBy(() -> new StructuredNode.Block(null, leaf));
        assertThatNullPointerException().isThrownBy(() -> new StructuredNode.Block(new LabelId(0), null));
        assertThatNullPointerException().isThrownBy(() -> new StructuredNode.Loop(null, leaf));
        assertThatNullPointerException().isThrownBy(() -> new StructuredNode.Loop(new LabelId(0), null));
        assertThatNullPointerException().isThrownBy(() -> new StructuredNode.If(null, leaf, leaf));
        assertThatNullPointerException().isThrownBy(() -> new StructuredNode.If(new BlockId(0), null, leaf));
        assertThatNullPointerException().isThrownBy(() -> new StructuredNode.If(new BlockId(0), leaf, null));
        assertThatNullPointerException().isThrownBy(() -> new StructuredNode.Switch(null, null, new LabelId(0)));
        assertThatNullPointerException().isThrownBy(() -> new StructuredNode.Switch(
                null,
                List.of(new LabelId(0)),
                null));
        assertThatNullPointerException().isThrownBy(() -> new StructuredNode.Actions(null));
        assertThatNullPointerException().isThrownBy(() -> new StructuredNode.Branch(null));
        assertThatNullPointerException().isThrownBy(() -> new StructuredNode.Return(null));
        assertThatNullPointerException().isThrownBy(() -> new StructuredNode.Moves(null));
        assertThatNullPointerException().isThrownBy(() -> new StructuredNode.SetDispatch(null, 0));
    }

    @Test
    @DisplayName("list components are copied reject null elements and are unmodifiable")
    void copiesListComponents() {
        final ArrayList<StructuredNode> children = new ArrayList<>();
        children.add(new StructuredNode.Unreachable());
        final StructuredNode.Sequence sequence = new StructuredNode.Sequence(children);
        children.clear();
        assertThat(sequence.children()).hasSize(1);
        assertThatThrownBy(() -> sequence.children().add(new StructuredNode.Unreachable()))
                .isInstanceOf(UnsupportedOperationException.class);

        final ArrayList<LabelId> targets = new ArrayList<>();
        targets.add(new LabelId(0));
        final StructuredNode.Switch switchNode = new StructuredNode.Switch(null, targets, new LabelId(0));
        targets.clear();
        assertThat(switchNode.targets()).containsExactly(new LabelId(0));

        final ArrayList<Move> moves = new ArrayList<>();
        moves.add(new Move(new ValueId(0), new ValueId(1)));
        final StructuredNode.Moves moveNode = new StructuredNode.Moves(moves);
        moves.clear();
        assertThat(moveNode.moves()).hasSize(1);

        final ArrayList<StructuredNode> nullChild = new ArrayList<>();
        nullChild.add(null);
        final ArrayList<LabelId> nullTarget = new ArrayList<>();
        nullTarget.add(null);
        final ArrayList<Move> nullMove = new ArrayList<>();
        nullMove.add(null);
        assertThatNullPointerException().isThrownBy(() -> new StructuredNode.Sequence(nullChild));
        assertThatNullPointerException().isThrownBy(() -> new StructuredNode.Switch(null, nullTarget, new LabelId(0)));
        assertThatNullPointerException().isThrownBy(() -> new StructuredNode.Moves(nullMove));
    }

    @Test
    @DisplayName("switch requires a non-empty list ending in its default")
    void validatesSwitchTargets() {
        assertThatIllegalArgumentException()
                .isThrownBy(() -> new StructuredNode.Switch(null, List.of(), new LabelId(0)))
                .withMessage("switch needs at least one target");
        assertThatIllegalArgumentException()
                .isThrownBy(() -> new StructuredNode.Switch(
                        new BlockId(4),
                        List.of(new LabelId(1), new LabelId(2)),
                        new LabelId(1)))
                .withMessage("default target must be the last target: L1");
    }

    @Test
    @DisplayName("dispatch selector index must not be negative")
    void validatesDispatchIndex() {
        assertThatIllegalArgumentException()
                .isThrownBy(() -> new StructuredNode.SetDispatch(new ValueId(0), -1))
                .withMessage("dispatch index must not be negative: -1");
    }

    @Test
    @DisplayName("every node kind has bounded one-line text")
    void nodeTextIsBoundedAndSingleLine() {
        final StructuredNode leaf = new StructuredNode.Unreachable();
        final ArrayList<LabelId> targets = new ArrayList<>();
        final ArrayList<Move> moves = new ArrayList<>();
        for (int index = 0; index < 1_000; index++) {
            targets.add(new LabelId(index));
            moves.add(new Move(new ValueId(index), new ValueId(index + 1)));
        }
        final List<StructuredNode> nodes = List.of(
                new StructuredNode.Sequence(List.of(leaf)),
                new StructuredNode.Block(new LabelId(0), leaf),
                new StructuredNode.Loop(new LabelId(0), leaf),
                new StructuredNode.If(new BlockId(0), leaf, leaf),
                new StructuredNode.Switch(new BlockId(0), targets, targets.getLast()),
                new StructuredNode.Actions(new BlockId(0)),
                new StructuredNode.Branch(new LabelId(0)),
                new StructuredNode.Return(new BlockId(0)),
                leaf,
                new StructuredNode.Moves(moves),
                new StructuredNode.SetDispatch(new ValueId(4), 2));
        for (final StructuredNode node : nodes) {
            assertThat(node.toString()).doesNotContain("\n", "\r").hasSizeLessThan(200);
        }
        assertThat(nodes.get(0)).hasToString("Sequence[children=1]");
        assertThat(nodes.get(1)).hasToString("Block[label=L0]");
        assertThat(nodes.get(2)).hasToString("Loop[label=L0]");
        assertThat(nodes.get(3)).hasToString("If[block=bb0]");
        assertThat(nodes.get(4).toString()).contains("targets=[L0, L1", "...");
        assertThat(nodes.get(9).toString()).contains("%0 <- %1", "...");
    }

    @Test
    @DisplayName("five-thousand-deep trees compare and hash without using the call stack")
    void deepTreesCompareAndHashIteratively() {
        final StructuredNode first = deepTree(5_000, new StructuredNode.Actions(new BlockId(1)));
        final StructuredNode second = deepTree(5_000, new StructuredNode.Actions(new BlockId(1)));
        final StructuredNode different = deepTree(5_000, new StructuredNode.Actions(new BlockId(2)));

        assertThat(first).isEqualTo(second).hasSameHashCodeAs(second).isNotEqualTo(different);
        assertThat(first.hashCode()).isNotEqualTo(different.hashCode());
    }

    @Test
    @DisplayName("different recursive shapes with equal top-level arity hash apart")
    void distinctShapesHashApart() {
        final StructuredNode action = new StructuredNode.Actions(new BlockId(0));
        final StructuredNode first = new StructuredNode.Sequence(List.of(
                new StructuredNode.Block(new LabelId(0), action)));
        final StructuredNode second = new StructuredNode.Sequence(List.of(
                new StructuredNode.Loop(new LabelId(0), action)));
        assertThat(first).isNotEqualTo(second);
        assertThat(first.hashCode()).isNotEqualTo(second.hashCode());
    }

    /**
     * Wraps a leaf in alternating sequence and block layers.
     *
     * @param depth number of block layers
     * @param leaf deepest node
     * @return the deeply nested tree
     */
    @NotNull
    private static StructuredNode deepTree(final int depth, @NotNull final StructuredNode leaf) {
        StructuredNode node = leaf;
        for (int index = depth - 1; index >= 0; index--) {
            node = new StructuredNode.Block(
                    new LabelId(index),
                    new StructuredNode.Sequence(List.of(node)));
        }
        return node;
    }
}
