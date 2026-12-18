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

package de.splatgames.aether.nodes.maven.plugin;

import org.apache.maven.plugin.logging.Log;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.Objects;

/**
 * Adapts an appendable driver stream to complete Maven log lines.
 *
 * <p>LF, CRLF, and lone CR terminate lines; a CR at the end of one append and an LF at the start of the next form one
 * terminator. Empty lines are dropped. Diagnostic streams use {@link DiagnosticLines}; standard output is always logged
 * at information level. A final partial line is emitted by {@link #finish()}.
 *
 * <p>The adapter is mutable and confined to the thread that calls the compiler driver. Work is linear in appended text.
 * Lines intentionally have no length cap because the driver owns human-format output. A runtime failure from Maven's
 * log propagates to the driver destination adapter.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class LogLineWriter implements Appendable {

    /**
     * Stores the Maven destination.
     */
    @NotNull
    private final Log log;

    /**
     * Selects diagnostic severity classification instead of information-only output.
     */
    private final boolean diagnostics;

    /**
     * Buffers the current unterminated line.
     */
    @NotNull
    private final StringBuilder line = new StringBuilder();

    /**
     * Remembers a CR so an LF in the next append is consumed as the same terminator.
     */
    private boolean pendingCarriageReturn;

    /**
     * Prevents writes after the final partial line has been emitted.
     */
    private boolean finished;

    /**
     * Creates a line adapter for one driver stream.
     *
     * @param log Maven log destination
     * @param diagnostics whether short diagnostic labels control log levels
     * @throws NullPointerException if {@code log} is {@code null}
     */
    LogLineWriter(@NotNull final Log log, final boolean diagnostics) {
        this.log = Objects.requireNonNull(log, "log");
        this.diagnostics = diagnostics;
    }

    /**
     * Appends a character sequence, using {@code "null"} for a null reference.
     *
     * @param text text to split into log lines, or {@code null}
     * @return this writer
     * @throws IllegalStateException if {@link #finish()} has completed
     */
    @NotNull
    @Override
    public LogLineWriter append(@Nullable final CharSequence text) {
        final CharSequence actual = text == null ? "null" : text;
        return this.append(actual, 0, actual.length());
    }

    /**
     * Appends a character-sequence range, using {@code "null"} for a null reference.
     *
     * @param text source text, or {@code null}
     * @param start inclusive source index
     * @param end exclusive source index
     * @return this writer
     * @throws IndexOutOfBoundsException if the range is invalid for the effective source text
     * @throws IllegalStateException if {@link #finish()} has completed
     */
    @NotNull
    @Override
    public LogLineWriter append(@Nullable final CharSequence text, final int start, final int end) {
        this.requireOpen();
        final CharSequence actual = text == null ? "null" : text;
        Objects.checkFromToIndex(start, end, actual.length());
        for (int index = start; index < end; index++) {
            this.accept(actual.charAt(index));
        }
        return this;
    }

    /**
     * Appends one character to the current stream.
     *
     * @param value character to append
     * @return this writer
     * @throws IllegalStateException if {@link #finish()} has completed
     */
    @NotNull
    @Override
    public LogLineWriter append(final char value) {
        this.requireOpen();
        this.accept(value);
        return this;
    }

    /**
     * Emits one pending partial line and closes the adapter to further appends.
     *
     * <p>Repeated calls are no-ops. A pending CR already emitted its preceding line and produces no additional output.
     */
    void finish() {
        if (this.finished) {
            return;
        }
        if (!this.line.isEmpty()) {
            this.emitLine();
        }
        this.pendingCarriageReturn = false;
        this.finished = true;
    }

    /**
     * Accepts one character while preserving a CRLF split across append calls.
     *
     * @param value next character
     */
    private void accept(final char value) {
        if (this.pendingCarriageReturn) {
            this.pendingCarriageReturn = false;
            if (value == '\n') {
                return;
            }
        }
        if (value == '\r') {
            this.emitLine();
            this.pendingCarriageReturn = true;
        } else if (value == '\n') {
            this.emitLine();
        } else {
            this.line.append(value);
        }
    }

    /**
     * Emits and clears the current line unless it is empty.
     */
    private void emitLine() {
        if (this.line.isEmpty()) {
            return;
        }
        final String text = this.line.toString();
        this.line.setLength(0);
        if (!this.diagnostics) {
            this.log.info(text);
            return;
        }
        switch (DiagnosticLines.classify(text)) {
            case ERROR -> this.log.error(text);
            case WARN -> this.log.warn(text);
            case INFO -> this.log.info(text);
        }
    }

    /**
     * Rejects writes after the driver stream has been finalized.
     *
     * @throws IllegalStateException if the writer is finished
     */
    private void requireOpen() {
        if (this.finished) {
            throw new IllegalStateException("log line writer is finished");
        }
    }
}
