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
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

import java.util.List;

/**
 * Creates application-defined token and node values during {@link SyntaxSink#building(TokenInput, NodeFactory)} replay.
 *
 * <p>A token callback may return {@code null} to drop punctuation or other syntax that the resulting record tree does
 * not retain. Node ranges still include dropped tokens because the building sink derives offsets from replay, not from
 * surviving children. Child lists are immutable snapshots and may be retained by the factory.
 *
 * <!-- @formatter:off -->
 * {@snippet lang=java id=buildRecordTree :
 * final NodeFactory<TinyAst> factory = new TinyNodeFactory();
 * final SyntaxSink<TinyAst> sink = SyntaxSink.building(tokens, factory);
 * return events.replay(sink).rendering();
 * }
 * <!-- @formatter:on -->
 *
 * <p>Offsets are UTF-16 indices in the token input's unit. A factory that needs source identity can inspect
 * {@link TokenInput#unitId(int)} and construct a span. Empty nodes receive equal start and end offsets at the current
 * insertion point.
 *
 * <h2>Thread safety</h2>
 * A factory is invoked synchronously by one single-use sink and need not be thread-safe. Reusing one factory across
 * concurrent sinks requires the implementation to provide its own synchronization or immutability.
 *
 * @param <N> the application node and token value type
 * @author Erik Pförtner
 * @since 0.1.0
 * @see SyntaxSink#building(TokenInput, NodeFactory)
 */
@ApiStatus.OverrideOnly
public interface NodeFactory<N> {

    /**
     * Creates or drops one token value.
     *
     * @param tokens the complete parser token input
     * @param kind the recorded kind after remapping or gluing
     * @param firstIndex the first raw token index
     * @param count the number of consecutive raw tokens represented, from one through eight
     * @return the value appended to the current node, or {@code null} to drop the token
     */
    @Nullable
    N token(@NotNull final TokenInput tokens, @NotNull final SyntaxKind kind,
            final int firstIndex, final int count);

    /**
     * Creates one completed node after all children have been created.
     *
     * @param kind the completed node kind
     * @param children an unmodifiable child snapshot in source order
     * @param start the inclusive UTF-16 unit offset
     * @param end the exclusive UTF-16 unit offset, equal to {@code start} for an empty node
     * @return the non-null value appended to the parent or returned as the root
     */
    @NotNull
    N node(@NotNull final SyntaxKind kind, @NotNull @Unmodifiable final List<N> children,
           final int start, final int end);
}
