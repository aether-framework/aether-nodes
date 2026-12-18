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
import de.splatgames.aether.nodes.kind.KindRegistry;
import de.splatgames.aether.nodes.kind.SyntaxKind;
import de.splatgames.aether.nodes.lex.TokenInput;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Range;
import org.jetbrains.annotations.Unmodifiable;

import java.util.Arrays;
import java.util.BitSet;
import java.util.List;
import java.util.Objects;

/**
 * Stores an immutable compact parser event stream and its syntax-error table for iterative replay.
 *
 * <p>Replay reconstructs forward-parent chains locally, delivers trivia from the retained raw token input and invokes a
 * caller-selected {@link SyntaxSink}. It never recursively walks parser-shaped input. Multiple threads may replay the
 * same instance concurrently when each uses a different sink.
 *
 * <!-- @formatter:off -->
 * {@snippet lang=java id=eventParse :
 * final Parser parser = Parser.create(tokens, ParseOptions.tree(), Diagnostics.create());
 * final Marker root = parser.open();
 * while (!parser.atEof()) {
 *     parser.bump();
 * }
 * root.complete(kind(TinyKind.ROOT));
 * final ParseEvents events = parser.finish();
 * return events.dump();
 * }
 * <!-- @formatter:on -->
 *
 * <h2>Cancellation</h2>
 * {@link #replay(SyntaxSink, Cancellation)} and {@link #dump(Cancellation)} check before the first event and then at
 * most every {@value #REPLAY_CANCELLATION_INTERVAL} events. Raw trivia delivery uses the same interval so one large
 * trivia gap remains cancellable. {@link CancelledException} propagates unchanged; a partially called sink is
 * unusable. Short forms perform no cancellation checks.
 *
 * <h2>Value mode</h2>
 * A parser using {@link TreeMode#NONE} produces zero events while retaining errors. Replay calls only
 * {@link SyntaxSink#finish()}, and {@link #dump()} returns the empty string.
 *
 * <h2>Performance</h2>
 * Replay takes linear time in events plus raw tokens and uses local storage proportional to the number of START events.
 * Dumping is iterative, but its indentation output is proportional to node count times depth for deeply nested trees.
 * Instances intentionally keep identity equality; use {@link #dump()} for deterministic structural comparison.
 *
 * <h2>Thread safety</h2>
 * Instances are immutable and thread-safe. The retained {@link TokenInput} must satisfy its own thread-safety contract
 * for concurrent replay.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see Parser#finish()
 * @see SyntaxSink
 */
public final class ParseEvents {

    /**
     * Maximum number of processed events between cooperative cancellation checks.
     */
    public static final int REPLAY_CANCELLATION_INTERVAL = 65_536;

    /**
     * Original raw token input used for text, offsets and trivia delivery.
     */
    @NotNull
    private final TokenInput tokens;

    /**
     * Right-sized immutable packed event sequence.
     */
    @NotNull
    private final long[] events;

    /**
     * Raw token index for each significant token, including EOF.
     */
    @NotNull
    private final int[] significantRaw;

    /**
     * Immutable parser-error table in recording order.
     */
    @NotNull
    private final List<SyntaxError> errors;

    /**
     * Takes ownership of parser-final arrays and snapshots the error list.
     *
     * @param tokens the original token input
     * @param events the right-sized packed event sequence
     * @param significantRaw the right-sized significant-to-raw index map
     * @param errors parser errors in recording order
     */
    ParseEvents(@NotNull final TokenInput tokens, @NotNull final long[] events,
                @NotNull final int[] significantRaw, @NotNull final List<SyntaxError> errors) {
        this.tokens = tokens;
        this.events = events;
        this.significantRaw = significantRaw;
        this.errors = List.copyOf(errors);
    }

