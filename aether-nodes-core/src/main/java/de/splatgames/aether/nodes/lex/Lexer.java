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

import de.splatgames.aether.nodes.kind.EnumKinds;
import de.splatgames.aether.nodes.kind.KindDeclaration;
import de.splatgames.aether.nodes.kind.SyntaxKind;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.CheckReturnValue;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;

import java.util.Objects;

/**
 * Defines the stateless callback used by the framework-owned lexer driver.
 *
 * <p>{@link #next(LexContext)} scans exactly one token beginning at {@link LexContext#tokenStart()}. It consumes at
 * least one UTF-16 unit and returns a registered token kind from the run's vocabulary. EOF and virtual kinds cannot be
 * returned; virtual tokens use {@link LexContext#emitVirtual(SyntaxKind)}. A violation becomes {@code AN0108} under
 * {@link GrammarBugPolicy#REPORT} or propagates as {@link LexerContractException} under
 * {@link GrammarBugPolicy#THROW}. Malformed source itself never throws: the callback returns an error-token kind and
 * reports a diagnostic.
 *
 * <h2>Usage</h2>
 * <!-- @formatter:off -->
 * {@snippet lang=java id=handWrittenLexer :
 * final Lexer lexer = cx -> {
 *     if (cx.eatIf(CharClass.ASCII_IDENT_START)) {
 *         cx.eatWhile(CharClass.ASCII_IDENT_PART);
 *         return KINDS.kind(TinyKind.IDENT);
 *     }
 *     cx.advanceCodePoint();
 *     return KINDS.kind(TinyKind.ERROR_TOKEN);
 * };
 * final TokenBuffer tokens = Tokenizer.tokenize(unit, KINDS.vocabulary(), lexer);
 * return tokens.dump();
 * }
 * <!-- @formatter:on -->
 *
 * <h2>State and lifecycle</h2>
 * Implementations keep all input-dependent state in {@link LexContext#modes()} and do not retain a context after a
 * callback returns. {@link #finish(LexContext)} runs only after a successful scan reaches the configured range end.
 * {@link #isRestartable(ModeStack)} may be queried for any immutable stack and is pure.
 *
 * <h2>Thread safety</h2>
 * Implementations are stateless, immutable and safe for concurrent runs with distinct contexts. The driver may share
 * one instance across source units and restarts.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see LexContext
 * @see Tokenizer
 */
@FunctionalInterface
@ApiStatus.OverrideOnly
public interface Lexer {

    /**
     * Scans exactly one non-virtual token beginning at the context's token start.
     *
     * <p>The callback consumes at least one UTF-16 unit and returns a non-null token kind that belongs to the run's
     * vocabulary registry and is neither EOF nor virtual. It never throws for malformed source text.
     *
     * @param cx the thread-confined context valid only for this call
     * @return the kind of the consumed token
     */
    @NotNull
    SyntaxKind next(@NotNull final LexContext cx);

    /**
     * Completes a successful run at its exclusive range end.
     *
     * <p>The callback runs once before EOF is appended. It may queue virtual tokens and diagnostics but cannot consume
     * input. It is not called after a token-limit abort or a contract violation reported as a diagnostic.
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

    /**
     * Adapts a language enum callback to registered syntax kinds without retaining run state.
     *
     * <p>Scanning, finishing and restart queries delegate directly. A null declaration returned by the delegate is
     * represented as a {@link LexerContractException}; a declaration foreign to {@code kinds} remains API misuse and
     * propagates the mapping's {@link IllegalArgumentException}.
     *
     * @param <E> the language's enum declaration type
     * @param kinds the enum-to-registry mapping
     * @param lexer the stateless enum callback
     * @return a new immutable adapter
     * @throws NullPointerException if {@code kinds} or {@code lexer} is {@code null}
     */
    @NotNull
    @CheckReturnValue
    @Contract(value = "_, _ -> new", pure = true)
    static <E extends Enum<E> & KindDeclaration> Lexer of(@NotNull final EnumKinds<E> kinds,
                                                          @NotNull final EnumLexer<E> lexer) {
        Objects.requireNonNull(kinds, "kinds");
        Objects.requireNonNull(lexer, "lexer");
        return new EnumLexerAdapter<>(kinds, lexer);
    }
}


/**
 * Adapts one enum lexer and its mapping without retaining per-run state.
 *
 * @param <E> the language's enum declaration type
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class EnumLexerAdapter<E extends Enum<E> & KindDeclaration> implements Lexer {

    /**
     * Enum-to-registry mapping used for every returned declaration.
     */
    @NotNull
    private final EnumKinds<E> kinds;

    /**
     * Stateless enum callback receiving driver contexts.
     */
    @NotNull
    private final EnumLexer<E> lexer;

    /**
     * Creates an adapter from already validated factory arguments.
     *
     * @param kinds the enum-to-registry mapping
     * @param lexer the stateless enum callback
     */
    EnumLexerAdapter(@NotNull final EnumKinds<E> kinds, @NotNull final EnumLexer<E> lexer) {
        this.kinds = kinds;
        this.lexer = lexer;
    }

    /**
     * Delegates one scan and maps its non-null declaration.
     *
     * @param cx the active lexer context
     * @return the registered kind for the returned enum constant
     * @throws NullPointerException if {@code cx} is {@code null}
     * @throws LexerContractException if the delegate returns {@code null}
     */
    @NotNull
    @Override
    public SyntaxKind next(@NotNull final LexContext cx) {
        Objects.requireNonNull(cx, "cx");
        final E declaration = this.lexer.next(cx);
        if (declaration == null) {
            throw cx.contractViolation("lexer returned null; return a registered non-virtual token kind");
        }
        return this.kinds.kind(declaration);
    }

    /**
     * Delegates successful-run completion.
     *
     * @param cx the context positioned at the range end
     * @throws NullPointerException if {@code cx} is {@code null}
     */
    @Override
    public void finish(@NotNull final LexContext cx) {
        this.lexer.finish(Objects.requireNonNull(cx, "cx"));
    }

    /**
     * Delegates restart capability testing.
     *
     * @param modes the candidate starting modes
     * @return the delegate's restart decision
     * @throws NullPointerException if {@code modes} is {@code null}
     */
    @Override
    @Contract(pure = true)
    public boolean isRestartable(@NotNull final ModeStack modes) {
        return this.lexer.isRestartable(Objects.requireNonNull(modes, "modes"));
    }
}
