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

import java.util.List;
import java.util.Objects;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;

/**
 * Verifies immutable child replacement through a reference rebuild shape.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class RebuildShapeTest {

    /**
     * Implements all rebuild-shape preconditions for the fixture record.
     */
    @NotNull
    private static final RebuildShape<TestTrees.Node> SHAPE = new FixtureRebuildShape();

    @Test
    @DisplayName("withChildren preserves shallow data and uses replacement order")
    void rebuildsNode() {
        final TestTrees.Node original = new TestTrees.Node(
                "P", List.of(TestTrees.leaf("A"), TestTrees.leaf("B")));
        final List<TestTrees.Node> replacements = List.of(TestTrees.leaf("X"), TestTrees.leaf("Y"));

        final TestTrees.Node rebuilt = SHAPE.withChildren(original, replacements);

        assertThat(rebuilt.name()).isEqualTo("P");
        final List<TestTrees.Node> rebuiltChildren = List.copyOf(SHAPE.children(rebuilt));
        assertThat(rebuiltChildren).containsExactlyElementsOf(replacements);
        assertThat(original.children()).extracting(TestTrees.Node::name).containsExactly("A", "B");
    }

    @Test
    @DisplayName("withChildren rejects mismatched sizes and null arguments")
    @SuppressWarnings("NullArgumentForNonNullParameter")
    void validatesReplacement() {
        final TestTrees.Node original = new TestTrees.Node("P", List.of(TestTrees.leaf("A")));

        assertThatIllegalArgumentException()
                .isThrownBy(() -> SHAPE.withChildren(original, List.of()))
                .withMessage("replacement child count differs");
        assertThatNullPointerException().isThrownBy(() -> SHAPE.withChildren(null, List.of()));
        assertThatNullPointerException().isThrownBy(() -> SHAPE.withChildren(original, null));
    }

    /**
     * Implements the rebuild contract for immutable fixture records.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class FixtureRebuildShape implements RebuildShape<TestTrees.Node> {

        /**
         * Returns fixture children.
         *
         * @param node the fixture node
         * @return its immutable children
         */
        @NotNull
        @Override
        public List<TestTrees.Node> children(@NotNull final TestTrees.Node node) {
            return Objects.requireNonNull(node, "node").children();
        }

        /**
         * Copies a fixture node after validating child count and null elements.
         *
         * @param node the original node
         * @param children the replacement children
         * @return the rebuilt node
         */
        @NotNull
        @Override
        public TestTrees.Node withChildren(@NotNull final TestTrees.Node node,
                @NotNull final List<? extends TestTrees.Node> children) {
            Objects.requireNonNull(node, "node");
            Objects.requireNonNull(children, "children");
            if (children.size() != node.children().size()) {
                throw new IllegalArgumentException("replacement child count differs");
            }
            return new TestTrees.Node(node.name(), List.copyOf(children));
        }
    }
}
