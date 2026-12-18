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

package de.splatgames.aether.nodes.testkit.dump;

import de.splatgames.aether.nodes.diagnostic.Diagnostic;
import de.splatgames.aether.nodes.diagnostic.code.DiagnosticCode;
import de.splatgames.aether.nodes.kind.SyntaxKind;
import de.splatgames.aether.nodes.lex.TokenInput;
import de.splatgames.aether.nodes.parse.ParseTracer;
import de.splatgames.aether.nodes.parse.SyntaxError;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Range;

import java.util.Arrays;
import java.util.Objects;

/**
 * Creates parser tracers that append a stable recovery-oriented snapshot format.
 *
 * <h2>Format</h2>
 * Each recorded callback contributes one line, terminated by a literal {@code \n} and indented with two spaces for
 * each open marker. The permitted event forms are {@code open}, {@code precede}, {@code complete NAME},
 * {@code abandon}, {@code bump NAME}, {@code bump NAME "TEXT"}, {@code error: MESSAGE},
 * {@code error[CODE]: MESSAGE}, {@code error: MESSAGE (suppressed)},
 * {@code error[CODE]: MESSAGE (suppressed)}, {@code checkpoint}, and {@code rewind}. {@code NAME} is the exact
 * {@link SyntaxKind#name() kind name}; {@code TEXT} and {@code MESSAGE} use {@link DumpText#escape(CharSequence)};
 * and {@code CODE} is the exact diagnostic-code identifier. A recorder created with a {@link TokenInput} writes the
 * quoted {@code TEXT} form for a mapped consumed token; one created without input, or given an unmapped position,
 * writes {@code bump NAME}. Each callback form has a test that compares its complete literal line sequence.
 *
 * <p>Lookahead observations are not recorded. Significant-token positions and event indices are omitted because they
 * shift under unrelated input edits and would cause snapshot churn. For positional debugging, use
 * {@link ParseTracer#printing(java.lang.Appendable, boolean)} instead.
 *
 * <h2>Indentation after speculation</h2>
 * Event mode uses non-negative event indices. When the next {@code open} or {@code precede} reuses an index after a
 * checkpoint rewind, stale markers are removed before that line is written, repairing subsequent indentation. Value
 * mode uses only the {@code -1} sentinel. A rewind that discards an open value-mode marker cannot identify that marker,
 * so later lines can remain over-indented. The trace preserves the callbacks it observed rather than inferring
 * unreported marker closures.
 *
 * <!-- @formatter:off -->
 * {@snippet lang=java id=traceRecovery :
 * final StringBuilder trace = new StringBuilder();
 * final ParseOptions options = ParseOptions.tree()
 *         .withTracer(TraceDump.recorder(trace, tokens));
 * final Language traced = TINY.toBuilder().parseOptions(options).build();
 * Objects.requireNonNull(traced.parse("a + ?").value(), "tree");
 * final String snapshot = trace.toString();
 * expect("""
 *         open
 *           bump IDENT "a"
 *           bump PLUS "+"
 *           open
 *             error[AN0201]: stray token
 *             bump UNKNOWN "?"
 *           complete ERROR
 *         complete ROOT
 *         """).assertMatches(snapshot);
 * return snapshot;
 * }
 * <!-- @formatter:on -->
 *
 * <h2>Lifecycle and thread safety</h2>
 * The returned tracer is mutable and confined to its parser's thread. A fresh recorder is required for each parse.
 * Reuse appends to the same builder and retains any unfinished marker depth. The destination is a
 * {@link StringBuilder}, rather than an {@link Appendable}, so a trace callback cannot introduce an I/O exception into
 * parsing. The factory is stateless and thread-safe.
 *
 * <h2>Cost</h2>
 * Creating a text-carrying recorder scans the token input once to map significant positions to raw token indices.
 * Callback processing is iterative. Marker-stack scans are amortized linear over a well-formed parse, and total cost is
 * linear in tokens, events and written trace length.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see ParseTracer
 */
public final class TraceDump {

    /**
     * Initial capacity of the marker stack and significant-token map.
     */
    private static final int INITIAL_CAPACITY = 16;

    /**
     * Prevents construction of the tracer-factory container.
     */
    private TraceDump() {
        throw new AssertionError("no instances");
    }

    /**
     * Creates a recorder that writes consumed kind names without token text.
     *
     * @param out the destination retaining existing contents
     * @return a fresh mutable recorder confined to one parser thread
     * @throws NullPointerException if {@code out} is {@code null}
     */
    @NotNull
    @Contract(value = "_ -> new", pure = true)
    public static ParseTracer recorder(@NotNull final StringBuilder out) {
        return new Recorder(Objects.requireNonNull(out, "out"), null);
    }

