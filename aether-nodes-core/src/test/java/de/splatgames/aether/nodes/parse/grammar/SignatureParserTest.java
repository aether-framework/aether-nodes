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

package de.splatgames.aether.nodes.parse.grammar;

import de.splatgames.aether.nodes.diagnostic.DiagnosticException;
import de.splatgames.aether.nodes.diagnostic.report.Diagnostics;
import de.splatgames.aether.nodes.kind.EnumKinds;
import de.splatgames.aether.nodes.lex.TokenBuffer;
import de.splatgames.aether.nodes.parse.InputStatus;
import de.splatgames.aether.nodes.parse.NestingScope;
import de.splatgames.aether.nodes.parse.ParseCodes;
import de.splatgames.aether.nodes.parse.ParseOptions;
import de.splatgames.aether.nodes.parse.ParseResult;
import de.splatgames.aether.nodes.parse.Parser;
import de.splatgames.aether.nodes.parse.Parsing;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Exercises a complete resilient signature grammar built on {@link ParserBase}.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class SignatureParserTest {

    @Test
    @DisplayName("a Java-shaped signature parses into the literal record structure")
    void parsesSignatureRecord() {
        final ParseResult<Signature> result = parse(
                "void foo(String s, int[] a)", ParseOptions.forTests());

        final String expected = "Signature[returnType=Type[name=void, arguments=[], arrayDepth=0], "
                + "name=foo, parameters=[Parameter[type=Type[name=String, arguments=[], arrayDepth=0], name=s], "
                + "Parameter[type=Type[name=int, arguments=[], arrayDepth=1], name=a]]]";
        assertAll(
                () -> assertThat(result.value()).hasToString(expected),
                () -> assertThat(result.status()).isEqualTo(InputStatus.COMPLETE),
                () -> assertThat(result.diagnostics()).isEmpty());
    }

    @Test
    @DisplayName("a truncated parameter list is incomplete with one stable closer-or-separator diagnostic")
    void classifiesTruncatedSignatureAsIncomplete() {
        final String text = "void foo(String s, int[] a";
        final ParseResult<Signature> result = parse(text, ParseOptions.forTests());
        final var diagnostic = result.diagnostics().getFirst();

        assertAll(
                () -> assertThat(result.status()).isEqualTo(InputStatus.INCOMPLETE),
                () -> assertThat(result.diagnostics()).hasSize(1),
                () -> assertThat(diagnostic.message().toPlainString())
                        .isEqualTo("expected `)` or `,`, found end of input"),
                () -> assertThat(diagnostic.anchorSpan()).isNotNull().satisfies(span -> assertAll(
                        () -> assertThat(span.start()).isEqualTo(26),
                        () -> assertThat(span.end()).isEqualTo(26))),
                () -> assertThatThrownBy(result::valueOrThrow)
                        .isInstanceOf(DiagnosticException.class));
    }

    @Test
    @DisplayName("nested generic result types parse through nested separated calls")
    void parsesNestedGenericTypes() {
        final ParseResult<Signature> result = parse(
                "List<Map<K, V>> get()", ParseOptions.forTests());

        assertAll(
                () -> assertThat(result.value().returnType()).hasToString(
                        "Type[name=List, arguments=[Type[name=Map, arguments=[Type[name=K, arguments=[], "
                                + "arrayDepth=0], Type[name=V, arguments=[], arrayDepth=0]], arrayDepth=0]], "
                                + "arrayDepth=0]"),
                () -> assertThat(result.value().name()).isEqualTo("get"),
                () -> assertThat(result.value().parameters()).isEmpty(),
                () -> assertThat(result.diagnostics()).isEmpty());
    }

    @Test
    @DisplayName("five-thousand nested generic groups stop at maxNesting with one AN0202")
    void boundsDeepGenericNesting() {
        final String text = "A<".repeat(5_000) + "Z" + ">".repeat(5_000) + " f()";

        final ParseResult<Signature> result = parse(text,
                ParseOptions.forTests().withMaxNesting(64).withFuel(Integer.MAX_VALUE));

        assertAll(
                () -> assertThat(result.diagnostics()).extracting(diagnostic -> diagnostic.code())
                        .containsExactly(ParseCodes.NESTING_TOO_DEEP),
                () -> assertThat(result.aborted()).isFalse(),
                () -> assertThat(result.endPosition()).isGreaterThan(0));
    }

    /**
     * Tokenizes and parses one signature with explicit settings.
     *
     * @param text the complete signature source
     * @param options parser settings
     * @return the immutable value parse result
     */
    @NotNull
    private static ParseResult<Signature> parse(@NotNull final String text, @NotNull final ParseOptions options) {
        final TokenBuffer tokens = GrammarParsers.tokens(text);
        return Parsing.parse(tokens, options, Diagnostics.create(),
                parser -> new SignatureParser(parser, GrammarKind.KINDS), SignatureParser::signature);
    }

    /**
     * Parses types, parameter lists and complete signatures.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class SignatureParser extends ParserBase<GrammarKind> {

        /**
         * Creates one signature grammar.
         *
         * @param parser the parser cursor
         * @param kinds the enum binding
         */
        private SignatureParser(@NotNull final Parser parser, @NotNull final EnumKinds<GrammarKind> kinds) {
            super(parser, kinds);
        }

        /**
         * Parses one complete method signature.
         *
         * @return the recovered signature value
         */
        @NotNull
        private Signature signature() {
            final Type returnType = this.type();
            final String name = this.takeText(GrammarKind.IDENT);
            this.expect(GrammarKind.L_PAREN);
            final List<Parameter> parameters = this.separated(
                    GrammarKind.COMMA, GrammarKind.R_PAREN,
                    this.set(GrammarKind.IDENT), this::parameter);
            this.expect(GrammarKind.R_PAREN);
            return new Signature(returnType, name, parameters);
        }

        /**
         * Parses one named parameter.
         *
         * @return the recovered parameter value
         */
        @NotNull
        private Parameter parameter() {
            final Type type = this.type();
            final String name = this.takeText(GrammarKind.IDENT);
            return new Parameter(type, name);
        }

        /**
         * Parses one identifier type with optional generic arguments and array suffixes.
         *
         * @return the recovered type value
         */
        @NotNull
        private Type type() {
            final String name = this.takeText(GrammarKind.IDENT);
            List<Type> arguments = List.of();
            if (this.at(GrammarKind.LT)) {
                try (final NestingScope scope = this.nest()) {
                    if (scope.overflowed()) {
                        return new Type(name, arguments, 0);
                    }
                    this.expect(GrammarKind.LT);
                    arguments = this.separated(
                            GrammarKind.COMMA, GrammarKind.GT,
                            this.set(GrammarKind.IDENT), this::type);
                    this.expect(GrammarKind.GT);
                }
            }
            int arrayDepth = 0;
            while (this.eat(GrammarKind.L_BRACKET)) {
                this.expect(GrammarKind.R_BRACKET);
                arrayDepth++;
            }
            return new Type(name, arguments, arrayDepth);
        }
    }

    /**
     * Represents one parsed signature.
     *
     * @param returnType the recovered return type
     * @param name the recovered method name
     * @param parameters parameters in source order
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record Signature(@NotNull Type returnType, @NotNull String name,
                             @NotNull List<Parameter> parameters) {
    }

    /**
     * Represents one parsed parameter.
     *
     * @param type the recovered parameter type
     * @param name the recovered parameter name
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record Parameter(@NotNull Type type, @NotNull String name) {
    }

    /**
     * Represents one parsed nominal type.
     *
     * @param name the recovered type name
     * @param arguments generic arguments in source order
     * @param arrayDepth the number of complete array suffixes
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record Type(@NotNull String name, @NotNull List<Type> arguments, int arrayDepth) {
    }
}
