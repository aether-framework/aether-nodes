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
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.Objects;

/**
 * Represents one open parser node that must be completed or abandoned exactly once in event mode.
 *
 * <p>{@link #complete(SyntaxKind)} accepts only a node kind from the parser's registry and appends the matching finish
 * event. {@link #abandon()} removes a trailing ordinary start when safe and otherwise leaves a replay-invisible
 * tombstone. Reusing a completed, abandoned or invalidated marker raises {@link GrammarException} with {@code AN0292}.
 *
 * <h2>Value mode</h2>
 * In {@link TreeMode#NONE}, every {@link Parser#open()} call returns one shared inert marker. Completion validates the
 * kind and updates one shared {@link CompletedMarker}; abandonment is a no-op. The shared objects reflect only the most
 * recent operation and must not be retained by a value-returning grammar.
 *
 * <h2>Thread safety</h2>
 * Markers are mutable cursors confined to their owning parser's thread. Equality is identity.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see Parser#open()
 * @see CompletedMarker
 */
public final class Marker {

    /**
     * Local marker state before completion or abandonment.
     */
    private static final int OPEN = 0;

    /**
     * Local marker state after successful completion.
     */
    private static final int COMPLETED = 1;

    /**
     * Local marker state after successful abandonment.
     */
    private static final int ABANDONED = 2;

    /**
     * Owning single-use parser.
     */
    @NotNull
    private final Parser parser;

    /**
     * START event index, or minus one for the shared inert marker.
     */
    private final int eventIndex;

    /**
     * Nonzero marker serial stored in the open START event.
     */
    private final int serial;

    /**
     * Significant-token position when the marker opened.
     */
    private final int startPosition;

    /**
     * Whether a preceding-node link points at this marker's START event.
     */
    private final boolean fromPrecede;

    /**
     * Optional caller frame captured when debug mode is enabled.
     */
    @Nullable
    private final String creationSite;

    /**
     * Previous locally open marker retained for debug-site reporting.
     */
    @Nullable
    Marker debugPrevious;

    /**
     * Next locally open marker retained for debug-site reporting.
     */
    @Nullable
    Marker debugNext;

    /**
     * Locally remembered terminal state for bounded summaries and reuse checks.
     */
    private int state = OPEN;

    /**
     * Creates one ordinary or shared inert marker.
     *
     * @param parser the owning parser
     * @param eventIndex the START event index, or minus one for an inert marker
     * @param serial the nonzero event serial, or zero for an inert marker
     * @param startPosition the significant-token start position, or minus one for an inert marker
     * @param fromPrecede whether a completed node points forward to this marker
     * @param creationSite the optional debug caller frame
     */
    Marker(@NotNull final Parser parser, final int eventIndex, final int serial, final int startPosition,
           final boolean fromPrecede, @Nullable final String creationSite) {
        this.parser = parser;
        this.eventIndex = eventIndex;
        this.serial = serial;
        this.startPosition = startPosition;
        this.fromPrecede = fromPrecede;
        this.creationSite = creationSite;
    }

    /**
     * Completes the marker as a node of the supplied kind.
     *
     * @param kind a node kind owned by the parser's registry
     * @return the completed marker whose range ends at the parser's current significant position
     * @throws NullPointerException if {@code kind} is {@code null}
     * @throws IllegalArgumentException if {@code kind} belongs to another registry
     * @throws GrammarException with {@code AN0292} if the kind is not a node or the marker is no longer open
     * @throws IllegalStateException if the parser was already finished
     */
    @NotNull
    public CompletedMarker complete(@NotNull final SyntaxKind kind) {
        Objects.requireNonNull(kind, "kind");
        return this.parser.completeMarker(this, kind);
    }

    /**
     * Abandons the marker without creating a node.
     *
     * <p>A START created by {@link CompletedMarker#precede()} remains as a tombstone even when it is the last event,
     * because the preceded START retains a forward link to it.
     *
     * @throws GrammarException with {@code AN0292} if an event-mode marker is no longer open
     * @throws IllegalStateException if the parser was already finished
     */
    public void abandon() {
        this.parser.abandonMarker(this);
    }

    /**
     * Returns a bounded marker identity and state summary.
     *
     * @return {@code Marker[inert]} or an event index with {@code open}, {@code completed} or {@code abandoned}
     */
    @NotNull
    @Override
    public String toString() {
        if (this.eventIndex < 0) {
            return "Marker[inert]";
        }
        final String stateName = switch (this.state) {
            case OPEN -> "open";
            case COMPLETED -> "completed";
            case ABANDONED -> "abandoned";
            default -> throw new AssertionError("unknown marker state " + this.state);
        };
        return "Marker[event=" + this.eventIndex + ", " + stateName + "]";
    }

    /**
     * Returns the START event index used by parser internals.
     *
     * @return the non-negative event index, or minus one for value mode
     */
    int eventIndex() {
        return this.eventIndex;
    }

    /**
     * Returns the serial stored while the START event is open.
     *
     * @return the nonzero event serial, or zero for value mode
     */
    int serial() {
        return this.serial;
    }

    /**
     * Returns the significant-token position captured at opening.
     *
     * @return the start position, or minus one for value mode
     */
    int startPosition() {
        return this.startPosition;
    }

    /**
     * Reports whether a preceding-node link requires this event to remain addressable.
     *
     * @return {@code true} when abandonment must leave a tombstone
     */
    boolean fromPrecede() {
        return this.fromPrecede;
    }

    /**
     * Returns the optional debug creation frame.
     *
     * @return the external caller frame, or {@code null} when capture was disabled or unavailable
     */
    @Nullable
    String creationSite() {
        return this.creationSite;
    }

    /**
     * Reports whether no terminal operation has succeeded locally.
     *
     * @return {@code true} before completion or abandonment
     */
    boolean locallyOpen() {
        return this.state == OPEN;
    }

    /**
     * Records successful completion after the parser updates the event stream.
     */
    void markCompleted() {
        this.state = COMPLETED;
    }

    /**
     * Records successful abandonment after the parser updates the event stream.
     */
    void markAbandoned() {
        this.state = ABANDONED;
    }
}