    /**
     * Creates a recorder that writes consumed kind names and concatenated significant-token text.
     *
     * <p>The token input must be the input initially consumed by the parser. When the parser invokes
     * {@link de.splatgames.aether.nodes.parse.Parser#relexFrom(
     * de.splatgames.aether.nodes.lex.ModeStack, de.splatgames.aether.nodes.lex.Lexer)}, this recorder receives the
     * replacement input through {@link ParseTracer#relex(TokenInput)} and refreshes its text map. If a callback reports
     * a position outside the mapped input, that line omits text rather than aborting the parse.
     *
     * @param out the destination retaining existing contents
     * @param tokens the parser's complete token input
     * @return a fresh mutable recorder confined to one parser thread
     * @throws NullPointerException if either argument is {@code null}
     */
    @NotNull
    @Contract(value = "_, _ -> new", pure = true)
    public static ParseTracer recorder(@NotNull final StringBuilder out, @NotNull final TokenInput tokens) {
        return new Recorder(Objects.requireNonNull(out, "out"), Objects.requireNonNull(tokens, "tokens"));
    }

    /**
     * Records stable lines while repairing event-mode indentation from marker indices.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class Recorder implements ParseTracer {

        /**
         * Mutable destination supplied by the caller.
         */
        @NotNull
        private final StringBuilder out;

        /**
         * Current parser input used to recover bump text, or {@code null} for kind-only recording.
         */
        @Nullable
        private TokenInput tokens;

        /**
         * Current significant-position to raw-token map, or {@code null} for kind-only recording.
         */
        @Nullable
        private int[] significantToRaw;

        /**
         * Open event indices in marker-nesting order.
         */
        @NotNull
        private int[] openMarkers = new int[INITIAL_CAPACITY];

        /**
         * Number of live entries in {@link #openMarkers}.
         */
        private int size;

        /**
         * Marker depth used when tree events are disabled and every event index is minus one.
         */
        private int valueDepth;

        /**
         * Captures the destination and optionally builds the trivia-filtered token map.
         *
         * @param out the non-null destination
         * @param tokens the parser input, or {@code null} for kind-only recording
         */
        private Recorder(@NotNull final StringBuilder out, @Nullable final TokenInput tokens) {
            this.out = out;
            this.tokens = tokens;
            this.significantToRaw = tokens == null ? null : significantIndices(tokens);
        }

        /**
         * Records one successful significant-token consumption.
         *
         * @param position the significant position before consumption
         * @param kind the final recorded kind after remapping or gluing
         * @param count the number of significant tokens consumed
         * @throws NullPointerException if {@code kind} is {@code null}
         */
        @Override
        public void consume(final int position, @NotNull final SyntaxKind kind,
                            @Range(from = 1, to = 8) final int count) {
            Objects.requireNonNull(kind, "kind");
            this.appendIndent(this.depth());
            this.out.append("bump ").append(kind.name());
            this.appendConsumedText(position, count);
            this.out.append('\n');
        }

        /**
         * Replaces the text map after the parser replaces its input through relexing.
         *
         * @param tokens the replacement parser input
         * @throws NullPointerException if {@code tokens} is {@code null}
         */
        @Override
        public void relex(@NotNull final TokenInput tokens) {
            this.tokens = Objects.requireNonNull(tokens, "tokens");
            this.significantToRaw = significantIndices(tokens);
        }

        /**
         * Records a marker opening and repairs reused event indices after rewinds.
         *
         * @param eventIndex the START event index, or minus one in value mode
         */
        @Override
        public void open(final int eventIndex) {
            if (eventIndex < 0) {
                this.appendLine(this.valueDepth, "open");
                this.valueDepth++;
                return;
            }
            this.pushRepaired(eventIndex);
            this.appendLine(this.size - 1, "open");
        }

        /**
         * Records completion at the matching marker depth when the marker remains live.
         *
         * @param eventIndex the START event index, or minus one in value mode
         * @param kind the completed node kind
         * @throws NullPointerException if {@code kind} is {@code null}
         */
        @Override
        public void complete(final int eventIndex, @NotNull final SyntaxKind kind) {
            Objects.requireNonNull(kind, "kind");
            this.closeMarker(eventIndex);
            this.appendIndent(this.depth());
            this.out.append("complete ").append(kind.name()).append('\n');
        }

        /**
         * Records creation of a preceding marker using the new marker's event index.
         *
         * @param eventIndex the preceded START event index, or minus one in value mode
         * @param newEventIndex the new parent START event index, or minus one in value mode
         */
        @Override
        public void precede(final int eventIndex, final int newEventIndex) {
            if (newEventIndex < 0) {
                this.appendLine(this.valueDepth, "precede");
                this.valueDepth++;
                return;
            }
            this.pushRepaired(newEventIndex);
            this.appendLine(this.size - 1, "precede");
        }

