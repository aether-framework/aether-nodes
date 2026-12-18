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

import de.splatgames.aether.nodes.diagnostic.Diagnostic;
import de.splatgames.aether.nodes.diagnostic.code.DiagnosticCode;
import de.splatgames.aether.nodes.kind.SyntaxKind;
import de.splatgames.aether.nodes.lex.TokenInput;
import de.splatgames.aether.nodes.source.Span;
import org.jetbrains.annotations.NotNull;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/**
 * Produces the deterministic indented representation returned by {@link ParseEvents#dump()}.
 *
 * <p>Node header builders remain in their original line slots while completion appends ranges, avoiding insertion or a
 * recursive tree. Trivia advances the empty-node insertion cursor but does not produce a line.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class DumpSink implements SyntaxSink<String> {

    /**
     * Maximum token spelling included before an ellipsis.
     */
    private static final int TOKEN_EXCERPT_LIMIT = 40;

    /**
     * Complete token input used for offsets and spelling.
     */
    @NotNull
    private final TokenInput tokens;

    /**
     * Lines in final output order.
     */
    @NotNull
    private final List<StringBuilder> lines = new ArrayList<>();

    /**
     * Open node frames ordered outermost to innermost.
     */
    @NotNull
    private final List<Frame> frames = new ArrayList<>();

    /**
     * Next raw index used as the insertion point for empty nodes and locationless errors.
     */
    private int rawCursor;

    /**
     * Whether {@link #finish()} consumed the sink.
     */
    private boolean finished;

    /**
     * Creates an empty dump sink over one token input.
     *
     * @param tokens the complete token input
     */
    DumpSink(@NotNull final TokenInput tokens) {
        this.tokens = tokens;
    }

    /**
     * Adds a node header line and pushes its deferred range frame.
     *
     * @param kind the node kind
     * @throws NullPointerException if {@code kind} is {@code null}
     * @throws IllegalStateException if the sink was finished
     */
    @Override
    public void startNode(@NotNull final SyntaxKind kind) {
        this.requireOpen();
        final StringBuilder header = new StringBuilder(indent(this.frames.size()))
                .append(Objects.requireNonNull(kind, "kind").name());
        this.lines.add(header);
        this.frames.add(new Frame(header));
    }

    /**
     * Adds an escaped token line and widens the innermost node frame.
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
        this.frames.getLast().include(start, end);

        final StringBuilder text = new StringBuilder();
        for (int index = firstIndex; index <= lastIndex; index++) {
            text.append(this.tokens.text(index));
        }
        final StringBuilder line = new StringBuilder(indent(this.frames.size()))
                .append(kind.name()).append('@').append(start).append("..").append(end).append(' ');
        TokenText.appendQuoted(line, text.toString(), TOKEN_EXCERPT_LIMIT);
        this.lines.add(line);
    }

    /**
     * Advances the raw insertion cursor without producing output.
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
     * Adds one diagnostic line at its primary span or the current insertion point.
     *
     * @param error the immutable syntax-error entry
     * @throws NullPointerException if {@code error} is {@code null}
     * @throws IllegalStateException if the sink was finished
     */
    @Override
    public void error(@NotNull final SyntaxError error) {
        this.requireOpen();
        Objects.requireNonNull(error, "error");
        final Diagnostic diagnostic = error.diagnostic();
        final Span anchor = diagnostic.anchorSpan();
        final int start;
        final int end;
        if (anchor == null) {
            start = this.insertionOffset();
            end = start;
        } else {
            start = anchor.start();
            end = anchor.end();
        }
        final DiagnosticCode code = diagnostic.code();
        final StringBuilder line = new StringBuilder(indent(this.frames.size()))
                .append('!').append(code == null ? "-" : code.id())
                .append('@').append(start).append("..").append(end).append(' ');
        TokenText.appendQuoted(line, diagnostic.message().toPlainString(), Integer.MAX_VALUE);
        if (error.suppressed()) {
            line.append(" [suppressed]");
        }
        this.lines.add(line);
    }

    /**
     * Completes the innermost node header and propagates its range to the parent.
     *
     * @throws IllegalStateException if no node is open or the sink was finished
     */
    @Override
    public void finishNode() {
        this.requireOpenFrame("finishNode");
        final Frame frame = this.frames.removeLast();
        if (frame.start < 0) {
            final int insertion = this.insertionOffset();
            frame.start = insertion;
            frame.end = insertion;
        }
        frame.header.append('@').append(frame.start).append("..").append(frame.end);
        if (!this.frames.isEmpty()) {
            this.frames.getLast().include(frame.start, frame.end);
        }
    }

    /**
     * Joins every completed line with a terminating newline and consumes the sink.
     *
     * @return the empty string for no events, otherwise a newline-terminated deterministic dump
     * @throws IllegalStateException if nodes remain open or the sink was already finished
     */
    @NotNull
    @Override
    public String finish() {
        this.requireOpen();
        this.finished = true;
        if (!this.frames.isEmpty()) {
            throw new IllegalStateException("expected all nodes to be closed, found " + this.frames.size() + " open");
        }
        final StringBuilder result = new StringBuilder();
        for (final StringBuilder line : this.lines) {
            result.append(line).append('\n');
        }
        return result.toString();
    }

    /**
     * Returns two spaces per open node depth.
     *
     * @param depth the non-negative node depth
     * @return the indentation prefix
     */
    @NotNull
    private static String indent(final int depth) {
        return "  ".repeat(depth);
    }

    /**
     * Returns the zero-width offset at the next raw token or final token end.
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
     * Rejects callbacks after result construction.
     *
     * @throws IllegalStateException if {@link #finish()} was called
     */
    private void requireOpen() {
        if (this.finished) {
            throw new IllegalStateException("syntax sink already finished");
        }
    }

    /**
     * Requires an open node for a structural callback.
     *
     * @param operation the callback name used in the failure message
     * @throws IllegalStateException if no node is open or the sink was finished
     */
    private void requireOpenFrame(@NotNull final String operation) {
        this.requireOpen();
        if (this.frames.isEmpty()) {
            throw new IllegalStateException(operation + " requires an open node");
        }
    }

    /**
     * Retains one node header until its source range is known.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class Frame {

        /**
         * Header line completed in place when the node closes.
         */
        @NotNull
        private final StringBuilder header;

        /**
         * Inclusive source offset or minus one before any extent is observed.
         */
        private int start = -1;

        /**
         * Exclusive source offset.
         */
        private int end;

        /**
         * Creates a deferred-range frame.
         *
         * @param header the line already occupying its output position
         */
        private Frame(@NotNull final StringBuilder header) {
            this.header = header;
        }

        /**
         * Widens the frame to include one token or completed child.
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