    /**
     * Returns the original raw token input.
     *
     * @return the same input supplied to {@link Parser#create(TokenInput, ParseOptions,
     *         de.splatgames.aether.nodes.diagnostic.report.Diagnostics)}
     */
    @NotNull
    @Contract(pure = true)
    public TokenInput tokens() {
        return this.tokens;
    }

    /**
     * Returns the number of recorded compact events.
     *
     * @return zero in value mode or a non-negative event count
     */
    @Contract(pure = true)
    public @Range(from = 0, to = Integer.MAX_VALUE) int size() {
        return this.events.length;
    }

    /**
     * Returns syntax errors in deterministic recording order.
     *
     * @return an unmodifiable snapshot, possibly non-empty when {@link #size()} is zero
     */
    @NotNull
    @Contract(pure = true)
    public @Unmodifiable List<SyntaxError> errors() {
        return this.errors;
    }

    /**
     * Replays every event without cooperative cancellation checks.
     *
     * @param <R> the sink result type
     * @param sink the fresh single-use destination
     * @return the non-null result from {@link SyntaxSink#finish()}
     * @throws NullPointerException if {@code sink} or its finish result is {@code null}
     * @throws RuntimeException if a sink callback throws; the exception propagates unchanged
     */
    @NotNull
    public <R> R replay(@NotNull final SyntaxSink<R> sink) {
        Objects.requireNonNull(sink, "sink");
        return this.replayInternal(sink, Cancellation.NONE, false);
    }

    /**
     * Replays every event with bounded cooperative cancellation polling.
     *
     * @param <R> the sink result type
     * @param sink the fresh single-use destination
     * @param cancellation the source checked before event zero and at fixed event and trivia intervals
     * @return the non-null result from {@link SyntaxSink#finish()}
     * @throws NullPointerException if an argument or the sink's finish result is {@code null}
     * @throws CancelledException if cancellation is requested; the partially called sink is unusable
     * @throws RuntimeException if a sink callback throws; the exception propagates unchanged
     */
    @NotNull
    public <R> R replay(@NotNull final SyntaxSink<R> sink, @NotNull final Cancellation cancellation) {
        Objects.requireNonNull(sink, "sink");
        Objects.requireNonNull(cancellation, "cancellation");
        return this.replayInternal(sink, cancellation, true);
    }

    /**
     * Returns a deterministic newline-terminated indented dump without cancellation checks.
     *
     * <p>Trivia is omitted. Tokens use escaped excerpts of at most 40 UTF-16 units. Node ranges cover all replayed
     * tokens, including tokens dropped by a record-tree factory. Error lines begin with {@code !} and their code.
     *
     * @return the complete dump, or the empty string when no events were recorded
     */
    @NotNull
    @Contract(pure = true)
    public String dump() {
        return this.replayInternal(new DumpSink(this.tokens), Cancellation.NONE, false);
    }

    /**
     * Returns a deterministic indented dump with bounded cooperative cancellation polling.
     *
     * @param cancellation the source checked before event zero and at fixed event and trivia intervals
     * @return the complete dump; no partial string is returned on cancellation
     * @throws NullPointerException if {@code cancellation} is {@code null}
     * @throws CancelledException if cancellation is requested
     */
    @NotNull
    public String dump(@NotNull final Cancellation cancellation) {
        Objects.requireNonNull(cancellation, "cancellation");
        return this.replayInternal(new DumpSink(this.tokens), cancellation, true);
    }

    /**
     * Returns a bounded count summary without traversing the event stream.
     *
     * @return a string such as {@code ParseEvents[events=27, errors=1, tokens=18]}
     */
    @NotNull
    @Override
    public String toString() {
        return "ParseEvents[events=" + this.events.length + ", errors=" + this.errors.size()
                + ", tokens=" + this.tokens.size() + "]";
    }

