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

package de.splatgames.aether.nodes.preprocess.pattern.internal;

import de.splatgames.aether.nodes.control.Cancellation;
import de.splatgames.aether.nodes.kind.SyntaxKind;
import de.splatgames.aether.nodes.lex.TokenInput;
import de.splatgames.aether.nodes.preprocess.pattern.Fragment;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.NotNull;

import java.util.ArrayDeque;
import java.util.Objects;

/**
 * Matches exactly one complete token tree.
 *
 * <p>The singleton is stateless and thread-safe. An unclosed opener extends to the supplied fragment boundary when the
 * fragment is called directly; pattern macros reject unbalanced input before matching.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@ApiStatus.Internal
public final class TokenTreeFragment implements Fragment {

    /**
     * Stores the shared stateless instance.
     */
    @NotNull
    public static final TokenTreeFragment INSTANCE = new TokenTreeFragment();

    /**
     * Prevents additional instances.
     */
    private TokenTreeFragment() {
    }

    /**
     * Returns the conventional token-tree fragment name.
     *
     * @return {@code "tt"}
     */
    @NotNull
    @Override
    public String name() {
        return "tt";
    }

    /**
     * Consumes one leaf or one complete delimiter group.
     *
     * @param tokens the invocation token input
     * @param start the inclusive significant-token index
     * @param end the exclusive enclosing-group boundary
     * @param cancellation the cancellation token used by delimiter indexing
     * @return the exclusive consumed index, or {@link Fragment#NO_MATCH}
     * @throws NullPointerException if {@code tokens} or {@code cancellation} is {@code null}
     */
    @Override
    public int match(@NotNull final TokenInput tokens,
            final int start,
            final int end,
            @NotNull final Cancellation cancellation) {
        Objects.requireNonNull(tokens, "tokens");
        Objects.requireNonNull(cancellation, "cancellation");
        if (start < 0 || start >= end || end > tokens.size() - 1 || tokens.kind(start).isTrivia()) {
            return Fragment.NO_MATCH;
        }
        if (!tokens.vocabulary().isOpenBracket(tokens.kindId(start))) {
            return start + 1;
        }
        final ArrayDeque<SyntaxKind> expectedClosers = new ArrayDeque<>();
        int visited = 0;
        for (int index = start; index < end; index++) {
            visited++;
            if ((visited & 1_023) == 0) {
                cancellation.checkCancelled();
            }
            final SyntaxKind kind = tokens.kind(index);
            if (tokens.vocabulary().isOpenBracket(kind.id())) {
                expectedClosers.push(Objects.requireNonNull(tokens.vocabulary().closerOf(kind), "closer"));
            } else if (!expectedClosers.isEmpty() && kind == expectedClosers.peek()) {
                expectedClosers.pop();
                if (expectedClosers.isEmpty()) {
                    return index + 1;
                }
            }
        }
        return end;
    }

    /**
     * Returns the conventional fragment description.
     *
     * @return {@code "Fragment[tt]"}
     */
    @NotNull
    @Override
    public String toString() {
        return "Fragment[tt]";
    }
}
