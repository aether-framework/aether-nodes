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

import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies bounded cursor moves, live paths, reset and depth-first navigation.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class TreeCursorTest {

    @Test
    @DisplayName("impossible root sibling and parent moves leave all state unchanged")
    void leavesRootUnchangedForImpossibleMoves() {
        final TestTrees.Node root = TestTrees.canonical();
        final TreeCursor<TestTrees.Node> cursor = Traversal.over(TestTrees.SHAPE).cursor(root);
        final TreePath<TestTrees.Node> path = cursor.path();

        assertAll(
                () -> assertThat(cursor.moveToNextSibling()).isFalse(),
                () -> assertThat(cursor.moveToPreviousSibling()).isFalse(),
                () -> assertThat(cursor.moveToParent()).isFalse(),
                () -> assertThat(cursor.current()).isSameAs(root),
                () -> assertThat(path.depth()).isZero(),
                () -> assertThat(path.indexInParent()).isEqualTo(-1));
    }

    @Test
    @DisplayName("leaf and first-child failures preserve the current path")
    void leavesStateUnchangedForLeafAndFirstSibling() {
        final TreeCursor<TestTrees.Node> leaf = Traversal.over(TestTrees.SHAPE).cursor(TestTrees.leaf("leaf"));
        assertThat(leaf.moveToFirstChild()).isFalse();
        assertThat(leaf.moveToLastChild()).isFalse();
        assertThat(leaf.path().depth()).isZero();

        final TreeCursor<TestTrees.Node> cursor = Traversal.over(TestTrees.SHAPE).cursor(TestTrees.canonical());
        cursor.moveToFirstChild();
        final TestTrees.Node first = cursor.current();
        assertThat(cursor.moveToPreviousSibling()).isFalse();
        assertThat(cursor.current()).isSameAs(first);
        assertThat(cursor.path().indexInParent()).isZero();
    }

    @Test
    @DisplayName("first last next previous and parent moves update one stable path")
    void navigatesRelativeMoves() {
        final TestTrees.Node root = TestTrees.canonical();
        final TreeCursor<TestTrees.Node> cursor = Traversal.over(TestTrees.SHAPE).cursor(root);
        final TreePath<TestTrees.Node> path = cursor.path();

        assertThat(cursor.moveToLastChild()).isTrue();
        assertThat(cursor.current().name()).isEqualTo("C");
        assertThat(path.indexInParent()).isEqualTo(1);
        assertThat(cursor.moveToPreviousSibling()).isTrue();
        assertThat(cursor.current().name()).isEqualTo("B");
        assertThat(path.indexInParent()).isZero();
        assertThat(cursor.moveToNextSibling()).isTrue();
        assertThat(cursor.current().name()).isEqualTo("C");
        assertThat(cursor.moveToFirstChild()).isTrue();
        assertThat(cursor.current().name()).isEqualTo("F");
        assertThat(path.depth()).isEqualTo(2);
        assertThat(cursor.moveToParent()).isTrue();

        assertAll(
                () -> assertThat(cursor.current().name()).isEqualTo("C"),
                () -> assertThat(cursor.path()).isSameAs(path),
                () -> assertThat(path.toList()).extracting(TestTrees.Node::name).containsExactly("A", "C"));
    }

    @Test
    @DisplayName("cursor-driven depth-first navigation reproduces preorder")
    void navigatesFullPreorder() {
        final TreeCursor<TestTrees.Node> cursor = Traversal.over(TestTrees.SHAPE).cursor(TestTrees.canonical());
        final List<String> names = new ArrayList<>();

        while (true) {
            names.add(cursor.current().name());
            if (cursor.moveToFirstChild()) {
                continue;
            }
            while (!cursor.moveToNextSibling()) {
                if (!cursor.moveToParent()) {
                    assertThat(names).containsExactly("A", "B", "D", "E", "C", "F", "G");
                    return;
                }
            }
        }
    }

    @Test
    @DisplayName("reset from depth five restores the root and permits a new descent")
    void resetsAndReusesCursor() {
        final TestTrees.Node root = TestTrees.chain(6);
        final TreeCursor<TestTrees.Node> cursor = Traversal.over(TestTrees.SHAPE).cursor(root);
        for (int depth = 0; depth < 5; depth++) {
            assertThat(cursor.moveToFirstChild()).isTrue();
        }
        assertThat(cursor.path().depth()).isEqualTo(5);

        cursor.reset();

        assertAll(
                () -> assertThat(cursor.current()).isSameAs(root),
                () -> assertThat(cursor.path().depth()).isZero(),
                () -> assertThat(cursor.moveToFirstChild()).isTrue(),
                () -> assertThat(cursor.current().name()).isEqualTo("1"));
    }

    @Test
    @DisplayName("cursor string form is bounded and names current class")
    void rendersBoundedSummary() {
        final TreeCursor<TestTrees.Node> cursor = Traversal.over(TestTrees.SHAPE).cursor(TestTrees.canonical());
        cursor.moveToFirstChild();

        assertThat(cursor).hasToString(
                "TreeCursor[depth=1, node=" + TestTrees.Node.class.getName() + "]");
    }
}
