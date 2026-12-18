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

package de.splatgames.aether.nodes.syntax;

import de.splatgames.aether.nodes.control.Cancellation;
import de.splatgames.aether.nodes.control.CancelledException;
import de.splatgames.aether.nodes.tree.TreePath;
import de.splatgames.aether.nodes.tree.TreeVisitor;
import de.splatgames.aether.nodes.tree.WalkControl;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatExceptionOfType;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies syntax-node visitor delegation, control flow, live paths and cancellation.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class SyntaxNodeWalkTest {

    @Test
    @DisplayName("continue visits node callbacks in nested document order")
    void continueVisitsEveryNode() {
        final RecordingVisitor visitor = new RecordingVisitor(null, null);

        SyntaxFixtures.config().root().walk(visitor);

        assertThat(visitor.events).containsExactly(
                "enter:FILE", "enter:ENTRY", "enter:VALUE", "leave:VALUE", "leave:ENTRY",
                "enter:ENTRY", "enter:VALUE", "leave:VALUE", "leave:ENTRY", "leave:FILE");
    }

    @Test
    @DisplayName("skip children still leaves while stop omits pending leaves")
    void controlsPreserveTraversalSemantics() {
        final RecordingVisitor skipping = new RecordingVisitor("ENTRY", null);
        final RecordingVisitor stopping = new RecordingVisitor(null, "VALUE");
        final SyntaxNode root = SyntaxFixtures.config().root();

        root.walk(skipping);
        root.walk(stopping);

        assertAll(
                () -> assertThat(skipping.events).containsExactly(
                        "enter:FILE", "enter:ENTRY", "leave:ENTRY", "enter:ENTRY", "leave:ENTRY", "leave:FILE"),
                () -> assertThat(stopping.events).containsExactly("enter:FILE", "enter:ENTRY", "enter:VALUE"));
    }

    @Test
    @DisplayName("the live path contains root through current node during a callback")
    void callbackReceivesCurrentPath() {
        final RecordingVisitor visitor = new RecordingVisitor(null, null);

        SyntaxFixtures.config().root().walk(visitor);

        assertThat(visitor.valuePath).containsExactly("FILE", "ENTRY", "VALUE");
    }

    @Test
    @DisplayName("the short overload is equivalent to explicit no cancellation")
    void shortOverloadUsesNoCancellation() {
        final SyntaxNode root = SyntaxFixtures.config().root();
        final RecordingVisitor shortForm = new RecordingVisitor(null, null);
        final RecordingVisitor explicit = new RecordingVisitor(null, null);

        root.walk(shortForm);
        root.walk(explicit, Cancellation.NONE);

        assertThat(shortForm.events).isEqualTo(explicit.events);
    }

    @Test
    @DisplayName("walk rejects null arguments and observes cancellation on a large tree")
    @SuppressWarnings("NullArgumentForNonNullParameter")
    void rejectsNullAndObservesCancellation() {
        final SyntaxNode root = SyntaxFixtures.deepChain(2_000).root();
        final RecordingVisitor visitor = new RecordingVisitor(null, null);

        assertAll(
                () -> assertThatNullPointerException().isThrownBy(() -> root.walk(null)),
                () -> assertThatNullPointerException().isThrownBy(() -> root.walk(visitor, null)),
                () -> assertThatExceptionOfType(CancelledException.class)
                        .isThrownBy(() -> root.walk(visitor, () -> true)));
    }

    /**
     * Records callbacks and optionally skips or stops at one kind name.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class RecordingVisitor implements TreeVisitor<SyntaxNode> {

        /**
         * Callback events in invocation order.
         */
        @NotNull
        private final List<String> events = new ArrayList<>();

        /**
         * Kind name whose children are skipped, or {@code null}.
         */
        @Nullable
        private final String skip;

        /**
         * Kind name that stops the walk, or {@code null}.
         */
        @Nullable
        private final String stop;

        /**
         * Captured path to the first value node.
         */
        @NotNull
        private final List<String> valuePath = new ArrayList<>();

        /**
         * Configures optional controls by kind name.
         *
         * @param skip the kind to skip, or {@code null}
         * @param stop the kind to stop at, or {@code null}
         */
        private RecordingVisitor(@Nullable final String skip, @Nullable final String stop) {
            this.skip = skip;
            this.stop = stop;
        }

        /**
         * Records entry, captures a path and selects the configured control.
         *
         * @param node the entered node
         * @param path the live path ending at {@code node}
         * @return the configured traversal control
         */
        @NotNull
        @Override
        public WalkControl enter(@NotNull final SyntaxNode node, @NotNull final TreePath<SyntaxNode> path) {
            this.events.add("enter:" + node.kind().name());
            if (this.valuePath.isEmpty() && node.kind().equals(SyntaxFixtures.VALUE)) {
                path.toList().forEach(element -> this.valuePath.add(element.kind().name()));
            }
            if (node.kind().name().equals(this.stop)) {
                return WalkControl.STOP;
            }
            return node.kind().name().equals(this.skip) ? WalkControl.SKIP_CHILDREN : WalkControl.CONTINUE;
        }

        /**
         * Records departure after selected descendants.
         *
         * @param node the node being left
         * @param path the live path ending at {@code node}
         */
        @Override
        public void leave(@NotNull final SyntaxNode node, @NotNull final TreePath<SyntaxNode> path) {
            this.events.add("leave:" + node.kind().name());
        }
    }
}
