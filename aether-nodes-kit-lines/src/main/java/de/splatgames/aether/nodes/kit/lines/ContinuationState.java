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
import org.jetbrains.annotations.Range;

/**
 * Exposes the current logical-line assembly state to a continuation strategy.
 *
 * <p>Piece count and logical length describe the result as it would look if every staged line were committed.
 * This includes pieces that have already exceeded a configured limit. A pending marker belongs to the most recent
 * contributing line; a skipped line never changes it.
 * Tentative state means at least one line is staged and may be rolled back before the logical line is returned.
 *
 * <h2>Lifetime</h2>
 * A state is a repositioned flyweight valid only during the strategy callback that received it. A strategy must not
 * retain the object or rely on any accessor value after that callback returns.
 *
 * <h2>Thread safety</h2>
 * Flyweights are confined to the reading thread and strategy callback.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see Continuation#follow(ContinuationState, PhysicalLine)
 */
@ApiStatus.NonExtendable
public interface ContinuationState {

    /**
     * Returns the zero-based physical line number of the logical-line head.
     *
     * @return the first physical line number
     */
    @Contract(pure = true)
    @Range(from = 0, to = Integer.MAX_VALUE)
    int headLine();

    /**
     * Returns the source start of the logical-line head.
     *
     * @return the first physical line's inclusive start
     */
    @Contract(pure = true)
    @Range(from = 0, to = Integer.MAX_VALUE)
    int headStart();

    /**
     * Returns the head's indentation width in UTF-16 units.
     *
     * @return the number of leading spaces and tabs; a tab counts one
     */
    @Contract(pure = true)
    @Range(from = 0, to = Integer.MAX_VALUE)
    int headIndentWidth();

    /**
     * Returns the head's exclusive content end.
     *
     * @return the source boundary before its physical terminator
     */
    @Contract(pure = true)
    @Range(from = 0, to = Integer.MAX_VALUE)
    int headContentEnd();

    /**
     * Returns the number of pieces including staged pieces and the head.
     *
     * @return at least one
     */
    @Contract(pure = true)
    @Range(from = 1, to = Integer.MAX_VALUE)
    int pieceCount();

    /**
     * Reports whether the most recent contributing physical line has a continuation marker.
     *
     * @return {@code true} when {@link #pendingMarkerStart()} is not {@link Continuation#NO_MARKER}
     */
    @Contract(pure = true)
    boolean pendingMarker();

    /**
     * Returns the marker awaiting a following line.
     *
     * @return a source offset, or {@link Continuation#NO_MARKER} when {@link #pendingMarker()} is false
     */
    @Contract(pure = true)
    int pendingMarkerStart();

    /**
     * Returns the assembled logical length including staged pieces and inserted joiners.
     *
     * @return a UTF-16 unit count
     */
    @Contract(pure = true)
    @Range(from = 0, to = Integer.MAX_VALUE)
    int logicalLength();

    /**
     * Reports whether one or more following lines are staged rather than committed.
     *
     * @return {@code true} while a later {@link Continuation.Verdict#JOIN} is required to commit staged lines
     */
    @Contract(pure = true)
    boolean isTentative();
}
