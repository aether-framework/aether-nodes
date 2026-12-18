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

package de.splatgames.aether.nodes.kit.lines;

import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.Objects;

/**
 * Defines how a streaming logical-line reader joins, stages, skips and ends physical lines.
 *
 * <h2>Protocol</h2>
 * For every head the reader calls {@link #canStart(PhysicalLine)} first. A false result keeps the complete content as
 * one piece and suppresses every other callback for that head. Otherwise the reader asks
 * {@link #markerStart(PhysicalLine)} for the head and every later line that contributes a piece. A marker is
 * {@link #NO_MARKER} or an offset in
 * {@code [line.start(), line.contentEnd())}; its extent from that offset through the content end and the physical
 * terminator are removed.
 *
 * <p>While a logical line remains open, {@link #follow(ContinuationState, PhysicalLine)} receives each next physical
 * line. {@link Verdict#JOIN} contributes it and commits all staged lines. {@link Verdict#JOIN_TENTATIVELY} contributes
 * it only if a later line is joined. {@link Verdict#SKIP} consumes it without text; a skip is staged when no marker is
 * pending or another line is already staged. {@link Verdict#END} ends before that line and rolls staged lines back.
 *
 * <p>For a line that contributes a piece, {@link #pieceStart(ContinuationState, PhysicalLine)} and
 * {@link #pieceEnd(ContinuationState, PhysicalLine)} must return
 * {@code line.start() <= start <= end <= line.contentEnd()}. When a marker exists, the piece end must not exceed it.
 * {@link #markerProblem(PhysicalLine)} is called only when the marked line commits. It may return {@code null} or
 * {@link LineProblemKind#WHITESPACE_AFTER_MARKER}. The reader treats every other kind as a protocol violation.
 *
 * <p>{@link #joiner()} is read once when a reader opens and inserted between every two pieces. An implementation must
 * return a non-null immutable string. Every callback is side-effect free and deterministic. A strategy is immutable and
 * thread-safe and does not retain either flyweight argument. A protocol violation causes {@code LogicalLineReader} to
 * fail; an exception deliberately thrown by user strategy code propagates unchanged.
 *
 * <h2>Thread safety</h2>
 * Implementations are immutable and thread-safe. Callback arguments remain confined to one reader invocation.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see BackslashContinuation
 * @see IndentationContinuation
 */
public interface Continuation {

    /**
     * Sentinel returned when one physical line has no continuation marker.
     */
    int NO_MARKER = -1;

    /**
     * Describes what the next physical line does to the open logical line.
     *
     * <p>The constant set is frozen: adding a result would break exhaustive strategy and reader switches.
     *
     * <h2>Thread safety</h2>
     * Constants are immutable and thread-safe.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    enum Verdict {

        /**
         * Contributes the line immediately and commits staged lines.
         */
        JOIN,

        /**
         * Stages a contributing line until a later line joins.
         */
        JOIN_TENTATIVELY,

        /**
         * Consumes a line without contributing text.
         */
        SKIP,

        /**
         * Ends the logical line before the candidate physical line.
         */
        END
    }

    /**
     * Reports whether a physical head may begin continuation processing.
     *
     * <p>The default accepts every head. A false result makes the head one complete unmodified piece and suppresses all
     * other callbacks for it.
     *
     * @param head the physical-line head, valid only during this call
     * @return {@code true} to inspect a marker and following lines
     * @throws NullPointerException if {@code head} is {@code null}
     */
    @ApiStatus.OverrideOnly
    default boolean canStart(@NotNull final PhysicalLine head) {
        Objects.requireNonNull(head, "head");
        return true;
    }

    /**
     * Locates a continuation marker on a contributing physical line.
     *
     * @param line the head, joined or staged contributing line
     * @return {@link #NO_MARKER}, or a source offset in {@code [line.start(), line.contentEnd())}
     * @throws NullPointerException if {@code line} is {@code null}
     */
    @ApiStatus.OverrideOnly
    int markerStart(@NotNull final PhysicalLine line);

    /**
     * Reports an optional problem associated with a present marker when its line commits.
     *
     * <p>The default reports no problem.
     *
     * @param line the committed physical line whose marker is present
     * @return {@code null} or {@link LineProblemKind#WHITESPACE_AFTER_MARKER}
     * @throws NullPointerException if {@code line} is {@code null}
     */
    @ApiStatus.OverrideOnly
    @Nullable
    default LineProblemKind markerProblem(@NotNull final PhysicalLine line) {
        Objects.requireNonNull(line, "line");
        return null;
    }

    /**
     * Decides how the next physical line affects the open logical line.
     *
     * @param state the current assembly state, valid only during this call
     * @param next the next physical line, valid only during this call
     * @return a non-null continuation verdict
     * @throws NullPointerException if {@code state} or {@code next} is {@code null}
     */
    @ApiStatus.OverrideOnly
    @NotNull
    Verdict follow(@NotNull final ContinuationState state, @NotNull final PhysicalLine next);

    /**
     * Returns the inclusive copied-piece start for a contributing line.
     *
     * <p>The default retains indentation and begins at {@link PhysicalLine#start()}.
     *
     * @param state the current assembly state, valid only during this call
     * @param next the contributing physical line
     * @return an offset in {@code [next.start(), pieceEnd(state, next)]}
     * @throws NullPointerException if {@code state} or {@code next} is {@code null}
     */
    @ApiStatus.OverrideOnly
    default int pieceStart(@NotNull final ContinuationState state, @NotNull final PhysicalLine next) {
        Objects.requireNonNull(state, "state");
        Objects.requireNonNull(next, "next");
        return next.start();
    }

    /**
     * Returns the exclusive copied-piece end for a contributing line.
     *
     * <p>The default ends before a marker or at the physical content end when no marker is present.
     *
     * @param state the current assembly state, valid only during this call
     * @param next the contributing physical line
     * @return an offset in {@code [pieceStart(state, next), next.contentEnd()]}
     * @throws NullPointerException if {@code state} or {@code next} is {@code null}
     */
    @ApiStatus.OverrideOnly
    default int pieceEnd(@NotNull final ContinuationState state, @NotNull final PhysicalLine next) {
        Objects.requireNonNull(state, "state");
        Objects.requireNonNull(next, "next");
        final int marker = this.markerStart(next);
        return marker == NO_MARKER ? next.contentEnd() : marker;
    }

    /**
     * Returns text inserted between every two copied pieces.
     *
     * @return a non-null immutable string, read once when a reader opens
     */
    @ApiStatus.OverrideOnly
    @NotNull
    String joiner();

    /**
     * Returns the shared strategy that emits every physical content line independently.
     *
     * @return the shared no-continuation strategy
     */
    @Contract(pure = true)
    @NotNull
    static Continuation none() {
        return NoContinuation.INSTANCE;
    }

    /**
     * Returns the shared default backslash strategy.
     *
     * @return a strategy with an empty joiner, any terminal backslash recognized, trailing whitespace not recognized,
     *         comment markers enabled and leading whitespace retained
     */
    @Contract(pure = true)
    @NotNull
    static BackslashContinuation backslash() {
        return BackslashContinuation.DEFAULT;
    }

    /**
     * Returns the shared default indentation strategy.
     *
     * @return a strategy with a newline joiner, blank lines ending a value, no comment syntax or head predicate, and
     *         joined pieces stripped
     */
    @Contract(pure = true)
    @NotNull
    static IndentationContinuation indentation() {
        return IndentationContinuation.DEFAULT;
    }
}
