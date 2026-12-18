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

package de.splatgames.aether.nodes.ide.structure;

import de.splatgames.aether.nodes.control.Cancellation;
import de.splatgames.aether.nodes.syntax.SyntaxElement;
import de.splatgames.aether.nodes.syntax.SyntaxNode;
import de.splatgames.aether.nodes.syntax.SyntaxToken;
import de.splatgames.aether.nodes.syntax.SyntaxTraversal;
import de.splatgames.aether.nodes.tree.WalkEvent;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayDeque;
import java.util.Objects;

/**
 * Shares a one-pass semantic edge-token walk between folding and symbol derivation.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class NodeRangeWalk {

    /**
     * Prevents construction of the static walker.
     */
    private NodeRangeWalk() {
        throw new AssertionError("no instances");
    }

    /**
     * Visits every syntax node with its first and last descendant token.
     *
     * @param root the syntax root
     * @param cancellation cancellation checked by the traversal every 1,024 events
     * @param visitor the node enter and completed-range visitor
     * @throws NullPointerException if an argument is {@code null}
     * @throws de.splatgames.aether.nodes.control.CancelledException if cancellation is observed
     */
    static void walk(@NotNull final SyntaxNode root,
                     @NotNull final Cancellation cancellation,
                     @NotNull final Visitor visitor) {
        Objects.requireNonNull(root, "root");
        Objects.requireNonNull(cancellation, "cancellation");
        Objects.requireNonNull(visitor, "visitor");
        final ArrayDeque<Frame> stack = new ArrayDeque<>();
        for (final WalkEvent<SyntaxElement> event : SyntaxTraversal.elements()
                .withCancellation(cancellation).events(root)) {
            if (event instanceof WalkEvent.Enter<?> enter) {
                final SyntaxElement element = (SyntaxElement) enter.node();
                if (element instanceof SyntaxNode node) {
                    stack.push(new Frame());
                    visitor.enter(node);
                } else {
                    final SyntaxToken token = (SyntaxToken) element;
                    final Frame frame = stack.peek();
                    if (frame != null) {
                        if (frame.first == null) {
                            frame.first = token;
                        }
                        frame.last = token;
                    }
                }
            } else {
                final SyntaxElement element = (SyntaxElement) ((WalkEvent.Leave<?>) event).node();
                if (element instanceof SyntaxNode node) {
                    final Frame completed = stack.pop();
                    visitor.leave(node, completed.first, completed.last);
                    final Frame parent = stack.peek();
                    if (parent != null) {
                        if (parent.first == null) {
                            parent.first = completed.first;
                        }
                        if (completed.last != null) {
                            parent.last = completed.last;
                        }
                    }
                }
            }
        }
    }

    /**
     * Receives nodes at entry and after their semantic edge tokens are known.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    interface Visitor {

        /**
         * Observes one node before its descendants.
         *
         * @param node the entered node
         */
        void enter(@NotNull final SyntaxNode node);

        /**
         * Observes one node after all descendants.
         *
         * @param node the completed node
         * @param first the first descendant token, or {@code null}
         * @param last the last descendant token, or {@code null}
         */
        void leave(@NotNull final SyntaxNode node,
                   @Nullable final SyntaxToken first,
                   @Nullable final SyntaxToken last);
    }

    /**
     * Accumulates descendant edge tokens for one active node.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class Frame {

        /**
         * First descendant token seen, or {@code null}.
         */
        @Nullable
        private SyntaxToken first;

        /**
         * Last descendant token seen, or {@code null}.
         */
        @Nullable
        private SyntaxToken last;

        /**
         * Creates an empty active-node frame.
         */
        private Frame() {
        }
    }
}