        /**
         * Records abandonment at the matching marker depth when the marker remains live.
         *
         * @param eventIndex the abandoned START event index, or minus one in value mode
         */
        @Override
        public void abandon(final int eventIndex) {
            this.closeMarker(eventIndex);
            this.appendLine(this.depth(), "abandon");
        }

        /**
         * Records one escaped diagnostic headline and its optional suppression marker.
         *
         * @param error the immutable parser error entry
         * @throws NullPointerException if {@code error} is {@code null}
         */
        @Override
        public void error(@NotNull final SyntaxError error) {
            Objects.requireNonNull(error, "error");
            final Diagnostic diagnostic = error.diagnostic();
            this.appendIndent(this.depth());
            this.out.append("error");
            final DiagnosticCode code = diagnostic.code();
            if (code != null) {
                this.out.append('[').append(code.id()).append(']');
            }
            this.out.append(": ");
            DumpText.appendEscaped(this.out, diagnostic.message().toPlainString());
            if (error.suppressed()) {
                this.out.append(" (suppressed)");
            }
            this.out.append('\n');
        }

        /**
         * Records the start of speculative parsing without its input position.
         *
         * @param position the significant-token position, intentionally omitted from output
         */
        @Override
        public void checkpoint(final int position) {
            this.appendLine(this.depth(), "checkpoint");
        }

        /**
         * Records discarded speculation without its restored input position.
         *
         * @param position the restored significant-token position, intentionally omitted from output
         */
        @Override
        public void rewind(final int position) {
            this.appendLine(this.depth(), "rewind");
        }

        /**
         * Returns the active indentation depth for either parser tree mode.
         *
         * @return event-stack depth when non-empty, otherwise value-mode depth
         */
        @Contract(pure = true)
        private int depth() {
            return this.size == 0 ? this.valueDepth : this.size;
        }

        /**
         * Removes stale markers, pushes a new event index and grows storage as needed.
         *
         * @param eventIndex the non-negative event index to retain
         */
        private void pushRepaired(final int eventIndex) {
            while (this.size > 0 && this.openMarkers[this.size - 1] >= eventIndex) {
                this.size--;
            }
            if (this.size == this.openMarkers.length) {
                this.openMarkers = Arrays.copyOf(this.openMarkers, this.openMarkers.length * 2);
            }
            this.openMarkers[this.size] = eventIndex;
            this.size++;
        }

        /**
         * Closes a value-mode marker or truncates the event stack through a matching marker.
         *
         * <p>An event index absent after a rewind leaves the stack unchanged.
         *
         * @param eventIndex the marker's event index, or minus one in value mode
         */
        private void closeMarker(final int eventIndex) {
            if (eventIndex < 0) {
                this.valueDepth = Math.max(0, this.valueDepth - 1);
                return;
            }
            for (int index = this.size - 1; index >= 0; index--) {
                if (this.openMarkers[index] == eventIndex) {
                    this.size = index;
                    return;
                }
            }
        }

        /**
         * Appends a quoted concatenation when the callback range fits the significant-token map.
         *
         * @param position the first significant position
         * @param count the number of positions to concatenate
         */
        private void appendConsumedText(final int position, final int count) {
            final int[] mapping = this.significantToRaw;
            final TokenInput input = this.tokens;
            if (mapping == null || input == null || position < 0 || count <= 0
                    || (long) position + count > mapping.length) {
                return;
            }
            final StringBuilder text = new StringBuilder();
            for (int index = 0; index < count; index++) {
                text.append(input.text(mapping[position + index]));
            }
            this.out.append(" \"");
            DumpText.appendEscaped(this.out, text);
            this.out.append('"');
        }

        /**
         * Appends one complete literal event line.
         *
         * @param depth the non-negative indentation depth
         * @param text the event text
         */
        private void appendLine(final int depth, @NotNull final String text) {
            this.appendIndent(depth);
            this.out.append(text).append('\n');
        }

        /**
         * Appends two spaces for every active marker level.
         *
         * @param depth the non-negative indentation depth
         */
        private void appendIndent(final int depth) {
            for (int level = 0; level < depth; level++) {
                this.out.append("  ");
            }
        }

        /**
         * Builds the parser's significant-position column by omitting trivia kinds.
         *
         * @param tokens the complete parser input
         * @return exact raw indices of every non-trivia token, including EOF
         */
        @NotNull
        private static int[] significantIndices(@NotNull final TokenInput tokens) {
            int[] indices = new int[Math.min(INITIAL_CAPACITY, tokens.size())];
            int count = 0;
            for (int raw = 0; raw < tokens.size(); raw++) {
                if (!tokens.kind(raw).isTrivia()) {
                    if (count == indices.length) {
                        final int capacity = indices.length == 0 ? 1 : indices.length * 2;
                        indices = Arrays.copyOf(indices, capacity);
                    }
                    indices[count] = raw;
                    count++;
                }
            }
            return Arrays.copyOf(indices, count);
        }
    }
}
