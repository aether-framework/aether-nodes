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

package de.splatgames.aether.nodes.lex;

import de.splatgames.aether.nodes.kind.KindDeclaration;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;

import java.util.Objects;

/**
 * Scans one token at a time and returns declarations from a language's kind enum.
 *
 * <p>The scanning contract is identical to {@link Lexer}, except that {@link #next(LexContext)} returns the enum
 * constant mapped by {@link Lexer#of}. Implementations are stateless and safe to share across threads and restarts;
 * all input-dependent state belongs in {@link LexContext#modes()}.
 *
 * <h2>Usage</h2>
 * <!-- @formatter:off -->
 * {@snippet lang=java id=enumLexer :
 * final EnumLexer<TinyKind> enumLexer = cx -> {
 *     cx.eatWhile(CharClass.ASCII_IDENT_PART);
 *     return TinyKind.IDENT;
 * };
 * final Lexer lexer = Lexer.of(KINDS, enumLexer);
 * return Tokenizer.tokenize(unit, KINDS.vocabulary(), lexer).size();
 * }
 * <!-- @formatter:on -->
 *
 * <h2>Lifecycle</h2>
 * The driver owns the supplied context. It is valid only during the callback and must not be retained. Malformed source
 * becomes a token and diagnostic rather than an exception. Exceptions other than {@link LexerContractException}
 * propagate unchanged.
 *
 * <h2>Thread safety</h2>
 * Implementations must be immutable or otherwise safe for concurrent calls with distinct contexts.
 *
 * @param <E> the language's enum declaration type
 * @author Erik Pförtner
 * @since 0.1.0
 * @see Lexer#of(de.splatgames.aether.nodes.kind.EnumKinds, EnumLexer)
 */
@FunctionalInterface
@ApiStatus.OverrideOnly
public interface EnumLexer<E extends Enum<E> & KindDeclaration> {

    /**
     * Scans exactly one non-virtual token beginning at the context's token start.
     *
     * <p>The callback consumes at least one UTF-16 unit and returns a non-null token declaration that is neither EOF
     * nor virtual. It never throws for malformed input.
     *
     * @param cx the thread-confined context valid only for this call
     * @return the declaration of the consumed token
     */
    @NotNull
    E next(@NotNull final LexContext cx);

    /**
     * Completes a successful run at its exclusive range end.
     *
     * <p>The callback runs once, may emit virtual tokens and diagnostics, and cannot consume input. It is not called
     * after a token-limit or reported contract abort.
     *
     * @param cx the thread-confined context positioned at the range end
     * @throws NullPointerException if {@code cx} is {@code null}
     */
    default void finish(@NotNull final LexContext cx) {
        Objects.requireNonNull(cx, "cx");
    }

    /**
     * Reports whether a token with the supplied starting modes is a legal restart point.
     *
     * <p>The callback is pure and free of side effects. The default accepts exactly base stacks.
     *
     * @param modes the token's immutable starting modes
     * @return {@code true} exactly when scanning may restart with {@code modes}
     * @throws NullPointerException if {@code modes} is {@code null}
     */
    @Contract(pure = true)
    default boolean isRestartable(@NotNull final ModeStack modes) {
        return Objects.requireNonNull(modes, "modes").isBase();
    }
}
