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

package de.splatgames.aether.nodes.examples.tiny;

import de.splatgames.aether.nodes.kind.EnumKinds;
import de.splatgames.aether.nodes.kind.KindDeclaration;
import de.splatgames.aether.nodes.kind.KindSpec;
import org.jetbrains.annotations.NotNull;

/**
 * Declares the token and recovery-node vocabulary of the tiny language.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@SuppressWarnings("ImmutableEnumChecker")
enum TinyKind implements KindDeclaration {

    /**
     * Function declaration keyword.
     */
    FN(KindSpec.keyword("fn")),

    /**
     * Local-binding keyword.
     */
    LET(KindSpec.keyword("let")),

    /**
     * Function-result keyword.
     */
    RETURN(KindSpec.keyword("return")),

    /**
     * ASCII identifier token.
     */
    IDENT(KindSpec.token().withDisplay("identifier")),

    /**
     * Decimal integer token.
     */
    NUMBER(KindSpec.token().withDisplay("number")),

    /**
     * Opening parenthesis.
     */
    L_PAREN(KindSpec.fixed("(")),

    /**
     * Closing parenthesis.
     */
    R_PAREN(KindSpec.fixed(")")),

    /**
     * Opening function-body brace.
     */
    L_BRACE(KindSpec.fixed("{")),

    /**
     * Closing function-body brace.
     */
    R_BRACE(KindSpec.fixed("}")),

    /**
     * Parameter or argument separator.
     */
    COMMA(KindSpec.fixed(",")),

    /**
     * Statement terminator.
     */
    SEMI(KindSpec.fixed(";")),

    /**
     * Local-binding assignment token.
     */
    EQ(KindSpec.fixed("=")),

    /**
     * Addition operator.
     */
    PLUS(KindSpec.fixed("+")),

    /**
     * Subtraction operator.
     */
    MINUS(KindSpec.fixed("-")),

    /**
     * Multiplication operator.
     */
    STAR(KindSpec.fixed("*")),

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
     * Binary-expression node used by the Pratt operator table.
     */
    BINARY(KindSpec.node()),

    /**
     * Required parser recovery node.
     */
    ERROR(KindSpec.errorNode());

    /**
     * Enum-to-kind binding and complete vocabulary.
     */
    @NotNull
    static final EnumKinds<TinyKind> KINDS = EnumKinds.of(TinyKind.class);

    /**
     * Immutable declaration properties copied into the registry.
     */
    @NotNull
    private final KindSpec spec;

    /**
     * Creates one tiny-language kind declaration.
     *
     * @param spec the immutable kind properties
     */
    TinyKind(@NotNull final KindSpec spec) {
        this.spec = spec;
    }

    /**
     * Returns properties copied into the tiny-language registry.
     *
     * @return the immutable kind specification
     */
    @NotNull
    @Override
    public KindSpec spec() {
        return this.spec;
    }
}
