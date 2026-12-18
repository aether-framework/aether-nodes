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

import de.splatgames.aether.nodes.parse.NestingScope;
import de.splatgames.aether.nodes.parse.ParseResult;
import de.splatgames.aether.nodes.parse.Parser;
import de.splatgames.aether.nodes.parse.Parsing;
import de.splatgames.aether.nodes.parse.grammar.ParserBase;
import org.jetbrains.annotations.CheckReturnValue;
import org.jetbrains.annotations.NotNull;

import java.util.List;
import java.util.Objects;

/**
 * Parses a small Java-like method signature with a hand-written, value-producing grammar.
 *
 * <p>The accepted shape is a return type, a method name and a parenthesized parameter list. Types may have dotted
 * names, generic arguments and array suffixes. Parameter and generic-argument lists accept a trailing comma, and an
 * empty generic list such as {@code List<>} produces a type with no arguments. These two details intentionally differ
 * from {@link SigGrammar}, which rejects a trailing comma.
 *
 * <p>{@link #tryParse(String)} retains a recovered value after ordinary syntax errors. Missing identifiers become empty
 * names and malformed list elements may be omitted. Its status is {@code COMPLETE} without errors, {@code INCOMPLETE}
 * when every error is at end of input, and {@code INVALID} otherwise. The value is {@code null} only when parsing
 * aborts because a resource limit is exhausted. {@link #parse(String)} is the fail-fast form.
 *
 * <p>Each generic group enters a nesting scope. Up to 512 nested groups are accepted by the default parser options;
 * deeper input reports {@code AN0202} once and skips the balanced group as one error node. Work is linear in the token
 * count. The class has no mutable state shared between calls and is thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see SigGrammar
 * @see SigKind
 */
public final class SigParser extends ParserBase<SigKind> {

    /**
     * Adapts one parser invocation to the signature kind mapping.
     *
     * @param parser parser that owns the cursor and diagnostics
     * @throws NullPointerException if {@code parser} is {@code null}
     */
    private SigParser(@NotNull final Parser parser) {
        super(Objects.requireNonNull(parser, "parser"), SigKind.KINDS);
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
     * Parses a complete Java-like signature while preserving diagnostics and recovered values.
     *
     * <p>Malformed non-null text produces a result instead of throwing. Diagnostics and recovered values use UTF-16
     * offsets into an independent source unit named {@value SigKind#UNIT_NAME}.
     *
     * @param text signature text
     * @return the parse result, including status, diagnostics and any recovered value
     * @throws NullPointerException if {@code text} is {@code null}
     */
    @NotNull
    @CheckReturnValue
    public static ParseResult<MethodSig> tryParse(@NotNull final String text) {
        // @formatter:off
        // @start region="sigParserParse"
        return Parsing.parse(SigKind.tokenize(Objects.requireNonNull(text, "text")), SigParser::new, SigParser::method);
        // @end
        // @formatter:on
    }

    // @formatter:off
    // @start region="sigParserMethod"
    /**
     * Parses the root production without requiring fail-fast handling.
     *
     * @return a complete or recovered method value
     */
    @NotNull
    MethodSig method() {
        final TypeRef returnType = this.type();
        final String name = this.takeText(SigKind.IDENT);
        this.expect(SigKind.L_PAREN);
        final List<Param> parameters = this.separated(
                SigKind.COMMA, SigKind.R_PAREN, this.set(SigKind.IDENT), this::parameter);
        this.expect(SigKind.R_PAREN);
        return new MethodSig(returnType, name, parameters);
    }

    /**
     * Parses one named parameter for the surrounding separated-list helper.
     *
     * @return the parameter value, using an empty name after recovery
     */
    @NotNull
    private Param parameter() {
        return new Param(this.type(), this.takeText(SigKind.IDENT));
    }
    // @end
    // @formatter:on

    // @formatter:off
    // @start region="sigParserType"
    /**
     * Parses a dotted type name, an optional guarded argument group and array suffixes.
     *
     * @return the complete or recovered type value
     */
    @NotNull
    private TypeRef type() {
        final StringBuilder name = new StringBuilder(this.takeText(SigKind.IDENT));
        while (this.eat(SigKind.DOT)) {
            name.append('.').append(this.takeText(SigKind.IDENT));
        }

        final List<TypeRef> arguments;
        if (this.at(SigKind.LT)) {
            try (final NestingScope nesting = this.nest()) {
                if (nesting.overflowed()) {
                    arguments = List.of();
                } else {
                    this.bump();
                    arguments = this.separated(
                            SigKind.COMMA, SigKind.GT, this.set(SigKind.IDENT), this::type);
                    this.expect(SigKind.GT);
                }
            }
        } else {
            arguments = List.of();
        }

        final int[] dimensions = {0};
        while (this.eat(SigKind.L_BRACKET)) {
            this.expect(SigKind.R_BRACKET);
            dimensions[0]++;
        }
        return new TypeRef(name.toString(), arguments, dimensions[0]);
    }
    // @end
    // @formatter:on
}
