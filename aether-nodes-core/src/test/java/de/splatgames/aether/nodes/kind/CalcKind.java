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

package de.splatgames.aether.nodes.kind;

import org.jetbrains.annotations.NotNull;

/**
 * Declares the shared syntax-kind fixture used by kind-package tests.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@SuppressWarnings({"ImmutableEnumChecker", "NotJavadoc"})
enum CalcKind implements KindDeclaration {

    /**
     * Represents a numeric literal token.
     */
    NUMBER(KindSpec.token().withDisplay("number")),

    /**
     * Represents an identifier token.
     */
    IDENT(KindSpec.token()),

    /**
     * Represents the {@code let} keyword.
     */
    LET(KindSpec.keyword("let")),

    /**
     * Represents the {@code in} keyword.
     */
    IN(KindSpec.keyword("in")),

    /**
     * Represents the contextual {@code version} keyword.
     */
    VERSION(KindSpec.contextual("version")),

    /**
     * Represents the addition operator.
     */
    PLUS(KindSpec.fixed("+")),

    /**
     * Represents the subtraction operator.
     */
    MINUS(KindSpec.fixed("-")),

    /**
     * Represents the multiplication operator.
     */
    STAR(KindSpec.fixed("*")),

    /**
     * Represents the exponentiation operator.
     */
    STAR_STAR(KindSpec.fixed("**")),

    /**
     * Represents the less-than operator.
     */
    LT(KindSpec.fixed("<")),

    /**
     * Represents the shift-left-and-assign operator.
     */
    LT_LT_EQ(KindSpec.fixed("<<=")),

    /**
     * Represents the shift-left operator.
     */
    LT_LT(KindSpec.fixed("<<")),

    /**
     * Represents the less-than-or-equal operator.
     */
    LT_EQ(KindSpec.fixed("<=")),

    /**
     * Represents an opening parenthesis.
     */
    L_PAREN(KindSpec.fixed("(")),

    /**
     * Represents a closing parenthesis.
     */
    R_PAREN(KindSpec.fixed(")")),

    /**
     * Represents an opening square bracket.
     */
    L_BRACKET(KindSpec.fixed("[")),

    /**
     * Represents a closing square bracket.
     */
    R_BRACKET(KindSpec.fixed("]")),

    /**
     * Represents an opening curly bracket without a matching fixture closer.
     */
    L_CURLY(KindSpec.fixed("{")),

    /**
     * Represents whitespace trivia.
     */
    WHITESPACE(KindSpec.trivia()),

    /**
     * Represents ordinary line-comment trivia.
     */
    LINE_COMMENT(KindSpec.comment()),

    /**
     * Represents documentation-comment trivia.
     */
    DOC_COMMENT(KindSpec.docComment()),

    /**
     * Represents a virtual indentation token.
     */
    INDENT(KindSpec.virtual()),

    /**
     * Represents an unrecognized input token.
     */
    UNKNOWN(KindSpec.errorToken()),

    /**
     * Represents the end-of-input token.
     */
    EOF(KindSpec.eof()),

    /**
     * Represents a binary-expression node.
     */
    BINARY(KindSpec.node()),

    /**
     * Represents a recovered error node and exercises a constant-specific class body.
     */
    ERROR(KindSpec.errorNode()) {
        /**
         * Returns a fresh equivalent error-node specification.
         *
         * @return an error-node specification
         */
        @NotNull
        @Override
        public KindSpec spec() {
            return KindSpec.errorNode();
        }
    };

    /**
     * Maps constants to one isolated registry in ordinal order.
     */
    static final EnumKinds<CalcKind> KINDS = EnumKinds.of(CalcKind.class);

    /**
     * Retains the specification returned during enum registration.
     */
    @NotNull
    private final KindSpec spec;

    /**
     * Creates one declaration fixture constant.
     *
     * @param spec the specification returned during registration
     */
    CalcKind(@NotNull final KindSpec spec) {
        this.spec = spec;
    }

    /**
     * Returns the immutable specification for this declaration.
     *
     * @return the retained specification
     */
    @NotNull
    @Override
    public KindSpec spec() {
        return this.spec;
    }
}
