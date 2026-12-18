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

package de.splatgames.aether.nodes.examples.signatures;

import de.splatgames.aether.nodes.combinator.Combinators;
import de.splatgames.aether.nodes.combinator.Grammar;
import de.splatgames.aether.nodes.combinator.OptionalSyntax;
import de.splatgames.aether.nodes.combinator.Syntax;
import de.splatgames.aether.nodes.combinator.SyntaxRef;
import de.splatgames.aether.nodes.lex.Token;
import de.splatgames.aether.nodes.parse.ParseResult;
import org.jetbrains.annotations.CheckReturnValue;
import org.jetbrains.annotations.NotNull;

import java.util.List;
import java.util.Objects;

/**
 * Defines the Java-like signature example as typed parser combinators.
 *
 * <p>The accepted type forms match {@link SigParser}: dotted names, generic arguments and array suffixes. Empty generic
 * argument lists are accepted. Combinator-separated lists reject a trailing comma, unlike the hand-written parser.
 * A root that does not match has a {@code null} value and one or more diagnostics; trailing input may preserve the
 * already matched value. {@link #parse(String)} provides fail-fast conversion.
 *
 * <p>Both generic argument groups and parameter lists use {@code between}, so each pair owns a parser nesting level.
 * The parameter parentheses consume one level: 511 generic groups inside a parameter are accepted by the default
 * 512-level limit, while the next group reports {@code AN0202}. The compiled grammar and its pure mapping functions
 * are immutable and thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see SigParser
 * @see SigKind
 */
public final class SigGrammar {

    /**
     * Recursive reference used for nested generic arguments.
     */
    // @formatter:off
    // @start region="sigGrammarType"
    @NotNull
    private static final SyntaxRef<TypeRef> TYPE = Combinators.ref("type");

    /**
     * Value-producing identifier token.
     */
    @NotNull
    private static final Syntax<String> IDENT = Combinators.text(SigKind.KINDS.kind(SigKind.IDENT));

    static {
        final Syntax<String> qualified = IDENT.then(token(SigKind.DOT).then(IDENT).many(),
                (@NotNull final String head, @NotNull final List<String> tail) -> {
                    final StringBuilder name = new StringBuilder(head);
                    for (final String part : tail) {
                        name.append('.').append(part);
                    }
                    return name.toString();
                });
        final Syntax<List<TypeRef>> generic = TYPE.separatedBy(token(SigKind.COMMA))
                .between(token(SigKind.LT), token(SigKind.GT));
        final OptionalSyntax<List<Token>> dimensions = token(SigKind.L_BRACKET)
                .followedBy(token(SigKind.R_BRACKET))
                .many();
        TYPE.set(qualified.then(generic.orElse(List.of()),
                        (@NotNull final String name, @NotNull final List<TypeRef> arguments) ->
                                new TypeRef(name, arguments, 0))
                .then(dimensions,
                        (@NotNull final TypeRef type, @NotNull final List<Token> brackets) ->
                                new TypeRef(type.name(), type.arguments(), brackets.size())));
    }
    // @end
    // @formatter:on

    // @formatter:off
    // @start region="sigGrammarMethod"
    /**
     * Immutable grammar for a complete Java-like method signature.
     */
    @NotNull
    public static final Grammar<MethodSig> METHOD = Grammar.of(SigKind.VOCABULARY,
            TYPE.then(IDENT,
                            (@NotNull final TypeRef returnType, @NotNull final String name) ->
                                    new MethodSig(returnType, name, List.of()))
                    .then(TYPE.then(IDENT, Param::new)
                                    .separatedBy(token(SigKind.COMMA))
                                    .between(token(SigKind.L_PAREN), token(SigKind.R_PAREN)),
                            (@NotNull final MethodSig head, @NotNull final List<Param> parameters) ->
                                    new MethodSig(head.returnType(), head.name(), parameters)));
    // @end
    // @formatter:on

    /**
     * Prevents instantiation of the static grammar holder.
     *
     * @throws AssertionError always
     */
    private SigGrammar() {
        throw new AssertionError("no instances");
    }

    /**
     * Parses a complete Java-like signature or throws its rendered diagnostics.
     *
     * @param text signature text
     * @return the parsed method signature
     * @throws NullPointerException if {@code text} is {@code null}
     * @throws de.splatgames.aether.nodes.diagnostic.DiagnosticException if lexing or parsing reports an error
     */
    @NotNull
    public static MethodSig parse(@NotNull final String text) {
        return tryParse(text).valueOrThrow();
    }

    /**
     * Parses a complete Java-like signature while retaining diagnostics.
     *
     * <p>Malformed non-null text produces a result instead of throwing. A root that cannot match has a {@code null}
     * value; a matched root followed by invalid trailing input retains its value.
     *
     * @param text signature text
     * @return the parse result, including status, diagnostics and any matched value
     * @throws NullPointerException if {@code text} is {@code null}
     */
    @NotNull
    @CheckReturnValue
    public static ParseResult<MethodSig> tryParse(@NotNull final String text) {
        // @formatter:off
        // @start region="sigGrammarParse"
        return METHOD.parse(SigKind.tokenize(Objects.requireNonNull(text, "text")));
        // @end
        // @formatter:on
    }

    /**
     * Creates a token combinator using the exact kind object registered by the shared vocabulary.
     *
     * @param kind declared signature kind
     * @return a combinator that consumes one token of {@code kind}
     * @throws NullPointerException if {@code kind} is {@code null}
     */
    @NotNull
    private static Syntax<Token> token(@NotNull final SigKind kind) {
        return Combinators.token(SigKind.KINDS.kind(Objects.requireNonNull(kind, "kind")));
    }
}
