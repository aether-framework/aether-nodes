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
import de.splatgames.aether.nodes.tree.Traversal;
import de.splatgames.aether.nodes.tree.TreeShape;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;

/**
 * Verifies structured function metadata and shared tree shape.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class StructuredFunctionTest {

    @Test
    @DisplayName("accessors retain root dispatch local labels and split count")
    void retainsMetadata() {
        final StructuredNode root = new StructuredNode.Unreachable();
        final ValueId dispatch = new ValueId(42);
        final StructuredFunction function = new StructuredFunction(root, dispatch, 3, 2);
        assertThat(function.root()).isSameAs(root);
        assertThat(function.dispatchLocal()).isEqualTo(dispatch);
        assertThat(function.labelCount()).isEqualTo(3);
        assertThat(function.splitBlocks()).isEqualTo(2);
    }

    @Test
    @DisplayName("constructor rejects null root and negative counters")
    void validatesConstruction() {
        assertThatNullPointerException().isThrownBy(() -> new StructuredFunction(null, null, 0, 0));
        assertThatIllegalArgumentException()
                .isThrownBy(() -> new StructuredFunction(new StructuredNode.Unreachable(), null, -1, 0))
                .withMessageContaining("labelCount");
        assertThatIllegalArgumentException()
                .isThrownBy(() -> new StructuredFunction(new StructuredNode.Unreachable(), null, 0, -1))
                .withMessageContaining("splitBlocks");
    }

    @Test
    @DisplayName("shared shape exposes recursive children and treats seven kinds as leaves")
    @SuppressWarnings("NullArgumentForNonNullParameter")
    void shapeExposesChildren() {
        final StructuredNode first = new StructuredNode.Actions(new BlockId(1));
        final StructuredNode second = new StructuredNode.Return(new BlockId(2));
        final StructuredNode.Sequence sequence = new StructuredNode.Sequence(List.of(first, second));
        final StructuredNode.Block block = new StructuredNode.Block(new LabelId(0), first);
        final StructuredNode.Loop loop = new StructuredNode.Loop(new LabelId(1), second);
        final StructuredNode.If conditional = new StructuredNode.If(new BlockId(0), first, second);
        final TreeShape<StructuredNode> shape = StructuredFunction.shape();

        assertThat(shape.children(sequence)).isEqualTo(List.of(first, second));
        assertThat(shape.children(block)).isEqualTo(List.of(first));
        assertThat(shape.children(loop)).isEqualTo(List.of(second));
        assertThat(shape.children(conditional)).isEqualTo(List.of(first, second));
        assertThat(shape.children(new StructuredNode.Switch(
                null,
                List.of(new LabelId(0)),
                new LabelId(0)))).isEmpty();
        assertThat(shape.children(first)).isEmpty();
        assertThat(shape.children(new StructuredNode.Branch(new LabelId(0)))).isEmpty();
        assertThat(shape.children(second)).isEmpty();
        assertThat(shape.children(new StructuredNode.Unreachable())).isEmpty();
        assertThat(shape.children(new StructuredNode.Moves(List.of()))).isEmpty();
        assertThat(shape.children(new StructuredNode.SetDispatch(new ValueId(3), 0))).isEmpty();
        assertThat(StructuredFunction.shape()).isSameAs(shape);
        assertThatNullPointerException().isThrownBy(() -> shape.children(null)).withMessage("node");
    }

    @Test
    @DisplayName("summary text is bounded and does not render the root")
    void textSummarizesMetadataOnly() {
        final StructuredNode root = new StructuredNode.Sequence(List.of(
                new StructuredNode.Actions(new BlockId(99))));
        final StructuredFunction function = new StructuredFunction(root, null, 12, 4);
        assertThat(function)
                .hasToString("StructuredFunction[labels=12, split=4, dispatch=none]");
        assertThat(function.toString()).doesNotContain("bb99", "Sequence");
    }

    @Test
    @DisplayName("traversal walks a five-thousand-deep tree without stack overflow")
    void traversalHandlesDeepTree() {
        StructuredNode root = new StructuredNode.Unreachable();
        for (int index = 0; index < 5_000; index++) {
            root = new StructuredNode.Block(new LabelId(index), root);
        }
        assertThat(Traversal.over(StructuredFunction.shape()).size(root)).isEqualTo(5_001);
    }
}
