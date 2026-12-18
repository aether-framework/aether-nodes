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

package de.splatgames.aether.nodes.examples.mote.part4;

import de.splatgames.aether.nodes.kind.EnumKinds;
import de.splatgames.aether.nodes.kind.KindDeclaration;
import de.splatgames.aether.nodes.kind.KindSpec;
import org.jetbrains.annotations.NotNull;

/**
 * Declares the Mote token and node vocabulary at the end of tutorial part four.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@SuppressWarnings("ImmutableEnumChecker")
enum MoteKind implements KindDeclaration {

    /**
     * ASCII identifier token.
     */
    IDENT(KindSpec.token().withDisplay("identifier")),
    /**
     * Decimal integer token.
     */
    INT(KindSpec.token().withDisplay("integer")),
    /**
     * Opening parenthesis.
     */
    L_PAREN(KindSpec.fixed("(")),
    /**
     * Closing parenthesis.
     */
    R_PAREN(KindSpec.fixed(")")),
    /**
     * Addition operator.
     */
    PLUS(KindSpec.fixed("+")),
    /**
     * Subtraction or prefix-negation operator.
     */
    MINUS(KindSpec.fixed("-")),
    /**
     * Multiplication operator.
     */
    STAR(KindSpec.fixed("*")),
    /**
     * Division operator.
     */
    SLASH(KindSpec.fixed("/")),

    /**
     * Boolean {@code true} keyword.
     */
    TRUE(KindSpec.keyword("true")),
    /**
     * Boolean {@code false} keyword.
     */
    FALSE(KindSpec.keyword("false")),
    /**
     * Quoted string token.
     */
    STRING(KindSpec.token().withDisplay("string")),
    /**
     * Equality operator.
     */
    EQ_EQ(KindSpec.fixed("==")),
    /**
     * Inequality operator.
     */
    BANG_EQ(KindSpec.fixed("!=")),
    /**
     * Less-than operator.
     */
    LT(KindSpec.fixed("<")),
    /**
     * Less-than-or-equal operator.
     */
    LT_EQ(KindSpec.fixed("<=")),
    /**
     * Greater-than operator.
     */
    GT(KindSpec.fixed(">")),
    /**
     * Greater-than-or-equal operator.
     */
    GT_EQ(KindSpec.fixed(">=")),
    /**
     * Short-circuit logical-and operator.
     */
    AMP_AMP(KindSpec.fixed("&&")),
    /**
     * Short-circuit logical-or operator.
     */
    PIPE_PIPE(KindSpec.fixed("||")),
    /**
     * Logical-negation operator.
     */
    BANG(KindSpec.fixed("!")),

    /**
     * Immutable-binding keyword.
     */
    LET(KindSpec.keyword("let")),
    /**
     * Mutable-binding keyword.
     */
    VAR(KindSpec.keyword("var")),
    /**
     * Conditional keyword.
     */
    IF(KindSpec.keyword("if")),
    /**
     * Alternative-branch keyword.
     */
    ELSE(KindSpec.keyword("else")),
    /**
     * Loop keyword.
     */
    WHILE(KindSpec.keyword("while")),
    /**
     * Opening brace.
     */
    L_BRACE(KindSpec.fixed("{")),
    /**
     * Closing brace.
     */
    R_BRACE(KindSpec.fixed("}")),
    /**
     * Statement terminator.
     */
    SEMI(KindSpec.fixed(";")),
    /**
     * Assignment operator.
     */
    EQ(KindSpec.fixed("=")),

    // @formatter:off
    // @start region="motePart4Tokens"
    /**
     * Function-declaration keyword.
     */
    FN(KindSpec.keyword("fn")),
    /**
     * Parameter or argument separator.
     */
    COMMA(KindSpec.fixed(",")),
    /**
     * Type-annotation separator.
     */
    COLON(KindSpec.fixed(":")),
    // @end
    // @formatter:on

    /**
     * Preserved whitespace trivia.
     */
    WHITESPACE(KindSpec.trivia()),
    /**
     * Preserved line comment.
     */
    COMMENT(KindSpec.comment()),
    /**
     * Token retaining an unrecognized source character.
     */
    UNKNOWN(KindSpec.errorToken()),
    /**
     * Required end-of-input token.
     */
    EOF(KindSpec.eof()),

    /**
     * Complete-file root node.
     */
    FILE(KindSpec.node()),
    /**
     * Binary-expression node.
     */
    BINARY(KindSpec.node()),
    /**
     * Prefix-expression node.
     */
    PREFIX(KindSpec.node()),
    /**
     * Parenthesized-expression node.
     */
    PAREN(KindSpec.node()),
    /**
     * Literal-expression node.
     */
    LITERAL(KindSpec.node()),
    /**
     * Name-expression node.
     */
    NAME(KindSpec.node()),

    /**
     * Binding-statement node.
     */
    LET_STMT(KindSpec.node()),
    /**
     * Semicolon-terminated expression-statement node.
     */
    EXPR_STMT(KindSpec.node()),
    /**
     * Braced block-expression node.
     */
    BLOCK(KindSpec.node()),
    /**
     * Conditional-expression node.
     */
    IF_EXPR(KindSpec.node()),
    /**
     * Loop-expression node.
     */
    WHILE_EXPR(KindSpec.node()),
    /**
     * Assignment-expression node.
     */
    ASSIGN(KindSpec.node()),

    // @formatter:off
    // @start region="motePart4Nodes"
    /**
     * Function-declaration node.
     */
    FUNCTION(KindSpec.node()),
    /**
     * Function-parameter node.
     */
    PARAM(KindSpec.node()),
    /**
     * Named type-annotation node.
     */
    TYPE(KindSpec.node()),
    /**
     * Function-call expression node.
     */
    CALL(KindSpec.node()),
    // @end
    // @formatter:on

    /**
     * Required parser recovery node.
     */
    ERROR(KindSpec.errorNode());

    /**
     * Enum-to-kind binding and complete vocabulary.
     */
    @NotNull
    static final EnumKinds<MoteKind> KINDS = EnumKinds.of(MoteKind.class);

    /**
     * Immutable declaration properties copied into the registry.
     */
    @NotNull
    private final KindSpec spec;

    /**
     * Creates one Mote kind declaration.
     *
     * @param spec the immutable kind properties
     */
    MoteKind(@NotNull final KindSpec spec) {
        this.spec = spec;
    }

    /**
     * Returns properties copied into the Mote registry.
     *
     * @return the immutable kind specification
     */
    @NotNull
    @Override
    public KindSpec spec() {
        return this.spec;
    }
}
