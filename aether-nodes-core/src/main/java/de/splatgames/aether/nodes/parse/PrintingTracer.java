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

import de.splatgames.aether.nodes.diagnostic.code.DiagnosticCode;
import de.splatgames.aether.nodes.kind.SyntaxKind;
import org.jetbrains.annotations.NotNull;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.lang.StackWalker.StackFrame;
import java.util.Arrays;
import java.util.Objects;
import java.util.Optional;

/**
 * Writes deterministic, line-oriented observations for {@link ParseTracer#printing(Appendable, boolean)}.
 *
 * <p>Indentation follows open event markers. Event indices permit stale markers discarded by a checkpoint rewind to be
 * removed when the next marker opens. Value mode has only the {@code -1} sentinel, so a rewind that discarded open
 * markers may leave later lines over-indented; value mode has no tree whose structure could repair that information.
 * Positions following {@code @} are significant-token positions, never source-text offsets.
 *
 * <p>The mutable marker stack and destination are confined to the parser's thread. A fresh instance is intended for
 * each parse; reusing one appends to the same destination and retains any unfinished indentation state.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see ParseTracer#printing(Appendable, boolean)
 */
final class PrintingTracer implements ParseTracer {

    /**
     * Framework parser package prefix omitted from captured caller frames.
     */
    @NotNull
    private static final String PARSE_PACKAGE_PREFIX = "de.splatgames.aether.nodes.parse.";

    /**
     * Maximum number of stack frames inspected for a grammar caller.
     */
    private static final long METHOD_FRAME_LIMIT = 32L;

    /**
     * Maximum diagnostic message units included before the house ellipsis.
     */
    private static final int MESSAGE_LIMIT = 80;

    /**
     * Destination receiving complete lines synchronously.
     */
    @NotNull
    private final Appendable out;

    /**
     * Whether each line performs a bounded caller stack walk.
     */
    private final boolean methodNames;

    /**
     * Open event indices used to derive indentation and repair rewinds.
     */
    @NotNull
    private final IntStack openMarkers = new IntStack();

    /**
     * Open-marker depth used when event indices are unavailable in value mode.
     */
    private int valueDepth;

    /**
     * Creates a tracer over one destination.
     *
     * @param out the appendable receiving deterministic lines
     * @param methodNames whether lines include the first non-parser caller among 32 frames
     * @throws NullPointerException if {@code out} is {@code null}
     */
    PrintingTracer(@NotNull final Appendable out, final boolean methodNames) {
        this.out = Objects.requireNonNull(out, "out");
        this.methodNames = methodNames;
    }

    /**
     * Writes a kind-classification observation at the current indentation.
     *
     * @param position the significant-token position queried
     * @param kind the observed syntax kind
     * @param recordedExpectation whether the query entered the expected-token set
     * @throws NullPointerException if {@code kind} is {@code null}
     */
    @Override
    public void peek(final int position, @NotNull final SyntaxKind kind, final boolean recordedExpectation) {
        final StringBuilder line = this.line(this.depth()).append("peek @").append(position).append(' ')
                .append(Objects.requireNonNull(kind, "kind").name());
        if (recordedExpectation) {
            line.append(" (expected)");
        }
        this.write(line);
    }

    /**
     * Writes one token-consumption observation at the current indentation.
     *
     * @param position the significant-token position before consumption
     * @param kind the final recorded token kind
     * @param count the number of significant tokens consumed
     * @throws NullPointerException if {@code kind} is {@code null}
     */
    @Override
    public void consume(final int position, @NotNull final SyntaxKind kind, final int count) {
        final StringBuilder line = this.line(this.depth()).append("consume @").append(position).append(' ')
                .append(Objects.requireNonNull(kind, "kind").name());
        if (count != 1) {
            line.append(" x").append(count);
        }
        this.write(line);
    }

    /**
     * Pushes an event marker or increments value depth after writing its opening line.
     *
     * @param eventIndex the START event index, or {@code -1} in value mode
     */
    @Override
    public void open(final int eventIndex) {
        if (eventIndex < 0) {
            final StringBuilder line = this.line(this.valueDepth).append("open");
            this.valueDepth++;
            this.write(line);
            return;
        }
        this.openMarkers.popAtLeast(eventIndex);
        this.openMarkers.push(eventIndex);
        this.write(this.line(this.openMarkers.size() - 1).append("open #").append(eventIndex));
    }

    /**
     * Closes a tracked event marker or decreases value depth before writing completion.
     *
     * @param eventIndex the START event index, or {@code -1} in value mode
     * @param kind the completed node kind
     * @throws NullPointerException if {@code kind} is {@code null}
     */
    @Override
    public void complete(final int eventIndex, @NotNull final SyntaxKind kind) {
        final int depth;
        if (eventIndex < 0) {
            this.valueDepth = Math.max(0, this.valueDepth - 1);
            depth = this.valueDepth;
        } else {
            depth = this.openMarkers.close(eventIndex);
        }
        final StringBuilder line = this.line(depth).append("complete");
        if (eventIndex >= 0) {
            line.append(" #").append(eventIndex);
        }
        line.append(' ').append(Objects.requireNonNull(kind, "kind").name());
        this.write(line);
    }

    /**
     * Pushes the new parent marker and writes the preceding-node relation.
     *
     * @param eventIndex the preceded START event index, or {@code -1} in value mode
     * @param newEventIndex the new parent START event index, or {@code -1} in value mode
     */
    @Override
    public void precede(final int eventIndex, final int newEventIndex) {
        if (newEventIndex < 0) {
            final StringBuilder line = this.line(this.valueDepth).append("precede");
            this.valueDepth++;
            this.write(line);
            return;
        }
        this.openMarkers.popAtLeast(newEventIndex);
        this.openMarkers.push(newEventIndex);
        this.write(this.line(this.openMarkers.size() - 1).append("precede #").append(eventIndex)
                .append(" -> #").append(newEventIndex));
    }