    /**
     * Performs one forward replay with local forward-parent visitation state.
     *
     * @param <R> the sink result type
     * @param sink the validated fresh sink
     * @param cancellation the validated cancellation source
     * @param checkCancellation whether interval polling is enabled
     * @return the non-null completed result
     */
    @NotNull
    private <R> R replayInternal(@NotNull final SyntaxSink<R> sink, @NotNull final Cancellation cancellation,
                                 final boolean checkCancellation) {
        final KindRegistry registry = this.tokens.vocabulary().registry();
        final BitSet visitedStarts = new BitSet(this.events.length);
        int[] kindStack = new int[16];
        int significantCursor = 0;
        int rawCursor = 0;
        long processedEvents = 0L;
        long processedTrivia = 0L;
        if (checkCancellation) {
            cancellation.checkCancelled();
        }
        for (int eventIndex = 0; eventIndex < this.events.length; eventIndex++) {
            final long event = this.events[eventIndex];
            switch (EventCodec.tag(event)) {
                case EventCodec.TAG_START -> {
                    if (visitedStarts.get(eventIndex)) {
                        continue;
                    }
                    int chainSize = 0;
                    int chainIndex = eventIndex;
                    while (!visitedStarts.get(chainIndex)) {
                        if (checkCancellation && processedEvents != 0
                                && (processedEvents & (REPLAY_CANCELLATION_INTERVAL - 1L)) == 0) {
                            cancellation.checkCancelled();
                        }
                        processedEvents++;
                        visitedStarts.set(chainIndex);
                        final long chainEvent = this.events[chainIndex];
                        final int kindField = EventCodec.kindField(chainEvent);
                        if (kindField != 0) {
                            if (chainSize == kindStack.length) {
                                kindStack = Arrays.copyOf(kindStack, kindStack.length * 2);
                            }
                            kindStack[chainSize++] = kindField - 1;
                        }
                        final int distance = EventCodec.low(chainEvent);
                        if (distance == 0) {
                            break;
                        }
                        chainIndex += distance;
                    }
                    for (int stackIndex = chainSize - 1; stackIndex >= 0; stackIndex--) {
                        sink.startNode(registry.kind(kindStack[stackIndex]));
                    }
                }
                case EventCodec.TAG_FINISH -> {
                    if (checkCancellation && processedEvents != 0
                            && (processedEvents & (REPLAY_CANCELLATION_INTERVAL - 1L)) == 0) {
                        cancellation.checkCancelled();
                    }
                    processedEvents++;
                    sink.finishNode();
                }
                case EventCodec.TAG_TOKEN -> {
                    if (checkCancellation && processedEvents != 0
                            && (processedEvents & (REPLAY_CANCELLATION_INTERVAL - 1L)) == 0) {
                        cancellation.checkCancelled();
                    }
                    processedEvents++;
                    final int count = EventCodec.count(event);
                    final int firstRaw = this.significantRaw[significantCursor];
                    while (rawCursor < firstRaw) {
                        if (checkCancellation && processedTrivia != 0
                                && (processedTrivia & (REPLAY_CANCELLATION_INTERVAL - 1L)) == 0) {
                            cancellation.checkCancelled();
                        }
                        processedTrivia++;
                        sink.trivia(rawCursor);
                        rawCursor++;
                    }
                    final SyntaxKind kind = registry.kind(EventCodec.kindField(event));
                    sink.token(kind, firstRaw, count);
                    significantCursor += count;
                    rawCursor = this.significantRaw[significantCursor - 1] + 1;
                }
                case EventCodec.TAG_ERROR -> {
                    if (checkCancellation && processedEvents != 0
                            && (processedEvents & (REPLAY_CANCELLATION_INTERVAL - 1L)) == 0) {
                        cancellation.checkCancelled();
                    }
                    processedEvents++;
                    sink.error(this.errors.get(EventCodec.low(event)));
                }
                default -> throw new AssertionError("validated event has unknown tag " + EventCodec.tag(event));
            }
        }
        return Objects.requireNonNull(sink.finish(), "sink.finish()");
    }
}
