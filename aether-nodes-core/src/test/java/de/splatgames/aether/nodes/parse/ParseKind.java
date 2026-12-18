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

package de.splatgames.aether.nodes.parse;

import de.splatgames.aether.nodes.kind.EnumKinds;
import de.splatgames.aether.nodes.kind.KindDeclaration;
import de.splatgames.aether.nodes.kind.KindSpec;
import org.jetbrains.annotations.NotNull;

/**
 * Declares token and node kinds shared by parser tests.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@SuppressWarnings("ImmutableEnumChecker")
enum ParseKind implements KindDeclaration {

    /**
     * Identifier token.
     */
    IDENT(KindSpec.token()),

    /**
     * Number token.
     */
    NUMBER(KindSpec.token()),

    /**
     * Addition token.
     */
    PLUS(KindSpec.fixed("+")),

    /**
     * Multiplication token.
     */
    STAR(KindSpec.fixed("*")),

    /**
     * Greater-than token.
     */
    GT(KindSpec.fixed(">")),

    /**
     * Glued right-shift token.
     */
    SHIFT_RIGHT(KindSpec.fixed(">>")),

    /**
     * Opening parenthesis token.
     */
    L_PAREN(KindSpec.fixed("(")),

    /**
     * Closing parenthesis token.
     */
    R_PAREN(KindSpec.fixed(")")),

    /**
     * Statement terminator token.
     */
    SEMI(KindSpec.fixed(";")),

    /**
     * Separator token.
     */
    COMMA(KindSpec.fixed(",")),

    /**
     * Zero-width virtual token used by relexing fixtures.
     */
    VIRTUAL(KindSpec.virtual()),

    /**
     * Whitespace trivia.
     */
    WHITESPACE(KindSpec.trivia()),

    /**
     * Comment trivia.
     */
    COMMENT(KindSpec.comment()),

    /**
     * Required EOF token.
     */
    EOF(KindSpec.eof()),

    /**
     * Required error token.
     */
    ERROR_TOKEN(KindSpec.errorToken()),

    /**
     * Root syntax node.
     */
    ROOT(KindSpec.node()),

    /**
     * Expression syntax node.
     */
    EXPR(KindSpec.node()),

    /**
     * Binary expression syntax node.
     */
    BINARY(KindSpec.node()),

    /**
     * Required error syntax node.
     */
    ERROR_NODE(KindSpec.errorNode());

    /**
     * Enum mapping and complete parser-test vocabulary.
     */
    static final EnumKinds<ParseKind> KINDS = EnumKinds.of(ParseKind.class);

    /**
     * Immutable kind properties copied during registration.
     */
    @NotNull
    private final KindSpec spec;

    /**
     * Creates one declaration constant.
     *
     * @param spec the immutable kind properties
     */
    ParseKind(@NotNull final KindSpec spec) {
        this.spec = spec;
    }

    /**
     * Returns properties copied into the registered kind.
     *
     * @return the immutable specification
     */
    @NotNull
    @Override
    public KindSpec spec() {
        return this.spec;
    }
}
