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

package de.splatgames.aether.nodes.preprocess.pattern;

import de.splatgames.aether.nodes.control.Cancellation;
import de.splatgames.aether.nodes.kind.KindSet;
import de.splatgames.aether.nodes.lex.TokenInput;
import de.splatgames.aether.nodes.preprocess.pattern.internal.KindsFragment;
import de.splatgames.aether.nodes.preprocess.pattern.internal.ParserFragment;
import de.splatgames.aether.nodes.preprocess.pattern.internal.TokenTreeFragment;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;

/**
 * Matches one non-empty language fragment inside an invocation token-tree group.
 *
 * <h2>Usage</h2>
 * <!-- @formatter:off -->
 * {@snippet lang=java id=fragmentFromParser :
 * final Fragment expr = Fragment.of("expr", (window, cancellation) -> {
 *     final ParseResult<Integer> parsed = Parsing.parse(window,
 *             ParseOptions.defaults().withPartialInput(true).withCancellation(cancellation),
 *             Diagnostics.create(), MiniExpr::new, MiniExpr::expression);
 *     return parsed.hasErrors() ? Fragment.NO_MATCH : parsed.endPosition();
 * });
 * }
 * <!-- @formatter:on -->
 *
 * <h2>Contract</h2>
 * The matcher calls {@link #match(TokenInput, int, int, Cancellation)} with a significant token at {@code start} and
 * the exclusive boundary of the enclosing group's contents at {@code end}. A successful implementation returns an
 * exclusive raw token-input index in {@code (start, end]}; {@link #NO_MATCH} or {@code start} means no match. Pattern
 * matching
 * rejects any other out-of-range value with {@link IllegalStateException}. A returned range must end between complete
 * token trees; otherwise that matcher thread is treated as not matching. Exceptions thrown by user code propagate.
 *
 * <h2>Parser fragments</h2>
 * {@link #of(String, FragmentParser)} adapts parsers that report a significant-token count. The supplied window retains
 * trivia and flags and ends in a synthetic EOF at the enclosing boundary.
 *
 * <h2>Thread safety</h2>
 * Built-in fragments are immutable and thread-safe. User implementations determine their own thread safety; a built
 * {@link PatternMacro} may invoke them concurrently from independent match calls.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see MatcherNode.Bind
 */
@ApiStatus.Experimental
public interface Fragment {

    /**
     * Indicates that a fragment does not match at the requested position.
     */
    int NO_MATCH = -1;

    /**
     * Returns the stable name used in matcher failures and follow-set lookup.
     *
     * @return a non-empty fragment name
     */
    @NotNull
    String name();

    /**
     * Attempts to consume a non-empty fragment from a bounded token range.
     *
     * @param tokens the invocation token input
     * @param start the inclusive significant-token index
     * @param end the exclusive enclosing-group boundary
     * @param cancellation the cancellation token for proportional work
     * @return the exclusive consumed raw-token index or {@link #NO_MATCH}
     */
    @ApiStatus.OverrideOnly
    int match(@NotNull final TokenInput tokens, final int start, final int end,
            @NotNull final Cancellation cancellation);

    /**
     * Returns the shared fragment that consumes one complete token tree.
     *
     * @return the immutable singleton named {@code tt}
     */
    @NotNull
    @Contract(pure = true)
    static Fragment tokenTree() {
        return TokenTreeFragment.INSTANCE;
    }

    /**
     * Creates a value fragment that consumes one accepted non-delimiter token.
     *
     * @param name the non-empty fragment name
     * @param kinds the accepted kind set
     * @return a new immutable fragment
     * @throws NullPointerException if {@code name} or {@code kinds} is {@code null}
     * @throws IllegalArgumentException if {@code name} is empty
     */
    @NotNull
    @Contract(value = "_, _ -> new", pure = true)
    static Fragment kinds(@NotNull final String name, @NotNull final KindSet kinds) {
        return new KindsFragment(name, kinds);
    }

    /**
     * Creates a parser-backed fragment whose callback returns a significant-token count.
     *
     * @param name the non-empty fragment name
     * @param parser the parser callback
     * @return a new identity-valued adapter
     * @throws NullPointerException if {@code name} or {@code parser} is {@code null}
     * @throws IllegalArgumentException if {@code name} is empty
     */
    @NotNull
    @Contract(value = "_, _ -> new", pure = true)
    static Fragment of(@NotNull final String name, @NotNull final FragmentParser parser) {
        return new ParserFragment(name, parser);
    }
}
