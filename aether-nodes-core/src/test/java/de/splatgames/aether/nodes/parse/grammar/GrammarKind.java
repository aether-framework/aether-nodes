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
import de.splatgames.aether.nodes.kind.Vocabulary;
import org.jetbrains.annotations.NotNull;

/**
 * Declares tokens and nodes shared by grammar-layer tests.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@SuppressWarnings("ImmutableEnumChecker")
enum GrammarKind implements KindDeclaration {

    /**
     * Identifier token.
     */
    IDENT(KindSpec.token().withDisplay("identifier")),

    /**
     * Decimal-number token.
     */
    NUMBER(KindSpec.token()),

    /**
     * Comma separator.
     */
    COMMA(KindSpec.fixed(",")),

    /**
     * Opening parenthesis.
     */
    L_PAREN(KindSpec.fixed("(")),

    /**
     * Closing parenthesis.
     */
    R_PAREN(KindSpec.fixed(")")),

    /**
     * Opening bracket.
     */
    L_BRACKET(KindSpec.fixed("[")),

    /**
     * Closing bracket.
     */
    R_BRACKET(KindSpec.fixed("]")),

    /**
     * Opening angle bracket.
     */
    LT(KindSpec.fixed("<")),

    /**
     * Closing angle bracket.
     */
    GT(KindSpec.fixed(">")),

    /**
     * Statement terminator.
     */
    SEMI(KindSpec.fixed(";")),

    /**
     * Zero-width significant fixture token.
     */
    VIRTUAL(KindSpec.virtual()),

    /**
     * Horizontal-space trivia.
     */
    WHITESPACE(KindSpec.trivia()),

    /**
     * Required final EOF token.
     */
    EOF(KindSpec.eof()),

    /**
     * Required lexical error token.
     */
    ERROR_TOKEN(KindSpec.errorToken()),

    /**
     * Complete parse root node.
     */
    ROOT(KindSpec.node()),

    /**
     * Parsed item node.
     */
    ITEM(KindSpec.node()),

    /**
     * Required parser error node.
     */
    ERROR_NODE(KindSpec.errorNode());

    /**
     * Enum mapping and complete grammar-test vocabulary.
     */
    @NotNull
    static final EnumKinds<GrammarKind> KINDS = EnumKinds.of(GrammarKind.class);

    /**
     * Complete grammar-test vocabulary including angle brackets as a balancing pair.
     */
    @NotNull
    static final Vocabulary VOCABULARY = KINDS.vocabulary().toBuilder()
            .bracket(KINDS.kind(LT), KINDS.kind(GT))
            .build();

    /**
     * Immutable properties copied into the registry.
     */
    @NotNull
    private final KindSpec spec;

    /**
     * Creates one declaration constant.
     *
     * @param spec the immutable kind properties
     */
    GrammarKind(@NotNull final KindSpec spec) {
        this.spec = spec;
    }

    /**
     * Returns the immutable declaration properties.
     *
     * @return the kind specification
     */
    @NotNull
    @Override
    public KindSpec spec() {
        return this.spec;
    }
}
