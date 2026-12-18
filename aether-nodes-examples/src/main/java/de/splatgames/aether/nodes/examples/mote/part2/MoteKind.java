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

package de.splatgames.aether.nodes.examples.mote.part2;

import de.splatgames.aether.nodes.kind.EnumKinds;
import de.splatgames.aether.nodes.kind.KindDeclaration;
import de.splatgames.aether.nodes.kind.KindSpec;
import org.jetbrains.annotations.NotNull;

/**
 * Declares the Mote token and node vocabulary at the end of tutorial part two.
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

    // @formatter:off
    // @start region="motePart2Tokens"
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

    // @formatter:off
    // @start region="motePart2Nodes"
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
