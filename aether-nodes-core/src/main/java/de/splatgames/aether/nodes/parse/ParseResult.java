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

import de.splatgames.aether.nodes.control.Cancellation;
import de.splatgames.aether.nodes.control.CancelledException;
import de.splatgames.aether.nodes.diagnostic.Diagnostic;
import de.splatgames.aether.nodes.diagnostic.DiagnosticException;
import de.splatgames.aether.nodes.diagnostic.DiagnosticList;
import de.splatgames.aether.nodes.diagnostic.report.ErrorReported;
import de.splatgames.aether.nodes.lex.TokenBuffer;
import de.splatgames.aether.nodes.lex.TokenInput;
import de.splatgames.aether.nodes.source.SourceMap;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Range;
import org.jetbrains.annotations.Unmodifiable;

import java.util.List;
import java.util.Objects;

/**
 * Carries one resilient parse's optional value, events, diagnostics and input-completeness classification.
 *
 * <p>Malformed input is represented by diagnostics rather than thrown. {@link #valueOrThrow()} is the explicit
 * fail-fast conversion and throws {@link DiagnosticException} when an error or bug was submitted. Cancellation never
 * produces a result and propagates as {@link CancelledException} from the parsing operation.
 *
 * <h2>Usage</h2>
 * The fail-fast conversion keeps ordinary parse construction diagnostic-first:
 *
 * <!-- @formatter:off -->
 * {@snippet lang=java id=parseValue :
 * final ParseResult<Integer> result = Parsing.parse(
 *         tokens, parser -> parser, parser -> {
 *             while (!parser.atEof()) {
 *                 parser.bump();
 *             }
 *             return parser.position();
 *         });
 * return result.valueOrThrow();
 * }
 * <!-- @formatter:on -->
 *
 * <h2>Diagnostics</h2>
 * {@link #diagnostics()} contains every diagnostic the parser submitted, in submission order, even when the collector's
 * policy dropped it. Lexer diagnostics precede parser diagnostics unless relexing interleaves them by token
 * consumption.
 * Cascade-suppressed parser diagnostics are excluded and available separately through
 * {@link #suppressedDiagnostics()}.
 *
 * <h2>Identity</h2>
 * Instances intentionally use identity equality. Compare {@link #diagnostics()} and {@link ParseEvents#dump()} when a
 * deterministic structural comparison is needed.
 *
 * <h2>Thread safety</h2>
 * Instances are immutable and thread-safe when the retained {@link TokenInput} satisfies its own thread-safety
 * contract. Recorded events may be replayed concurrently into different sinks.
 *
 * @param <T> the grammar result type
 * @author Erik Pförtner
 * @since 0.1.0
 * @see Parsing
 * @see ParseEvents
 */
public final class ParseResult<T> {

    /**
     * Grammar-produced value, absent for tree parsing, null-returning grammars and aborts.
     */
    @Nullable
    private final T value;

    /**
     * Recorded event artifact, absent when parsing used value mode.
     */
    @Nullable
    private final ParseEvents events;

    /**
     * Final token input, including a parser-relexed replacement when applicable.
     */
    @NotNull
    private final TokenInput tokens;

    /**
     * Submitted diagnostics in deterministic order.
     */
    @NotNull
    private final List<Diagnostic> diagnostics;

    /**
     * Cascade-suppressed parser diagnostics in record order.
     */
    @NotNull
    private final List<Diagnostic> suppressedDiagnostics;

    /**
     * Whether submitted diagnostics contain an error or bug severity.
     */
    private final boolean hasErrors;

    /**
     * Last committed collector proof accepted during parsing.
     */
    @Nullable
    private final ErrorReported errorReported;

    /**
     * Input-completeness classification.
     */
    @NotNull
    private final InputStatus status;

    /**
     * Whether a parser resource or grammar failure forced fallback output.
     */
    private final boolean aborted;

    /**
     * Significant-token position reached before finalization or abort.
     */
    private final int endPosition;

    /**
     * Creates one immutable parser-boundary result.
     *
     * @param value the optional grammar value
     * @param events the optional event artifact
     * @param tokens the final token input
     * @param diagnostics submitted diagnostics in order
     * @param suppressedDiagnostics cascade-suppressed diagnostics in order
     * @param errorReported the last committed collector proof
     * @param status the input classification
     * @param aborted whether fallback output was required
     * @param endPosition the stopped significant-token position
     * @throws NullPointerException if {@code tokens}, {@code diagnostics}, {@code suppressedDiagnostics} or
     *         {@code status} is {@code null}
     * @throws IllegalArgumentException if {@code endPosition} is negative
     */
    ParseResult(@Nullable final T value, @Nullable final ParseEvents events, @NotNull final TokenInput tokens,
                @NotNull final List<Diagnostic> diagnostics,
                @NotNull final List<Diagnostic> suppressedDiagnostics,
                @Nullable final ErrorReported errorReported, @NotNull final InputStatus status,
                final boolean aborted, final int endPosition) {
        this.value = value;
        this.events = events;
        this.tokens = Objects.requireNonNull(tokens, "tokens");
        this.diagnostics = List.copyOf(diagnostics);
        this.suppressedDiagnostics = List.copyOf(suppressedDiagnostics);
        this.errorReported = errorReported;
        this.status = Objects.requireNonNull(status, "status");
        this.aborted = aborted;
        if (endPosition < 0) {
            throw new IllegalArgumentException("endPosition must be non-negative: " + endPosition);
        }
        this.endPosition = endPosition;
        boolean containsError = false;
        for (final Diagnostic diagnostic : this.diagnostics) {
            if (diagnostic.severity().isError()) {
                containsError = true;
                break;
            }
        }
        this.hasErrors = containsError;
    }

