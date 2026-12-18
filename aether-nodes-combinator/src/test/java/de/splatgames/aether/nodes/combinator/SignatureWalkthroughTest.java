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

package de.splatgames.aether.nodes.combinator;

import de.splatgames.aether.nodes.diagnostic.Diagnostic;
import de.splatgames.aether.nodes.parse.ParseResult;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static de.splatgames.aether.nodes.combinator.ExpressionFixture.EK.COMMA;
import static de.splatgames.aether.nodes.combinator.ExpressionFixture.EK.DOT;
import static de.splatgames.aether.nodes.combinator.ExpressionFixture.EK.GT;
import static de.splatgames.aether.nodes.combinator.ExpressionFixture.EK.IDENT;
import static de.splatgames.aether.nodes.combinator.ExpressionFixture.EK.LP;
import static de.splatgames.aether.nodes.combinator.ExpressionFixture.EK.LT;
import static de.splatgames.aether.nodes.combinator.ExpressionFixture.EK.L_BRACKET;
import static de.splatgames.aether.nodes.combinator.ExpressionFixture.EK.RP;
import static de.splatgames.aether.nodes.combinator.ExpressionFixture.EK.R_BRACKET;
import static de.splatgames.aether.nodes.combinator.ExpressionFixture.kind;
import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Exercises the documented JVM-like signature grammar as an integrated combinator walkthrough.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class SignatureWalkthroughTest {

    @Test
    @DisplayName("signature grammar parses simple and nested generic array types")
    void parsesValidSignatures() {
        final Grammar<MethodSig> grammar = signature(false);

        final ParseResult<MethodSig> simple = grammar.parse(ExpressionFixture.tokens("void run()"));
        final ParseResult<MethodSig> nested = grammar.parse(ExpressionFixture.tokens(
                "java.util.Map<String, List<int>>[] foo(int a, String[] b)"));

        assertAll(
                () -> assertThat(simple.value()).isEqualTo(new MethodSig(
                        new TypeRef("void", List.of(), 0), "run", List.of())),
                () -> assertThat(simple.diagnostics()).isEmpty(),
                () -> assertThat(nested.value()).isEqualTo(new MethodSig(
                        new TypeRef("java.util.Map", List.of(
                                new TypeRef("String", List.of(), 0),
                                new TypeRef("List", List.of(
                                        new TypeRef("int", List.of(), 0)), 0)), 1),
                        "foo", List.of(
                                new Param(new TypeRef("int", List.of(), 0), "a"),
                                new Param(new TypeRef("String", List.of(), 1), "b")))),
                () -> assertThat(nested.diagnostics()).isEmpty());
    }

    @Test
    @DisplayName("signature grammar reports trailing-comma and missing-comma parameters")
    void recoversMalformedParameters() {
        final Grammar<MethodSig> grammar = signature(false);

        final ParseResult<MethodSig> trailing = grammar.parse(
                ExpressionFixture.tokens("void f(int a,)"));
        final ParseResult<MethodSig> missing = grammar.parse(
                ExpressionFixture.tokens("void f(int a b)"));

        assertAll(
                () -> assertThat(trailing.value()).isNull(),
                () -> assertThat(messages(trailing).getFirst()).isEqualTo("expected identifier, found `)`"),
                () -> assertThat(missing.value()).isNull(),
                () -> assertThat(messages(missing).getFirst()).isEqualTo("expected `,`, found `b`"));
    }

    @Test
    @DisplayName("between expresses generic argument delimiters without changing valid values")
    void parsesGenericArgumentsWithBetween() {
        final String input = "java.util.Map<String, List<int>>[] foo(int a, String[] b)";
        final ParseResult<MethodSig> sequence = signature(false).parse(ExpressionFixture.tokens(input));
        final ParseResult<MethodSig> between = signature(true).parse(ExpressionFixture.tokens(input));

        assertAll(
                () -> assertThat(between.value()).isEqualTo(sequence.value()),
                () -> assertThat(between.diagnostics()).isEmpty());
    }

    /**
     * Builds the recursive signature grammar.
     *
     * @param genericBetween whether generic arguments use {@link OptionalSyntax#between(Syntax, Syntax)}
     * @return a fresh immutable grammar
     */
    @NotNull
    private static Grammar<MethodSig> signature(final boolean genericBetween) {
        final Syntax<String> identifier = Combinators.text(kind(IDENT));
        final Syntax<String> qualifiedName = identifier.then(
                Combinators.token(kind(DOT)).then(identifier).many(),
                (head, tail) -> head + tail.stream().map(part -> "." + part).reduce("", String::concat));
        final SyntaxRef<TypeRef> type = Combinators.ref("type");
        final OptionalSyntax<List<TypeRef>> separatedArguments = type.separatedBy(
                Combinators.token(kind(COMMA)));
        final Syntax<List<TypeRef>> arguments;
        if (genericBetween) {
            arguments = separatedArguments.between(
                    Combinators.token(kind(LT)), Combinators.token(kind(GT)));
        } else {
            arguments = Combinators.token(kind(LT)).then(separatedArguments)
                    .followedBy(Combinators.token(kind(GT)));
        }
        final Syntax<?> dimension = Combinators.token(kind(L_BRACKET))
                .followedBy(Combinators.token(kind(R_BRACKET)));
        type.set(qualifiedName.then(arguments.optional(), NamedType::new)
                .then(dimension.many(), (named, dimensions) -> new TypeRef(
                        named.name(), named.arguments() == null ? List.of() : named.arguments(),
                        dimensions.size())));

        final Syntax<Param> parameter = type.then(identifier, Param::new);
        final Syntax<List<Param>> parameters = parameter.separatedBy(Combinators.token(kind(COMMA)))
                .between(Combinators.token(kind(LP)), Combinators.token(kind(RP)));
        final Syntax<MethodHead> head = type.then(identifier, MethodHead::new);
        return Grammar.of(ExpressionFixture.vocabulary(),
                head.then(parameters, (method, params) -> new MethodSig(
                        method.returnType(), method.name(), params)));
    }

    /**
     * Extracts visible diagnostic messages in report order.
     *
     * @param result the parse result
     * @return an immutable message list
     */
    @NotNull
    private static List<String> messages(@NotNull final ParseResult<?> result) {
        final List<String> messages = new ArrayList<>();
        for (final Diagnostic diagnostic : result.diagnostics()) {
            messages.add(diagnostic.message().toPlainString());
        }
        return List.copyOf(messages);
    }

    /**
     * Represents one parsed type.
     *
     * @param name the qualified type name
     * @param arguments generic arguments in source order
     * @param dimensions array dimension count
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record TypeRef(@NotNull String name, @NotNull List<TypeRef> arguments, int dimensions) {
    }

    /**
     * Represents one parsed method parameter.
     *
     * @param type the parameter type
     * @param name the parameter name
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record Param(@NotNull TypeRef type, @NotNull String name) {
    }

    /**
     * Represents one complete parsed method signature.
     *
     * @param returnType the return type
     * @param name the method name
     * @param params parameters in source order
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record MethodSig(@NotNull TypeRef returnType, @NotNull String name,
                             @NotNull List<Param> params) {
    }

    /**
     * Retains a type name and nullable optional generic arguments during composition.
     *
     * @param name the qualified type name
     * @param arguments generic arguments, or {@code null} when absent
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record NamedType(@NotNull String name, @Nullable List<TypeRef> arguments) {
    }

    /**
     * Retains a return type and method name during composition.
     *
     * @param returnType the return type
     * @param name the method name
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record MethodHead(@NotNull TypeRef returnType, @NotNull String name) {
    }
}
