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

package de.splatgames.aether.nodes.lex;

import de.splatgames.aether.nodes.kind.EnumKinds;
import de.splatgames.aether.nodes.kind.KindDeclaration;
import de.splatgames.aether.nodes.kind.KindSpec;
import de.splatgames.aether.nodes.kind.SyntaxKind;
import de.splatgames.aether.nodes.source.SourceUnit;
import de.splatgames.aether.nodes.source.text.SourceText;
import org.jetbrains.annotations.NotNull;

/**
 * Declares the complete vocabulary shared by rule-lexer tests.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@SuppressWarnings("ImmutableEnumChecker")
enum RuleKind implements KindDeclaration {

    /**
     * Identifier token.
     */
    IDENT(KindSpec.token()),

    /**
     * Number token.
     */
    NUMBER(KindSpec.token()),

    /**
     * Quoted-string token.
     */
    STRING(KindSpec.token()),

    /**
     * Reserved {@code let} keyword.
     */
    LET(KindSpec.keyword("let")),

    /**
     * Reserved {@code or} keyword.
     */
    OR(KindSpec.keyword("or")),

    /**
     * Contextual {@code as} keyword, which identifier lookup must not return.
     */
    AS(KindSpec.contextual("as")),

    /**
     * Word-shaped fixed token used to verify built-in tie ordering.
     */
    WHEN(KindSpec.fixed("when")),

    /**
     * Plus-sign punctuation.
     */
    PLUS(KindSpec.fixed("+")),

    /**
     * Double-plus punctuation.
     */
    PLUS_PLUS(KindSpec.fixed("++")),

    /**
     * Less-than punctuation.
     */
    LT(KindSpec.fixed("<")),

    /**
     * Shift-left punctuation.
     */
    SHL(KindSpec.fixed("<<")),

    /**
     * Shift-left-assignment punctuation.
     */
    SHL_EQ(KindSpec.fixed("<<=")),

    /**
     * Dot punctuation.
     */
    DOT(KindSpec.fixed(".")),

    /**
     * Double-dot punctuation.
     */
    DOT_DOT(KindSpec.fixed("..")),

    /**
     * Minus punctuation.
     */
    MINUS(KindSpec.fixed("-")),

    /**
     * Double-minus punctuation.
     */
    MINUS_MINUS(KindSpec.fixed("--")),

    /**
     * Semicolon punctuation.
     */
    SEMICOLON(KindSpec.fixed(";")),

    /**
     * Horizontal or general whitespace trivia.
     */
    WHITESPACE(KindSpec.trivia()),

    /**
     * Line-terminator trivia.
     */
    NEWLINE(KindSpec.trivia()),

    /**
     * Line-comment token.
     */
    LINE_COMMENT(KindSpec.comment()),

    /**
     * Block-comment token.
     */
    BLOCK_COMMENT(KindSpec.comment()),

    /**
     * Zero-width virtual token used by validation tests.
     */
    VIRTUAL(KindSpec.virtual()),

    /**
     * Required error token.
     */
    ERROR_TOKEN(KindSpec.errorToken()),

    /**
     * Required end-of-input token.
     */
    EOF(KindSpec.eof()),

    /**
     * Ordinary node used by validation tests.
     */
    FILE(KindSpec.node()),

    /**
     * Required error node.
     */
    ERROR_NODE(KindSpec.errorNode());

    /**
     * Enum mapping and complete vocabulary.
     */
    @NotNull
    static final EnumKinds<RuleKind> KINDS = EnumKinds.of(RuleKind.class);

    /**
     * Immutable registration properties.
     */
    @NotNull
    private final KindSpec spec;

    /**
     * Creates one declaration.
     *
     * @param spec the immutable registration properties
     */
    RuleKind(@NotNull final KindSpec spec) {
        this.spec = spec;
    }

    /**
     * Returns the properties copied into the kind registry.
     *
     * @return the immutable kind specification
     */
    @NotNull
    @Override
    public KindSpec spec() {
        return this.spec;
    }

    /**
     * Resolves one declaration through the shared mapping.
     *
     * @param declaration the declaration to resolve
     * @return the interned syntax kind
     */
    @NotNull
    static SyntaxKind kind(@NotNull final RuleKind declaration) {
        return KINDS.kind(declaration);
    }

    /**
     * Creates a standalone source unit for rule-lexer tests.
     *
     * @param text the complete source text
     * @return a new source unit named {@code rule.lex}
     */
    @NotNull
    static SourceUnit unit(@NotNull final String text) {
        return SourceUnit.standalone(SourceText.of("rule.lex", text));
    }
}
