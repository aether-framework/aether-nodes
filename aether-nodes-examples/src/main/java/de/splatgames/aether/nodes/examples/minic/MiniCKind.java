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

package de.splatgames.aether.nodes.examples.minic;

import de.splatgames.aether.nodes.kind.EnumKinds;
import de.splatgames.aether.nodes.kind.KindDeclaration;
import de.splatgames.aether.nodes.kind.KindSpec;
import org.jetbrains.annotations.NotNull;

/**
 * Declares the tokens, trivia and concrete-syntax nodes used by the MiniC example.
 *
 * <p>The fixed spellings let {@link EnumKinds} derive the parenthesis and brace pairs consumed by preprocessing and
 * pattern-macro validation. Declaration order is stable and therefore also fixes the kind order shown by tree dumps.
 * The immutable enum and its registry binding are thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@SuppressWarnings("ImmutableEnumChecker")
public enum MiniCKind implements KindDeclaration {

    /**
     * Identifier token.
     */
    IDENT(KindSpec.token()),
    /**
     * Preprocessing number token.
     */
    NUMBER(KindSpec.token()),
    /**
     * String token.
     */
    STRING(KindSpec.token()),
    /**
     * Character token.
     */
    CHAR(KindSpec.token()),
    /**
     * {@code int} keyword.
     */
    KW_INT(KindSpec.keyword("int")),
    /**
     * {@code return} keyword.
     */
    KW_RETURN(KindSpec.keyword("return")),
    /**
     * {@code import} keyword.
     */
    KW_IMPORT(KindSpec.keyword("import")),
    /**
     * Ellipsis punctuator.
     */
    ELLIPSIS(KindSpec.fixed("...")),
    /**
     * Token-paste punctuator.
     */
    HASH_HASH(KindSpec.fixed("##")),
    /**
     * Directive and stringize punctuator.
     */
    HASH(KindSpec.fixed("#")),
    /**
     * Opening parenthesis.
     */
    L_PAREN(KindSpec.fixed("(")),
    /**
     * Closing parenthesis.
     */
    R_PAREN(KindSpec.fixed(")")),
    /**
     * Opening brace.
     */
    L_BRACE(KindSpec.fixed("{")),
    /**
     * Closing brace.
     */
    R_BRACE(KindSpec.fixed("}")),
    /**
     * Comma punctuator.
     */
    COMMA(KindSpec.fixed(",")),
    /**
     * Semicolon punctuator.
     */
    SEMICOLON(KindSpec.fixed(";")),
    /**
     * Pattern-macro introducer and logical-not punctuator.
     */
    BANG(KindSpec.fixed("!")),
    /**
     * Addition punctuator.
     */
    PLUS(KindSpec.fixed("+")),
    /**
     * Subtraction punctuator.
     */
    MINUS(KindSpec.fixed("-")),
    /**
     * Multiplication punctuator.
     */
    STAR(KindSpec.fixed("*")),
    /**
     * Division punctuator.
     */
    SLASH(KindSpec.fixed("/")),
    /**
     * Remainder punctuator.
     */
    PERCENT(KindSpec.fixed("%")),
    /**
     * Less-than-or-equal punctuator.
     */
    LESS_EQUAL(KindSpec.fixed("<=")),
    /**
     * Greater-than-or-equal punctuator.
     */
    GREATER_EQUAL(KindSpec.fixed(">=")),
    /**
     * Equality punctuator.
     */
    EQUAL_EQUAL(KindSpec.fixed("==")),
    /**
     * Inequality punctuator.
     */
    NOT_EQUAL(KindSpec.fixed("!=")),
    /**
     * Logical-and punctuator.
     */
    AND_AND(KindSpec.fixed("&&")),
    /**
     * Logical-or punctuator.
     */
    OR_OR(KindSpec.fixed("||")),
    /**
     * Less-than punctuator.
     */
    LESS(KindSpec.fixed("<")),
    /**
     * Greater-than punctuator.
     */
    GREATER(KindSpec.fixed(">")),
    /**
     * Assignment punctuator.
     */
    EQUAL(KindSpec.fixed("=")),
    /**
     * Dot punctuator.
     */
    DOT(KindSpec.fixed(".")),
    /**
     * Unexpected input token carrying a lexer diagnostic.
     */
    OTHER(KindSpec.errorToken()),
    /**
     * Horizontal whitespace trivia.
     */
    WHITESPACE(KindSpec.trivia()),
    /**
     * Physical newline trivia.
     */
    NEWLINE(KindSpec.trivia()),
    /**
     * Backslash-newline splice trivia.
     */
    SPLICE(KindSpec.trivia()),
    /**
     * Line-comment trivia.
     */
    LINE_COMMENT(KindSpec.comment()),
    /**
     * Block-comment trivia.
     */
    BLOCK_COMMENT(KindSpec.comment()),
    /**
     * End-of-input token.
     */
    EOF(KindSpec.eof()),
    /**
     * Translation-unit root node.
     */
    FILE(KindSpec.node()),
    /**
     * Import declaration node.
     */
    IMPORT(KindSpec.node()),
    /**
     * File-scope variable declaration node.
     */
    VARIABLE(KindSpec.node()),
    /**
     * Function declaration node.
     */
    FUNCTION(KindSpec.node()),
    /**
     * Function parameter node.
     */
    PARAM(KindSpec.node()),
    /**
     * Braced block node.
     */
    BLOCK(KindSpec.node()),
    /**
     * Block-local variable declaration node.
     */
    LOCAL(KindSpec.node()),
    /**
     * Return-statement node.
     */
    RETURN(KindSpec.node()),
    /**
     * Expression-statement node.
     */
    EXPR_STMT(KindSpec.node()),
    /**
     * Empty-statement node.
     */
    EMPTY_STMT(KindSpec.node()),
    /**
     * Name-reference expression node.
     */
    NAME_REF(KindSpec.node()),
    /**
     * Literal expression node.
     */
    LITERAL(KindSpec.node()),
    /**
     * Parenthesized expression node.
     */
    PAREN(KindSpec.node()),
    /**
     * Prefix expression node.
     */
    PREFIX(KindSpec.node()),
    /**
     * Binary expression node.
     */
    BINARY(KindSpec.node()),
    /**
     * Assignment expression node.
     */
    ASSIGN(KindSpec.node()),
    /**
     * Call expression node.
     */
    CALL(KindSpec.node()),
    /**
     * Parser-recovery node.
     */
    ERROR(KindSpec.errorNode());

    /**
     * Enum-to-registry binding shared by the complete example.
     */
    @NotNull
    public static final EnumKinds<MiniCKind> KINDS = EnumKinds.of(MiniCKind.class);

    /**
     * Immutable registration properties.
     */
    @NotNull
    private final KindSpec spec;

    /**
     * Creates one kind declaration.
     *
     * @param spec immutable registration properties
     */
    MiniCKind(@NotNull final KindSpec spec) {
        this.spec = spec;
    }

    /**
     * Returns the properties copied into the open kind registry.
     *
     * @return immutable kind specification
     */
    @NotNull
    @Override
    public KindSpec spec() {
        return this.spec;
    }
}
