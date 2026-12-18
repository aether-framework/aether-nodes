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

import de.splatgames.aether.nodes.kind.EnumKinds;
import de.splatgames.aether.nodes.kind.KindDeclaration;
import de.splatgames.aether.nodes.kind.KindSpec;
import org.jetbrains.annotations.NotNull;

/**
 * Declares token and node kinds shared by Pratt parser tests.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@SuppressWarnings("ImmutableEnumChecker")
enum PrattKind implements KindDeclaration {

    /**
     * Number literal token.
     */
    NUMBER(KindSpec.token().withDisplay("number")),

    /**
     * Identifier token.
     */
    IDENT(KindSpec.token()),

    /**
     * Addition token.
     */
    PLUS(KindSpec.fixed("+")),

    /**
     * Subtraction and negation token.
     */
    MINUS(KindSpec.fixed("-")),

    /**
     * Multiplication token.
     */
    STAR(KindSpec.fixed("*")),

    /**
     * Postfix bang token.
     */
    BANG(KindSpec.fixed("!")),

    /**
     * Assignment token.
     */
    EQ(KindSpec.fixed("=")),

    /**
     * Equality token.
     */
    EQ_EQ(KindSpec.fixed("==")),

    /**
     * Less-than token.
     */
    LT(KindSpec.fixed("<")),

    /**
     * Greater-than token.
     */
    GT(KindSpec.fixed(">")),

    /**
     * Synthetic glued shift token.
     */
    SHR(KindSpec.fixed(">>")),

    /**
     * Ternary question token.
     */
    QUESTION(KindSpec.fixed("?")),

    /**
     * Ternary separator token.
     */
    COLON(KindSpec.fixed(":")),

    /**
     * Opening parenthesis token.
     */
    L_PAREN(KindSpec.fixed("(")),

    /**
     * Closing parenthesis token.
     */
    R_PAREN(KindSpec.fixed(")")),

    /**
     * Opening bracket token.
     */
    L_BRACKET(KindSpec.fixed("[")),

    /**
     * Closing bracket token.
     */
    R_BRACKET(KindSpec.fixed("]")),

    /**
     * Comma token.
     */
    COMMA(KindSpec.fixed(",")),

    /**
     * Whitespace trivia token.
     */
    WHITESPACE(KindSpec.trivia()),

    /**
     * Required end-of-input token.
     */
    EOF(KindSpec.eof()),

    /**
     * Required error token.
     */
    UNKNOWN(KindSpec.errorToken()),

    /**
     * Parse root node.
     */
    ROOT(KindSpec.node()),

    /**
     * Literal or identifier node.
     */
    LITERAL(KindSpec.node()),

    /**
     * Binary operator node.
     */
    BINARY(KindSpec.node()),

    /**
     * Non-associative comparison node.
     */
    COMPARISON(KindSpec.node()),

    /**
     * Prefix operator node.
     */
    PREFIX(KindSpec.node()),

    /**
     * Postfix operator node.
     */
    POSTFIX(KindSpec.node()),

    /**
     * Delimited index node.
     */
    INDEX(KindSpec.node()),

    /**
     * Ternary conditional node.
     */
    CONDITIONAL(KindSpec.node()),

    /**
     * Parenthesized expression node.
     */
    PAREN(KindSpec.node()),

    /**
     * Required error node.
     */
    ERROR(KindSpec.errorNode());

    /**
     * Enum mapping shared by every fixture.
     */
    static final EnumKinds<PrattKind> KINDS = EnumKinds.of(PrattKind.class);

    /**
     * Immutable properties copied during registration.
     */
    @NotNull
    private final KindSpec spec;

    /**
     * Creates one declaration constant.
     *
     * @param spec the immutable kind properties
     */
    PrattKind(@NotNull final KindSpec spec) {
        this.spec = spec;
    }

    /**
     * Returns properties copied into the shared registry.
     *
     * @return the immutable kind specification
     */
    @NotNull
    @Override
    public KindSpec spec() {
        return this.spec;
    }
}
