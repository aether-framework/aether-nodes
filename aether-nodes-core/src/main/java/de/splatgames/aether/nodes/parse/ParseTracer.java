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
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Range;

import java.io.UncheckedIOException;
import java.util.Objects;

/**
 * Observes parser cursor, marker and diagnostic activity without changing parsing semantics.
 *
 * <p>Every hook is a default no-op so implementations may override only the observations they need and later framework
 * versions may add hooks compatibly. A tracer is called synchronously on the parser's thread. An exception thrown by a
 * tracer propagates unchanged and aborts the caller's operation.
 *
 * <p>Event indices are non-negative in {@link TreeMode#EVENTS} and {@code -1} in {@link TreeMode#NONE}. A peek reports
 * whether the query contributes to the expected-token set: direct current-position classification does, while heuristic
 * and nonzero-lookahead probes do not.
 *
 * <!-- @formatter:off -->
 * {@snippet lang=java id=traceParse :
 * final StringBuilder trace = new StringBuilder();
 * final ParseTracer tracer = new TextTracer(trace);
 * final ParseOptions options = ParseOptions.tree().withTracer(tracer);
 * final Parser parser = Parser.create(tokens, options, Diagnostics.create());
 * final Marker root = parser.open();
 * parser.bump();
 * root.complete(kind(TinyKind.ROOT));
 * parser.finish();
 * return trace.toString();
 * }
 * <!-- @formatter:on -->
 *
 * <h2>Thread safety</h2>
 * A tracer is confined to its parser's thread. Implementations need no synchronization unless they publish observations
 * to another thread themselves.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see ParseOptions#withTracer(ParseTracer)
 */
@ApiStatus.OverrideOnly
public interface ParseTracer {

    /**
     * Creates a human-readable line tracer for parser debugging.
     *
     * <p>Each callback writes one line terminated by a literal {@code \n}. Indentation follows open markers. Event mode
     * repairs indentation after checkpoint rewinds when an event index is reused. Value mode has no event indices, so
     * a rewind that discards open markers may leave later lines over-indented. Positions following {@code @} are
     * significant-token positions, not source offsets. The exact debugging text is not a stable serialization format.
     *
     * <p>When {@code methodNames} is true, each callback performs a bounded stack walk and appends the first caller
     * outside the parser package. This option is intended for small debugging inputs. The returned tracer is confined
     * to its parser's thread; a fresh tracer per parse avoids retaining unfinished indentation state.
     *
     * <!-- @formatter:off -->
     * {@snippet lang=java id=printingTracer :
     * final StringBuilder trace = new StringBuilder();
     * final ParseOptions options = ParseOptions.tree()
     *         .withTracer(ParseTracer.printing(trace, false));
     * final ParseResult<Void> result = Parsing.parseTree(
     *         tokens("x"), kind(SnippetKind.ROOT), options, Diagnostics.create(),
     *         parser -> parser, parser -> parser.expect(kind(SnippetKind.IDENT)));
     * if (result.events() == null) {
     *     throw new IllegalStateException("tree parse did not produce events");
     * }
     * return trace.toString();
     * }
     * <!-- @formatter:on -->
     *
     * @param out the appendable receiving trace lines synchronously
     * @param methodNames whether each line includes the first non-parser caller among 32 stack frames
     * @return a new mutable tracer writing to {@code out}
     * @throws NullPointerException if {@code out} is {@code null}
     * @throws UncheckedIOException from a callback if {@code out} throws {@link java.io.IOException}
     */
    @NotNull
    @Contract(value = "_, _ -> new", pure = true)
    static ParseTracer printing(@NotNull final Appendable out, final boolean methodNames) {
        Objects.requireNonNull(out, "out");
        return new PrintingTracer(out, methodNames);
    }

    /**
     * Observes one fuel-burning kind classification query.
     *
     * @param position the absolute significant-token position queried
     * @param kind the kind found, with lookahead past the input clamped to EOF
     * @param recordedExpectation whether the query contributes to expected-token reporting
     */
    default void peek(final int position, @NotNull final SyntaxKind kind, final boolean recordedExpectation) {
    }

    /**
     * Observes successful significant-token consumption after the cursor advanced.
     *
     * @param position the significant position before consumption
     * @param kind the final recorded kind after remapping or gluing
     * @param count the number of significant tokens consumed
     */
    default void consume(final int position, @NotNull final SyntaxKind kind,
                         @Range(from = 1, to = 8) final int count) {
    }

    /**
     * Observes replacement of the parser's token input after relexing.
     *
     * <p>The callback runs after the parser has rebuilt its significant-token columns and installed
     * {@code tokens}. Existing marker, diagnostic and cursor state remains valid against the replacement input.
     *
     * @param tokens the replacement token input now consumed by the parser
     */
    default void relex(@NotNull final TokenInput tokens) {
    }

    /**
     * Observes creation of an open marker.
     *
     * @param eventIndex the START event index, or {@code -1} in value mode
     */
    default void open(final int eventIndex) {
    }

    /**
     * Observes completion of a marker after its FINISH event was recorded.
     *
     * @param eventIndex the START event index, or {@code -1} in value mode
     * @param kind the completed node kind
     */
    default void complete(final int eventIndex, @NotNull final SyntaxKind kind) {
    }

    /**
     * Observes creation of a preceding parent marker.
     *
     * @param eventIndex the preceded START event index, or {@code -1} in value mode
     * @param newEventIndex the new parent START event index, or {@code -1} in value mode
     */
    default void precede(final int eventIndex, final int newEventIndex) {
    }

    /**
     * Observes abandonment of an open marker.
     *
     * @param eventIndex the abandoned START event index, or {@code -1} in value mode
     */
    default void abandon(final int eventIndex) {
    }

    /**
     * Observes a parser diagnostic after its error-table entry was created.
     *
     * @param error the immutable entry
     */
    default void error(@NotNull final SyntaxError error) {
    }

    /**
     * Observes that speculation started at a significant-token position.
     *
     * @param position the speculation start position
     */
    default void checkpoint(final int position) {
    }

    /**
     * Observes that speculation was discarded back to a significant-token position.
     *
     * @param position the restored position
     */
    default void rewind(final int position) {
    }
}