    /**
     * Closes a tracked event marker or decreases value depth before writing abandonment.
     *
     * @param eventIndex the abandoned START event index, or {@code -1} in value mode
     */
    @Override
    public void abandon(final int eventIndex) {
        final int depth;
        if (eventIndex < 0) {
            this.valueDepth = Math.max(0, this.valueDepth - 1);
            depth = this.valueDepth;
        } else {
            depth = this.openMarkers.close(eventIndex);
        }
        final StringBuilder line = this.line(depth).append("abandon");
        if (eventIndex >= 0) {
            line.append(" #").append(eventIndex);
        }
        this.write(line);
    }

    /**
     * Writes one escaped, bounded parser diagnostic observation.
     *
     * @param error the immutable syntax-error table entry
     * @throws NullPointerException if {@code error} is {@code null}
     */
    @Override
    public void error(@NotNull final SyntaxError error) {
        Objects.requireNonNull(error, "error");
        final DiagnosticCode code = error.diagnostic().code();
        final StringBuilder line = this.line(this.depth()).append("error ")
                .append(code == null ? "-" : code.id()).append(" @").append(error.position()).append(' ');
        TokenText.appendQuoted(line, error.diagnostic().message().toPlainString(), MESSAGE_LIMIT);
        if (error.suppressed()) {
            line.append(" [suppressed]");
        }
        this.write(line);
    }

    /**
     * Writes one checkpoint observation without changing indentation.
     *
     * @param position the speculation start position
     */
    @Override
    public void checkpoint(final int position) {
        this.write(this.line(this.depth()).append("checkpoint @").append(position));
    }

    /**
     * Writes one rewind observation; later event-marker opening repairs stale indentation.
     *
     * @param position the restored significant-token position
     */
    @Override
    public void rewind(final int position) {
        this.write(this.line(this.depth()).append("rewind @").append(position));
    }

    /**
     * Returns the active indentation depth for hooks that do not alter marker state.
     *
     * @return the event stack size or value-mode depth
     */
    private int depth() {
        return this.openMarkers.isEmpty() ? this.valueDepth : this.openMarkers.size();
    }

    /**
     * Creates a line builder with two spaces per indentation level.
     *
     * @param depth the non-negative indentation depth
     * @return a new builder containing only indentation
     */
    @NotNull
    private StringBuilder line(final int depth) {
        return new StringBuilder("  ".repeat(depth));
    }

    /**
     * Adds an optional external caller, a literal newline and appends the complete line.
     *
     * @param line the mutable line before caller decoration
     * @throws UncheckedIOException if the destination rejects output
     */
    private void write(@NotNull final StringBuilder line) {
        if (this.methodNames) {
            this.appendMethodName(line);
        }
        try {
            this.out.append(line).append('\n');
        } catch (final IOException exception) {
            throw new UncheckedIOException(exception);
        }
    }

    /**
     * Appends the first caller outside the parser package found among 32 frames.
     *
     * @param line the line receiving an optional bracketed caller
     */
    private void appendMethodName(@NotNull final StringBuilder line) {
        final Optional<StackFrame> caller = StackWalker.getInstance().walk(frames -> frames.limit(METHOD_FRAME_LIMIT)
                .filter(frame -> !frame.getClassName().startsWith(PARSE_PACKAGE_PREFIX))
                .findFirst());
        if (caller.isEmpty()) {
            return;
        }
        final StackFrame frame = caller.get();
        final String className = frame.getClassName();
        final int separator = className.lastIndexOf('.');
        final String simpleName = className.substring(separator + 1);
        line.append(" [").append(simpleName).append('.').append(frame.getMethodName()).append(']');
    }

    /**
     * Stores open event indices with amortized constant-time push and bounded stack scans.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class IntStack {

        /**
         * Initial storage sufficient for ordinary shallow grammars.
         */
        private static final int INITIAL_CAPACITY = 16;

        /**
         * Event indices ordered outermost to innermost.
         */
        @NotNull
        private int[] values = new int[INITIAL_CAPACITY];

        /**
         * Number of live entries in {@link #values}.
         */
        private int size;

        /**
         * Creates an empty event-index stack.
         */
        private IntStack() {
        }

        /**
         * Reports whether no event marker is tracked.
         *
         * @return {@code true} when the size is zero
         */
        private boolean isEmpty() {
            return this.size == 0;
        }

        /**
         * Returns the number of tracked event markers.
         *
         * @return the non-negative stack size
         */
        private int size() {
            return this.size;
        }

        /**
         * Adds one event index, doubling storage when full.
         *
         * @param value the non-negative event index
         */
        private void push(final int value) {
            if (this.size == this.values.length) {
                this.values = Arrays.copyOf(this.values, this.values.length * 2);
            }
            this.values[this.size++] = value;
        }

        /**
         * Removes stale rewound entries whose event indices can be reused.
         *
         * @param threshold the newly observed event index
         */
        private void popAtLeast(final int threshold) {
            while (this.size > 0 && this.values[this.size - 1] >= threshold) {
                this.size--;
            }
        }

        /**
         * Drops a tracked marker and every leaked marker above it without changing the stack when absent.
         *
         * @param value the event index to close
         * @return the indentation depth after a successful close, or the unchanged depth when absent
         */
        private int close(final int value) {
            for (int index = this.size - 1; index >= 0; index--) {
                if (this.values[index] == value) {
                    this.size = index;
                    return this.size;
                }
            }
            return this.size;
        }
    }
}