    /**
     * Returns the grammar-produced value when one exists.
     *
     * @return the value, or {@code null} for tree parsing, a null-returning grammar or an aborted parse
     */
    @Nullable
    @Contract(pure = true)
    public T value() {
        return this.value;
    }

    /**
     * Returns the grammar value or converts diagnostic failure into {@link DiagnosticException}.
     *
     * <p>Source-aware exception rendering uses the token buffer's source map when available. Warnings do not prevent a
     * non-null value from being returned.
     *
     * @return the non-null grammar value
     * @throws DiagnosticException if submitted diagnostics contain an error or bug, or an aborted result violates its
     *         invariant by carrying no such diagnostic
     * @throws IllegalStateException if the grammar produced no value and reported no error
     */
    @NotNull
    public T valueOrThrow() {
        final DiagnosticList list = DiagnosticList.of(this.diagnostics);
        final SourceMap sources = this.tokens instanceof TokenBuffer buffer ? buffer.unit().map() : null;
        list.throwIfErrors(sources);
        if (this.aborted) {
            throw DiagnosticException.of(list, sources);
        }
        if (this.value == null) {
            throw new IllegalStateException("the parse produced no value and reported no error");
        }
        return this.value;
    }

    /**
     * Returns replayable syntax events when event mode was selected.
     *
     * @return the immutable event artifact, or {@code null} for value mode
     */
    @Nullable
    @Contract(pure = true)
    public ParseEvents events() {
        return this.events;
    }

    /**
     * Returns the final token input used by result events and status classification.
     *
     * @return the original input or the last parser-relexed replacement
     */
    @NotNull
    @Contract(pure = true)
    public TokenInput tokens() {
        return this.tokens;
    }

    /**
     * Returns every diagnostic submitted by the parse in deterministic order.
     *
     * @return an unmodifiable snapshot excluding cascade-suppressed parser diagnostics
     */
    @NotNull
    @Contract(pure = true)
    public @Unmodifiable List<Diagnostic> diagnostics() {
        return this.diagnostics;
    }

    /**
     * Returns parser diagnostics hidden by automatic cascade suppression.
     *
     * @return an unmodifiable record-order snapshot
     */
    @NotNull
    @Contract(pure = true)
    public @Unmodifiable List<Diagnostic> suppressedDiagnostics() {
        return this.suppressedDiagnostics;
    }

    /**
     * Reports whether submitted diagnostics contain an error or bug severity.
     *
     * @return {@code true} when {@link #valueOrThrow()} will throw for diagnostics
     */
    @Contract(pure = true)
    public boolean hasErrors() {
        return this.hasErrors;
    }

    /**
     * Returns the last committed error proof accepted by the configured collector.
     *
     * @return the proof, or {@code null} when no effective error was accepted
     */
    @Nullable
    @Contract(pure = true)
    public ErrorReported errorReported() {
        return this.errorReported;
    }

    /**
     * Returns the REPL-oriented input-completeness classification.
     *
     * @return the deterministic classification of submitted diagnostics and significant input
     */
    @NotNull
    @Contract(pure = true)
    public InputStatus status() {
        return this.status;
    }

    /**
     * Reports whether parser failure forced fallback output.
     *
     * <p>Cancellation is not an aborted result; it propagates before any result exists.
     *
     * @return {@code true} for a grammar defect or parser resource failure converted at the boundary
     */
    @Contract(pure = true)
    public boolean aborted() {
        return this.aborted;
    }

    /**
     * Returns the significant-token position reached before finalization or abort.
     *
     * @return a non-negative significant-token index
     */
    @Contract(pure = true)
    public @Range(from = 0, to = Integer.MAX_VALUE) int endPosition() {
        return this.endPosition;
    }

    /**
     * Replays recorded syntax events without cancellation checks.
     *
     * @param <R> the sink result type
     * @param sink the fresh single-use destination
     * @return the non-null sink result
     * @throws NullPointerException if {@code sink} or its finish result is {@code null}
     * @throws IllegalStateException if parsing recorded no events
     * @throws RuntimeException if a sink callback throws
     */
    @NotNull
    public <R> R replay(@NotNull final SyntaxSink<R> sink) {
        Objects.requireNonNull(sink, "sink");
        if (this.events == null) {
            throw new IllegalStateException("this parse recorded no events: use TreeMode.EVENTS");
        }
        return this.events.replay(sink);
    }

    /**
     * Replays recorded syntax events with bounded cooperative cancellation polling.
     *
     * @param <R> the sink result type
     * @param sink the fresh single-use destination
     * @param cancellation the source checked during replay
     * @return the non-null sink result
     * @throws NullPointerException if an argument or the sink's finish result is {@code null}
     * @throws IllegalStateException if parsing recorded no events
     * @throws CancelledException if cancellation is requested
     * @throws RuntimeException if a sink callback throws
     */
    @NotNull
    public <R> R replay(@NotNull final SyntaxSink<R> sink, @NotNull final Cancellation cancellation) {
        Objects.requireNonNull(sink, "sink");
        Objects.requireNonNull(cancellation, "cancellation");
        if (this.events == null) {
            throw new IllegalStateException("this parse recorded no events: use TreeMode.EVENTS");
        }
        return this.events.replay(sink, cancellation);
    }

    /**
     * Returns a bounded deterministic result summary.
     *
     * @return status, diagnostic counts, value presence and end position
     */
    @NotNull
    @Override
    public String toString() {
        return "ParseResult[status=" + this.status + ", diagnostics=" + this.diagnostics.size()
                + ", suppressed=" + this.suppressedDiagnostics.size() + ", value="
                + (this.value == null ? "absent" : "present") + ", endPosition=" + this.endPosition + "]";
    }
}
