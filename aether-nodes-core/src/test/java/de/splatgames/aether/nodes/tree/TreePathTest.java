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
import org.jetbrains.annotations.Nullable;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies live path positions, ancestor bounds, snapshots and expiry.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class TreePathTest {

    @Test
    @DisplayName("one live path reports root depth one and depth three positions")
    void reportsPositionsAcrossWalk() {
        final PositionVisitor visitor = new PositionVisitor();

        Traversal.over(TestTrees.SHAPE).walk(TestTrees.canonical(), visitor);

        assertAll(
                () -> assertThat(visitor.observations).containsExactly(
                        "A:0:null:-1:A:A",
                        "B:1:A:0:A:A/B",
                        "G:3:F:0:A:A/C/F/G"),
                () -> assertThat(visitor.samePath).isTrue(),
                () -> assertThat(visitor.savedNames).containsExactly("A", "C", "F", "G"),
                () -> assertThatThrownBy(() -> visitor.retained.depth())
                        .isInstanceOf(IllegalStateException.class)
                        .hasMessage("the walk path is valid only during the visitor callback"));
    }

    @Test
    @DisplayName("ancestor validates negative and over-depth requests during a callback")
    void validatesAncestorRange() {
        final BoundsVisitor visitor = new BoundsVisitor();

        Traversal.over(TestTrees.SHAPE).walk(TestTrees.canonical(), visitor);

        assertThat(visitor.checked).isTrue();
    }

    /**
     * Records selected positions and a path snapshot while checking path identity.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class PositionVisitor implements TreeVisitor<TestTrees.Node> {

        /**
         * Holds selected position summaries.
         */
        @NotNull
        private final List<String> observations = new ArrayList<>();

        /**
         * Holds the snapshot taken at the deepest selected node.
         */
        @NotNull
        private List<String> savedNames = List.of();

        /**
         * Retains the live path beyond the walk for expiry testing.
         */
        @Nullable
        private TreePath<TestTrees.Node> retained;

        /**
         * Tracks whether every callback saw the identical path object.
         */
        private boolean samePath = true;

        /**
         * Records selected path fields and continues.
         *
         * @param node the entered node
         * @param path the current live path
         * @return {@link WalkControl#CONTINUE}
         */
        @NotNull
        @Override
        // The visitor contract promises one live path object for the whole walk.
        @SuppressWarnings("ReferenceEquality")
        public WalkControl enter(@NotNull final TestTrees.Node node,
                @NotNull final TreePath<TestTrees.Node> path) {
            if (this.retained == null) {
                this.retained = path;
            } else {
                this.samePath &= this.retained == path;
            }
            if (node.name().equals("A") || node.name().equals("B") || node.name().equals("G")) {
                final TestTrees.Node parent = path.parent();
                final String parentName = parent == null ? "null" : parent.name();
                final String summary = node.name() + ":" + path.depth() + ":" + parentName + ":"
                        + path.indexInParent() + ":" + path.root().name() + ":"
                        + String.join("/", path.toList().stream().map(TestTrees.Node::name).toList());
                this.observations.add(summary);
            }
            if (node.name().equals("G")) {
                assertAll(
                        () -> assertThat(path.node()).isSameAs(node),
                        () -> assertThat(path.ancestor(0)).isSameAs(node),
                        () -> assertThat(path.ancestor(1).name()).isEqualTo("F"),
                        () -> assertThat(path.ancestor(path.depth()).name()).isEqualTo("A"));
                this.savedNames = path.toList().stream().map(TestTrees.Node::name).toList();
                assertThatThrownBy(() -> path.toList().add(node))
                        .isInstanceOf(UnsupportedOperationException.class);
            }
            return WalkControl.CONTINUE;
        }
    }

    /**
     * Exercises invalid ancestor levels at the deepest canonical node.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class BoundsVisitor implements TreeVisitor<TestTrees.Node> {

        /**
         * Marks that both bound failures were reached.
         */
        private boolean checked;

        /**
         * Checks bounds at node G and stops afterwards.
         *
         * @param node the entered node
         * @param path the current path
         * @return continue until G, then stop
         */
        @NotNull
        @Override
        public WalkControl enter(@NotNull final TestTrees.Node node,
                @NotNull final TreePath<TestTrees.Node> path) {
            if (!node.name().equals("G")) {
                return WalkControl.CONTINUE;
            }
            assertAll(
                    () -> assertThatIllegalArgumentException()
                            .isThrownBy(() -> path.ancestor(-1))
                            .withMessage("levelsUp -1 is outside 0..3"),
                    () -> assertThatIllegalArgumentException()
                            .isThrownBy(() -> path.ancestor(4))
                            .withMessage("levelsUp 4 is outside 0..3"));
            this.checked = true;
            return WalkControl.STOP;
        }
    }
}
