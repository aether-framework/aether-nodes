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

import de.splatgames.aether.nodes.tree.WalkEvent;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayDeque;
import java.util.Deque;
import java.util.Iterator;
import java.util.NoSuchElementException;
import java.util.Objects;

/**
 * Supplies independent explicit-stack iterators for red cursor navigation.
 *
 * <p>The shared event engine tracks a node and its next direct child index per depth. Filtering adapters expose node
 * descendants and tokens without recursion or materializing child lists.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class ElementIterators {

    /**
     * Prevents construction of the iterator factory container.
     */
    private ElementIterators() {
        throw new AssertionError("no instances");
    }

    /**
     * Creates a re-iterable nearest-first strict ancestor sequence.
     *
     * @param element the starting element, which is excluded
     * @return a new ancestor iterable
     * @throws NullPointerException if {@code element} is {@code null}
     */
    @NotNull
    static Iterable<SyntaxNode> ancestors(@NotNull final SyntaxElement element) {
        Objects.requireNonNull(element, "element");
        return () -> new AncestorIterator(element.parent());
    }

    /**
     * Creates a re-iterable strict node-preorder sequence.
     *
     * @param root the excluded traversal root
     * @return a new descendant iterable
     * @throws NullPointerException if {@code root} is {@code null}
     */
    @NotNull
    static Iterable<SyntaxNode> descendants(@NotNull final SyntaxNode root) {
        Objects.requireNonNull(root, "root");
        return () -> new DescendantIterator(root);
    }

    /**
     * Creates a re-iterable document-order token sequence.
     *
     * @param root the node whose descendant tokens are visited
     * @return a new token iterable
     * @throws NullPointerException if {@code root} is {@code null}
     */
    @NotNull
    static Iterable<SyntaxToken> descendantTokens(@NotNull final SyntaxNode root) {
        Objects.requireNonNull(root, "root");
        return () -> new TokenIterator(root);
    }

    /**
     * Creates enter and leave events for nodes only.
     *
     * @param root the included node root
     * @return a new node-event iterable
     * @throws NullPointerException if {@code root} is {@code null}
     */
    @NotNull
    static Iterable<WalkEvent<SyntaxNode>> nodeEvents(@NotNull final SyntaxNode root) {
        Objects.requireNonNull(root, "root");
        return () -> new NodeEventIterator(root);
    }

    /**
     * Creates enter and leave events for every node and token.
     *
     * @param root the included node root
     * @return a new element-event iterable
     * @throws NullPointerException if {@code root} is {@code null}
     */
    @NotNull
    static Iterable<WalkEvent<SyntaxElement>> elementEvents(@NotNull final SyntaxNode root) {
        Objects.requireNonNull(root, "root");
        return () -> new ElementEventIterator(root, false);
    }

    /**
     * Walks a parent chain without allocating a complete path.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class AncestorIterator implements Iterator<SyntaxNode> {

        /**
         * Next ancestor to return, or {@code null} after reaching the root's parent.
         */
        @Nullable
        private SyntaxNode next;

        /**
         * Starts at the immediate parent of an element.
         *
         * @param first the first ancestor, or {@code null} for a root
         */
        private AncestorIterator(@Nullable final SyntaxNode first) {
            this.next = first;
        }

        /**
         * Reports whether another ancestor remains.
         *
         * @return {@code true} while the parent chain has an element
         */
        @Override
        public boolean hasNext() {
            return this.next != null;
        }

        /**
         * Returns the current ancestor and advances to its parent.
         *
         * @return the next nearest ancestor
         * @throws NoSuchElementException if the chain is exhausted
         */
        @NotNull
        @Override
        public SyntaxNode next() {
            final SyntaxNode result = this.next;
            if (result == null) {
                throw new NoSuchElementException();
            }
            this.next = result.parent();
            return result;
        }
    }

    /**
     * Stores one entered element and the next child index to inspect.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class EventFrame {

        /**
         * Element represented by the frame.
         */
        @NotNull
        private final SyntaxElement element;

        /**
         * Whether the enter event has already been emitted.
         */
        private boolean entered;

        /**
         * Next direct child index to inspect for a node frame.
         */
        private int nextIndex;

        /**
         * Creates a frame before its enter event.
         *
         * @param element the positioned node or token
         * @throws NullPointerException if {@code element} is {@code null}
         */
        private EventFrame(@NotNull final SyntaxElement element) {
            this.element = Objects.requireNonNull(element, "element");
        }
    }

    /**
     * Emits correctly nested element events and optionally omits all tokens.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class ElementEventIterator implements Iterator<WalkEvent<SyntaxElement>> {

        /**
         * Explicit traversal stack from root to current element.
         */
        @NotNull
        private final Deque<EventFrame> frames = new ArrayDeque<>();

        /**
         * Whether token children are skipped rather than entered.
         */
        private final boolean nodesOnly;

        /**
         * Starts an event traversal at a node root.
         *
         * @param root the included traversal root
         * @param nodesOnly whether token events are omitted
         * @throws NullPointerException if {@code root} is {@code null}
         */
        private ElementEventIterator(@NotNull final SyntaxNode root, final boolean nodesOnly) {
            this.frames.push(new EventFrame(Objects.requireNonNull(root, "root")));
            this.nodesOnly = nodesOnly;
        }

        /**
         * Reports whether an enter or leave event remains.
         *
         * @return {@code true} while a traversal frame remains
         */
        @Override
        public boolean hasNext() {
            return !this.frames.isEmpty();
        }

        /**
         * Produces the next correctly nested enter or leave event.
         *
         * @return the next walk event
         * @throws NoSuchElementException if all events were consumed
         */
        @NotNull
        @Override
        public WalkEvent<SyntaxElement> next() {
            while (!this.frames.isEmpty()) {
                final EventFrame frame = this.frames.peek();
                if (!frame.entered) {
                    frame.entered = true;
                    return new WalkEvent.Enter<>(frame.element);
                }
                if (frame.element instanceof SyntaxToken token) {
                    this.frames.pop();
                    return new WalkEvent.Leave<>(token);
                }
                final SyntaxNode node = (SyntaxNode) frame.element;
                while (frame.nextIndex < node.elementCount()) {
                    final SyntaxElement child = node.element(frame.nextIndex++);
                    if (this.nodesOnly && child instanceof SyntaxToken) {
                        continue;
                    }
                    this.frames.push(new EventFrame(child));
                    break;
                }
                if (this.frames.peek() != frame) {
                    continue;
                }
                this.frames.pop();
                return new WalkEvent.Leave<>(node);
            }
            throw new NoSuchElementException();
        }
    }

    /**
     * Narrows the node-only element engine to typed node events.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class NodeEventIterator implements Iterator<WalkEvent<SyntaxNode>> {

        /**
         * Underlying event engine configured to skip tokens.
         */
        @NotNull
        private final ElementEventIterator events;

        /**
         * Starts a node-only event sequence.
         *
         * @param root the included traversal root
         */
        private NodeEventIterator(@NotNull final SyntaxNode root) {
            this.events = new ElementEventIterator(root, true);
        }

        /**
         * Reports whether a node event remains.
         *
         * @return {@code true} while the underlying engine has an event
         */
        @Override
        public boolean hasNext() {
            return this.events.hasNext();
        }

        /**
         * Recreates the next event with the narrowed node type.
         *
         * @return the next node enter or leave event
         * @throws NoSuchElementException if all events were consumed
         */
        @NotNull
        @Override
        public WalkEvent<SyntaxNode> next() {
            final WalkEvent<SyntaxElement> event = this.events.next();
            final SyntaxNode node = (SyntaxNode) event.node();
            return switch (event) {
                case WalkEvent.Enter<SyntaxElement> _ -> new WalkEvent.Enter<>(node);
                case WalkEvent.Leave<SyntaxElement> _ -> new WalkEvent.Leave<>(node);
            };
        }
    }

    /**
     * Filters node enter events after the root to produce strict preorder descendants.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class DescendantIterator implements Iterator<SyntaxNode> {

        /**
         * Node event source including the root and leave events.
         */
        @NotNull
        private final NodeEventIterator events;

        /**
         * Next descendant prepared by {@link #advance()}.
         */
        @Nullable
        private SyntaxNode next;

        /**
         * Whether the root enter event has been skipped.
         */
        private boolean rootSkipped;

        /**
         * Starts after an excluded node root.
         *
         * @param root the excluded traversal root
         */
        private DescendantIterator(@NotNull final SyntaxNode root) {
            this.events = new NodeEventIterator(root);
            this.advance();
        }

        /**
         * Reports whether another strict descendant remains.
         *
         * @return {@code true} when {@link #next()} can return a node
         */
        @Override
        public boolean hasNext() {
            return this.next != null;
        }

        /**
         * Returns the prepared descendant and advances the event filter.
         *
         * @return the next strict preorder descendant
         * @throws NoSuchElementException if the sequence is exhausted
         */
        @NotNull
        @Override
        public SyntaxNode next() {
            final SyntaxNode result = this.next;
            if (result == null) {
                throw new NoSuchElementException();
            }
            this.advance();
            return result;
        }

        /**
         * Prepares the next node enter event after the excluded root.
         */
        private void advance() {
            this.next = null;
            while (this.events.hasNext()) {
                final WalkEvent<SyntaxNode> event = this.events.next();
                if (event instanceof WalkEvent.Enter<SyntaxNode> enter) {
                    if (!this.rootSkipped) {
                        this.rootSkipped = true;
                    } else {
                        this.next = enter.node();
                        return;
                    }
                }
            }
        }
    }

    /**
     * Filters element enter events to produce document-order descendant tokens.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class TokenIterator implements Iterator<SyntaxToken> {

        /**
         * Element event source including nodes and leave events.
         */
        @NotNull
        private final ElementEventIterator events;

        /**
         * Next token prepared by {@link #advance()}.
         */
        @Nullable
        private SyntaxToken next;

        /**
         * Starts below a node root.
         *
         * @param root the node whose tokens are visited
         */
        private TokenIterator(@NotNull final SyntaxNode root) {
            this.events = new ElementEventIterator(root, false);
            this.advance();
        }

        /**
         * Reports whether another token remains.
         *
         * @return {@code true} when {@link #next()} can return a token
         */
        @Override
        public boolean hasNext() {
            return this.next != null;
        }

        /**
         * Returns the prepared token and advances the event filter.
         *
         * @return the next descendant token
         * @throws NoSuchElementException if the sequence is exhausted
         */
        @NotNull
        @Override
        public SyntaxToken next() {
            final SyntaxToken result = this.next;
            if (result == null) {
                throw new NoSuchElementException();
            }
            this.advance();
            return result;
        }

        /**
         * Prepares the next token enter event.
         */
        private void advance() {
            this.next = null;
            while (this.events.hasNext()) {
                final WalkEvent<SyntaxElement> event = this.events.next();
                if (event instanceof WalkEvent.Enter<SyntaxElement> enter
                        && enter.node() instanceof SyntaxToken token) {
                    this.next = token;
                    return;
                }
            }
        }
    }
}
