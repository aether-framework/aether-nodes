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

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalStateException;

/**
 * Verifies iterative removal of shared record occurrences while retaining atomic identities.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class RecordTreesUnshareTest {

    @Test
    @DisplayName("a tree with distinct identities returns the same root")
    void preservesTreeWithoutSharing() {
        final RecordFixtures.Expr root = new RecordFixtures.Add(
                new RecordFixtures.Num(1), new RecordFixtures.Neg(new RecordFixtures.Num(2)));

        assertThat(RecordFixtures.TREES.unshare(root)).isSameAs(root);
    }

    @Test
    @DisplayName("a repeated leaf record becomes two equal but distinct occurrences")
    void copiesRepeatedLeafRecord() {
        final RecordFixtures.Num shared = new RecordFixtures.Num(1);
        final RecordFixtures.Add root = new RecordFixtures.Add(shared, shared);

        final RecordFixtures.Add result = (RecordFixtures.Add) RecordFixtures.TREES.unshare(root);

        assertThat(result.left()).isSameAs(shared);
        assertThat(result.right()).isNotSameAs(shared);
        assertThat(RecordFixtures.TREES.equal(result.left(), result.right())).isTrue();
        assertThat(RecordFixtures.TREES.traversal().firstShared(result)).isNull();
    }

    @Test
    @DisplayName("a repeated subtree is copied wholly including descendants")
    void copiesWholeRepeatedSubtree() {
        final RecordFixtures.Num descendant = new RecordFixtures.Num(1);
        final RecordFixtures.Neg shared = new RecordFixtures.Neg(descendant);
        final RecordFixtures.Add root = new RecordFixtures.Add(shared, shared);

        final RecordFixtures.Add result = (RecordFixtures.Add) RecordFixtures.TREES.unshare(root);
        final RecordFixtures.Neg first = (RecordFixtures.Neg) result.left();
        final RecordFixtures.Neg second = (RecordFixtures.Neg) result.right();

        assertThat(first).isSameAs(shared);
        assertThat(second).isNotSameAs(shared);
        assertThat(second.operand()).isNotSameAs(descendant);
        assertThat(RecordFixtures.TREES.equal(first, second)).isTrue();
    }

    @Test
    @DisplayName("shared atomic enum nodes remain shared and detectable")
    void retainsSharedAtomicNodes() {
        final RecordFixtures.Add root = new RecordFixtures.Add(
                RecordFixtures.Nil.INSTANCE, RecordFixtures.Nil.INSTANCE);

        final RecordFixtures.Expr result = RecordFixtures.TREES.unshare(root);

        assertThat(result).isSameAs(root);
        assertThat(RecordFixtures.TREES.traversal().firstShared(result)).isSameAs(RecordFixtures.Nil.INSTANCE);
    }

    @Test
    @DisplayName("removes diamond sharing across different depths")
    void removesDiamondSharing() {
        final RecordFixtures.Num shared = new RecordFixtures.Num(1);
        final RecordFixtures.Add root = new RecordFixtures.Add(shared, new RecordFixtures.Neg(shared));

        final RecordFixtures.Add result = (RecordFixtures.Add) RecordFixtures.TREES.unshare(root);
        final RecordFixtures.Neg right = (RecordFixtures.Neg) result.right();

        assertThat(result.left()).isSameAs(shared);
        assertThat(right.operand()).isNotSameAs(shared);
        assertThat(RecordFixtures.TREES.traversal().firstShared(result)).isNull();
    }

    @Test
    @DisplayName("dump and unshare reject a cyclic graph before retaining an unbounded work stack")
    void rejectsCyclicGraph() {
        final java.util.ArrayList<RecordFixtures.Expr> children = new java.util.ArrayList<>();
        final RecordFixtures.Call root = new RecordFixtures.Call(
                "cycle", children, Optional.empty(), new RecordFixtures.Expr[0], RecordFixtures.Op.PLUS);
        children.add(root);

        assertThatIllegalStateException()
                .isThrownBy(() -> RecordFixtures.TREES.dump(root))
                .withMessageContaining("acyclic");
        assertThatIllegalStateException()
                .isThrownBy(() -> RecordFixtures.TREES.unshare(root))
                .withMessageContaining("acyclic");
    }

    @Test
    @DisplayName("removes sharing inside lists and arrays")
    void removesContainerSharing() {
        final RecordFixtures.Num shared = new RecordFixtures.Num(1);
        final RecordFixtures.Call root = new RecordFixtures.Call(
                "f",
                List.of(shared, shared),
                Optional.empty(),
                new RecordFixtures.Expr[]{shared},
                RecordFixtures.Op.PLUS);

        final RecordFixtures.Call result = (RecordFixtures.Call) RecordFixtures.TREES.unshare(root);

        assertThat(result.args().getFirst()).isSameAs(shared);
        assertThat(result.args().get(1)).isNotSameAs(shared);
        assertThat(result.extras()[0]).isNotSameAs(shared);
        assertThat(result.extras()[0]).isNotSameAs(result.args().get(1));
        assertThat(RecordFixtures.TREES.traversal().firstShared(result)).isNull();
    }
}
