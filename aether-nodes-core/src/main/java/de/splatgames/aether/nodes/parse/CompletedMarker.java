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
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;

/**
 * Retains a completed node's event identity, kind and significant-token range for later wrapping.
 *
 * <p>{@link #precede()} opens a parent after the completed node in constant time and stores a forward-parent distance
 * on the completed START event. Completing that parent makes the existing node its first child. A completed node may be
 * preceded only once; a second call raises {@link GrammarException} with {@code AN0292}.
 *
 * <!-- @formatter:off -->
 * {@snippet lang=java id=precedeBinary :
 * final Parser parser = Parser.create(tokens, ParseOptions.tree(), Diagnostics.create());
 * final Marker root = parser.open();
 * final Marker first = parser.open();
 * parser.bump();
 * CompletedMarker left = first.complete(kind(TinyKind.EXPR));
 * while (parser.eat(kind(TinyKind.PLUS))) {
 *     final Marker binary = left.precede();
 *     final Marker right = parser.open();
 *     parser.bump();
 *     right.complete(kind(TinyKind.EXPR));
 *     left = binary.complete(kind(TinyKind.BINARY));
 * }
 * root.complete(kind(TinyKind.ROOT));
 * return parser.finish().dump();
 * }
 * <!-- @formatter:on -->
 *
 * <h2>Value mode</h2>
 * In {@link TreeMode#NONE}, completion returns one shared inert instance whose kind reflects the most recent
 * completion and whose positions are {@code -1}. {@link #precede()} returns the parser's shared inert
 * {@link Marker}. Neither shared object may be retained by a value-returning grammar.
 *
 * <h2>Thread safety</h2>
 * Completed markers are confined to their owning parser's thread. Equality is identity.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see Marker#complete(SyntaxKind)
 */
public final class CompletedMarker {

    /**
     * Owning parser used for preceding and lifecycle validation.
     */
    @NotNull
    private final Parser parser;

    /**
     * START event index, or minus one for the shared inert instance.
     */
    private final int eventIndex;

    /**
     * Node kind, updated on every completion only for the inert instance.
     */
    @NotNull
    private SyntaxKind kind;

    /**
     * Inclusive significant-token position, or minus one in value mode.
     */
    private int startPosition;

    /**
     * Exclusive significant-token position, or minus one in value mode.
     */
    private int endPosition;

    /**
     * Creates an ordinary or shared inert completed marker.
     *
     * @param parser the owning parser
     * @param eventIndex the START event index, or minus one for value mode
     * @param kind the completed node kind
     * @param startPosition the inclusive significant-token position
     * @param endPosition the exclusive significant-token position
     */
    CompletedMarker(@NotNull final Parser parser, final int eventIndex, @NotNull final SyntaxKind kind,
                    final int startPosition, final int endPosition) {
        this.parser = parser;
        this.eventIndex = eventIndex;
        this.kind = kind;
        this.startPosition = startPosition;
        this.endPosition = endPosition;
    }

    /**
     * Opens a parent marker that will contain this completed node.
     *
     * @return a new event-mode marker or the parser's shared inert marker
     * @throws GrammarException with {@code AN0292} if the completed event was invalidated or already has a parent
     * @throws IllegalStateException if the parser was already finished
     */
    @NotNull
    public Marker precede() {
        return this.parser.precede(this);
    }

    /**
     * Returns the completed node kind.
     *
     * @return the immutable event-mode kind or the most recent value-mode completion kind
     */
    @NotNull
    @Contract(pure = true)
    public SyntaxKind kind() {
        return this.kind;
    }

    /**
     * Returns the inclusive significant-token start position.
     *
     * @return the opening position, equal to {@link #endPosition()} for an empty node, or {@code -1} in value mode
     */
    @Contract(pure = true)
    public int startPosition() {
        return this.startPosition;
    }

    /**
     * Returns the exclusive significant-token end position.
     *
     * @return the position at completion, or {@code -1} in value mode
     */
    @Contract(pure = true)
    public int endPosition() {
        return this.endPosition;
    }

    /**
     * Returns a bounded completed-node summary.
     *
     * @return an event index, kind and position range, or an inert kind summary
     */
    @NotNull
    @Override
    public String toString() {
        if (this.eventIndex < 0) {
            return "CompletedMarker[inert, kind=" + this.kind.name() + "]";
        }
        return "CompletedMarker[event=" + this.eventIndex + ", kind=" + this.kind.name() + ", "
                + this.startPosition + ".." + this.endPosition + "]";
    }

    /**
     * Returns the completed START event index for parser internals.
     *
     * @return the non-negative event index, or minus one in value mode
     */
    int eventIndex() {
        return this.eventIndex;
    }

    /**
     * Updates the shared value-mode instance after a completion.
     *
     * @param completedKind the latest validated node kind
     */
    void updateInert(@NotNull final SyntaxKind completedKind) {
        this.kind = completedKind;
        this.startPosition = -1;
        this.endPosition = -1;
    }
}
