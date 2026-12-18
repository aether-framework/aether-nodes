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

package de.splatgames.aether.nodes.parse;

import de.splatgames.aether.nodes.kind.SyntaxKind;
import de.splatgames.aether.nodes.lex.TokenInput;
import org.jetbrains.annotations.NotNull;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/**
 * Builds application values iteratively behind {@link SyntaxSink#building(TokenInput, NodeFactory)}.
 *
 * <p>Frames retain source ranges independently of surviving values, so factories may drop every token without losing a
 * node's real extent. Completing a child widens its parent after the factory returns.
 *
 * @param <N> the application node and token value type
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class BuildingSink<N> implements SyntaxSink<N> {

    /**
     * Complete token input used for ranges and factory callbacks.
     */
    @NotNull
    private final TokenInput tokens;

    /**
     * Application value factory.
     */
    @NotNull
    private final NodeFactory<N> factory;

    /**
     * Open frames ordered outermost to innermost.
     */
    @NotNull
    private final List<Frame<N>> frames = new ArrayList<>();

    /**
     * Completed top-level values in callback order.
     */
    @NotNull
    private final List<N> roots = new ArrayList<>(1);

    /**
     * Next raw token index used as the insertion point for an empty node.
     */
    private int rawCursor;

    /**
     * Whether {@link #finish()} consumed the sink.
     */
    private boolean finished;

    /**
     * Creates an empty building sink.
     *
     * @param tokens the complete token input
     * @param factory the application value factory
     */
    BuildingSink(@NotNull final TokenInput tokens, @NotNull final NodeFactory<N> factory) {
        this.tokens = tokens;
        this.factory = factory;
    }

    /**
     * Pushes a fresh node frame.
     *
     * @param kind the node kind retained until completion
     * @throws NullPointerException if {@code kind} is {@code null}
     * @throws IllegalStateException if the sink was finished
     */
    @Override
    public void startNode(@NotNull final SyntaxKind kind) {
        this.requireOpen();
        this.frames.add(new Frame<>(Objects.requireNonNull(kind, "kind")));
    }

    /**
     * Creates an optional token child and widens the innermost frame from raw offsets.
     *
     * @param kind the recorded token kind
     * @param firstIndex the first raw token index
     * @param count the consecutive raw token count
     * @throws NullPointerException if {@code kind} is {@code null}
     * @throws IllegalStateException if no node is open or the sink was finished
     */
    @Override
    public void token(@NotNull final SyntaxKind kind, final int firstIndex, final int count) {
        this.requireOpenFrame("token");
        Objects.requireNonNull(kind, "kind");
        final int lastIndex = firstIndex + count - 1;
        final int start = this.tokens.start(firstIndex);
        final int end = this.tokens.end(lastIndex);
        this.rawCursor = lastIndex + 1;
        final Frame<N> frame = this.frames.getLast();
        frame.include(start, end);
        final N value = this.factory.token(this.tokens, kind, firstIndex, count);
        if (value != null) {
            frame.children.add(value);
        }
    }

    /**
     * Advances the raw insertion cursor without adding a child or widening a node.
     *
     * @param index the raw trivia token index
     * @throws IllegalStateException if the sink was finished
     */
    @Override
    public void trivia(final int index) {
        this.requireOpen();
        this.rawCursor = index + 1;
    }

    /**
     * Completes the innermost frame, snapshots its children and appends the value to its parent or root list.
     *
     * @throws NullPointerException if the factory returns {@code null} for a node
     * @throws IllegalStateException if no node is open or the sink was finished
     */
    @Override
    public void finishNode() {
        this.requireOpenFrame("finishNode");
        final Frame<N> frame = this.frames.removeLast();
        if (frame.start < 0) {
            final int insertion = this.insertionOffset();
            frame.start = insertion;
            frame.end = insertion;
        }
        final N node = Objects.requireNonNull(
                this.factory.node(frame.kind, List.copyOf(frame.children), frame.start, frame.end),
                "factory.node(...)");
        if (this.frames.isEmpty()) {
            this.roots.add(node);
        } else {
            final Frame<N> parent = this.frames.getLast();
            parent.children.add(node);
            parent.include(frame.start, frame.end);
        }
    }

    /**
     * Ignores parser error events because record trees retain only values selected by the factory.
     *
     * @param error the immutable error table entry
     * @throws NullPointerException if {@code error} is {@code null}
     * @throws IllegalStateException if the sink was finished
     */
    @Override
    public void error(@NotNull final SyntaxError error) {
        this.requireOpen();
        Objects.requireNonNull(error, "error");
    }

    /**
     * Requires exactly one completed root and consumes the sink.
     *
     * @return the sole root value
     * @throws IllegalStateException if nodes remain open, the root count is not one or the sink was already finished
     */
    @NotNull
    @Override
    public N finish() {
        this.requireOpen();
        this.finished = true;
        if (!this.frames.isEmpty()) {
            throw new IllegalStateException("expected all nodes to be closed, found " + this.frames.size() + " open");
        }
        if (this.roots.size() != 1) {
            throw new IllegalStateException("expected exactly one root node, found " + this.roots.size());
        }
        return this.roots.getFirst();
    }

    /**
     * Returns the zero-width offset at the next raw token or the final token end.
     *
     * @return a valid token-unit offset
     */
    private int insertionOffset() {
        if (this.rawCursor < this.tokens.size()) {
            return this.tokens.start(this.rawCursor);
        }
        return this.tokens.end(this.tokens.size() - 1);
    }

    /**
     * Rejects callbacks after the sink was consumed.
     *
     * @throws IllegalStateException if {@link #finish()} was called
     */
    private void requireOpen() {
        if (this.finished) {
            throw new IllegalStateException("syntax sink already finished");
        }
    }

    /**
     * Requires an open node frame for a structural callback.
     *
     * @param operation the callback name used in the failure message
     * @throws IllegalStateException if no frame is open or the sink was finished
     */
    private void requireOpenFrame(@NotNull final String operation) {
        this.requireOpen();
        if (this.frames.isEmpty()) {
            throw new IllegalStateException(operation + " requires an open node");
        }
    }

    /**
     * Retains one node's children and observed source range.
     *
     * @param <N> the application node and token value type
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class Frame<N> {

        /**
         * Node kind supplied at start.
         */
        @NotNull
        private final SyntaxKind kind;

        /**
         * Surviving children in replay order.
         */
        @NotNull
        private final List<N> children = new ArrayList<>();

        /**
         * Inclusive source offset or minus one before any extent is observed.
         */
        private int start = -1;

        /**
         * Exclusive source offset.
         */
        private int end;

        /**
         * Creates an empty frame for one node kind.
         *
         * @param kind the node kind
         */
        private Frame(@NotNull final SyntaxKind kind) {
            this.kind = kind;
        }

        /**
         * Widens the frame to include one token or completed child range.
         *
         * @param includedStart the inclusive range start
         * @param includedEnd the exclusive range end
         */
        private void include(final int includedStart, final int includedEnd) {
            if (this.start < 0) {
                this.start = includedStart;
            } else {
                this.start = Math.min(this.start, includedStart);
            }
            this.end = Math.max(this.end, includedEnd);
        }
    }
}
