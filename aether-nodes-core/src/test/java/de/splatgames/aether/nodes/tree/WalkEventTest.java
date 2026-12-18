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

import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies frozen event cases, node equivalence and bounded rendering.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class WalkEventTest {

    @Test
    @DisplayName("record node events compare positions by identity")
    void comparesRecordNodesByIdentity() {
        final TestTrees.Node first = TestTrees.leaf("same");
        final TestTrees.Node equal = TestTrees.leaf("same");
        final WalkEvent<TestTrees.Node> firstEnter = new WalkEvent.Enter<>(first);
        final WalkEvent<TestTrees.Node> sameEnter = new WalkEvent.Enter<>(first);
        final WalkEvent<TestTrees.Node> equalEnter = new WalkEvent.Enter<>(equal);

        assertAll(
                () -> assertThat(firstEnter).isEqualTo(sameEnter),
                () -> assertThat(firstEnter.hashCode()).isEqualTo(sameEnter.hashCode()),
                () -> assertThat(firstEnter).isNotEqualTo(equalEnter),
                () -> assertThat(firstEnter).isNotEqualTo(new WalkEvent.Leave<>(first)),
                () -> assertThat(firstEnter.node()).isSameAs(first));
    }

    @Test
    @DisplayName("non-record node events follow value equality")
    void comparesOrdinaryNodesByValue() {
        final String first = new String("same");
        final String equal = new String("same");

        assertThat(new WalkEvent.Enter<>(first)).isEqualTo(new WalkEvent.Enter<>(equal));
        assertThat(new WalkEvent.Leave<>(first)).isEqualTo(new WalkEvent.Leave<>(equal));
    }

    @Test
    @DisplayName("mixed record and ordinary nodes compare by identity in both directions")
    void comparesMixedNodeFormsByIdentity() {
        final MixedNode record = new RecordNode(7);
        final MixedNode ordinary = new OrdinaryNode(7);
        final WalkEvent<MixedNode> recordEnter = new WalkEvent.Enter<>(record);
        final WalkEvent<MixedNode> ordinaryEnter = new WalkEvent.Enter<>(ordinary);
        final WalkEvent<MixedNode> recordLeave = new WalkEvent.Leave<>(record);
        final WalkEvent<MixedNode> ordinaryLeave = new WalkEvent.Leave<>(ordinary);
        final Set<WalkEvent<MixedNode>> events = new HashSet<>();
        events.add(ordinaryEnter);

        assertAll(
                () -> assertThat(recordEnter).isNotEqualTo(ordinaryEnter),
                () -> assertThat(ordinaryEnter).isNotEqualTo(recordEnter),
                () -> assertThat(recordLeave).isNotEqualTo(ordinaryLeave),
                () -> assertThat(ordinaryLeave).isNotEqualTo(recordLeave),
                () -> assertThat(events).doesNotContain(recordEnter));
    }

    @Test
    @DisplayName("event records reject null nodes")
    @SuppressWarnings("NullArgumentForNonNullParameter")
    void rejectsNullNodes() {
        assertAll(
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> new WalkEvent.Enter<>(null))
                        .withMessage("node"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> new WalkEvent.Leave<>(null))
                        .withMessage("node"));
    }

    @Test
    @DisplayName("sealed cases are exactly enter and leave")
    void freezesPermittedCases() {
        final List<Class<?>> permitted = Arrays.asList(WalkEvent.class.getPermittedSubclasses());
        final WalkEvent<String> event = new WalkEvent.Enter<>("x");

        assertAll(
                () -> assertThat(permitted).containsExactlyInAnyOrder(
                        WalkEvent.Enter.class, WalkEvent.Leave.class),
                () -> assertThat(caseName(event)).isEqualTo("enter"));
    }

    @Test
    @DisplayName("rendering a deep record node never invokes its recursive string form")
    void rendersDeepNodeWithoutRecursion() {
        final TestTrees.Node root = TestTrees.chain(100_000);

        assertThat(new WalkEvent.Enter<>(root))
                .hasToString("Enter[node=" + TestTrees.Node.class.getName() + "]");
    }

    /**
     * Represents node forms whose ordinary implementation accepts records of the same value.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private sealed interface MixedNode permits RecordNode, OrdinaryNode {

        /**
         * Returns the node's comparable fixture value.
         *
         * @return the fixture value
         */
        int value();
    }

    /**
     * Represents the record form that requires positional event identity.
     *
     * @param value the comparable fixture value
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record RecordNode(int value) implements MixedNode {
    }

    /**
     * Represents a non-record form that accepts every equal-valued mixed node.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class OrdinaryNode implements MixedNode {

        /**
         * Stores the comparable fixture value.
         */
        private final int value;

        /**
         * Creates an ordinary fixture node with the requested value.
         *
         * @param value the comparable fixture value
         */
        private OrdinaryNode(final int value) {
            this.value = value;
        }

        /**
         * Returns the node's comparable fixture value.
         *
         * @return the fixture value
         */
        @Override
        public int value() {
            return this.value;
        }

        /**
         * Accepts any mixed node with the same fixture value.
         *
         * @param object the candidate mixed node
         * @return whether the candidate exposes the same value
         */
        @Override
        public boolean equals(@Nullable final Object object) {
            return object instanceof MixedNode other && this.value == other.value();
        }

        /**
         * Returns the fixture value hash used by the ordinary node form.
         *
         * @return the fixture value hash
         */
        @Override
        public int hashCode() {
            return this.value;
        }
    }

    /**
     * Compiles an exhaustive switch over the frozen event cases.
     *
     * @param event the event to classify
     * @return the lower-case case name
     */
    @NotNull
    private static String caseName(@NotNull final WalkEvent<String> event) {
        return switch (event) {
            case WalkEvent.Enter<String> ignored -> "enter";
            case WalkEvent.Leave<String> ignored -> "leave";
        };
    }
}
