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

import java.util.Objects;

/**
 * Receives one forward replay of compact parser events and produces an application-selected result.
 *
 * <p>Calls are balanced and ordered: {@link #startNode(SyntaxKind)} precedes a node's contents,
 * {@link #finishNode()} closes the innermost open node, trivia is delivered before the next significant token, and the
 * final token in event mode is EOF with count one inside the root node. A token count above one denotes glued,
 * consecutive raw tokens. Error entries appear at their recorded structural positions.
 *
 * <p>A sink is single-use and confined to the replaying thread. If a callback throws, the exception propagates and the
 * sink is unusable; the immutable {@link ParseEvents} remains available for replay into another sink.
 *
 * <!-- @formatter:off -->
 * {@snippet lang=java id=countingSink :
 * final SyntaxSink<Integer> sink = new CountingSink();
 * return events.replay(sink);
 * }
 * <!-- @formatter:on -->
 *
 * <h2>Building record trees</h2>
 * {@link #building(TokenInput, NodeFactory)} supplies a stack-based implementation for record ASTs. The factory may
 * drop punctuation by returning {@code null} from its token callback while node ranges continue to cover it.
 *
 * <h2>Compatibility</h2>
 * Implementations should override only needed methods. Trivia and error callbacks are defaults so consumers interested
 * only in significant structure remain source compatible with added metadata.
 *
 * @param <R> the result returned after replay
 * @author Erik Pförtner
 * @since 0.1.0
 * @see ParseEvents#replay(SyntaxSink)
 * @see NodeFactory
 */
@ApiStatus.OverrideOnly
public interface SyntaxSink<R> {

    /**
     * Opens one node before its children and tokens are delivered.
     *
     * @param kind the non-null node kind
     */
    void startNode(@NotNull final SyntaxKind kind);

    /**
     * Delivers one significant token or glued token group.
     *
     * @param kind the recorded token kind after remapping or gluing
     * @param firstIndex the first raw token index
     * @param count the number of consecutive raw tokens represented
     */
    void token(@NotNull final SyntaxKind kind,
               @Range(from = 0, to = Integer.MAX_VALUE) final int firstIndex,
               @Range(from = 1, to = 8) final int count);

    /**
     * Closes the innermost open node after all of its contents were delivered.
     */
    void finishNode();

    /**
     * Delivers one trivia token before the next significant token.
     *
     * @param index the raw trivia token index
     */
    default void trivia(@Range(from = 0, to = Integer.MAX_VALUE) final int index) {
    }

    /**
     * Delivers one immutable parser error at its structural event position.
     *
     * @param error the syntax-error table entry
     */
    default void error(@NotNull final SyntaxError error) {
    }

    /**
     * Completes replay and returns the sink result.
     *
     * @return the non-null completed result
     */
    @NotNull
    R finish();

    /**
     * Creates a stack-based sink that builds application values through a node factory.
     *
     * <p>The returned sink expects exactly one completed root. It throws {@link IllegalStateException} when replay
     * contains no root, multiple roots or unbalanced node callbacks. Factory child lists are immutable snapshots.
     *
     * <!-- @formatter:off -->
     * {@snippet lang=java id=buildRecordTree :
     * final NodeFactory<TinyAst> factory = new TinyNodeFactory();
     * final SyntaxSink<TinyAst> sink = SyntaxSink.building(tokens, factory);
     * return events.replay(sink).rendering();
     * }
     * <!-- @formatter:on -->
     *
     * @param <N> the application node and token value type
     * @param tokens the same token input retained by the replayed events
     * @param factory the application value factory
     * @return a new single-use building sink
     * @throws NullPointerException if {@code tokens} or {@code factory} is {@code null}
     */
    @NotNull
    @Contract(value = "_, _ -> new", pure = true)
    static <N> SyntaxSink<N> building(@NotNull final TokenInput tokens, @NotNull final NodeFactory<N> factory) {
        Objects.requireNonNull(tokens, "tokens");
        Objects.requireNonNull(factory, "factory");
        return new BuildingSink<>(tokens, factory);
    }
}
