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

import de.splatgames.aether.nodes.parse.CompletedMarker;
import de.splatgames.aether.nodes.parse.Marker;
import de.splatgames.aether.nodes.parse.NestingScope;
import de.splatgames.aether.nodes.parse.Parser;
import de.splatgames.aether.nodes.parse.grammar.OperatorTable;
import de.splatgames.aether.nodes.parse.grammar.ParserBase;
import de.splatgames.aether.nodes.parse.grammar.Pratt;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/**
 * Records a resilient lossless concrete-syntax tree for MiniC.
 *
 * <p>The declaration and statement loops require progress after every iteration. Braced blocks use the parser nesting
 * guard, while every recursive expression descent uses the Pratt driver's guard. Malformed input is retained in error
 * nodes and represented by parser diagnostics instead of exceptions.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class MiniCGrammar extends ParserBase<MiniCKind> {

    /**
     * MiniC expression precedence from assignment through calls.
     */
    @NotNull
    static final OperatorTable OPERATORS = OperatorTable.builder(MiniCKind.KINDS)
            .infixRight(1, MiniCKind.ASSIGN, MiniCKind.EQUAL)
            .infixLeft(2, MiniCKind.BINARY, MiniCKind.OR_OR)
            .infixLeft(3, MiniCKind.BINARY, MiniCKind.AND_AND)
            .infixLeft(4, MiniCKind.BINARY, MiniCKind.EQUAL_EQUAL, MiniCKind.NOT_EQUAL)
            .infixLeft(5, MiniCKind.BINARY, MiniCKind.LESS, MiniCKind.GREATER,
                    MiniCKind.LESS_EQUAL, MiniCKind.GREATER_EQUAL)
            .infixLeft(6, MiniCKind.BINARY, MiniCKind.PLUS, MiniCKind.MINUS)
            .infixLeft(7, MiniCKind.BINARY, MiniCKind.STAR, MiniCKind.SLASH, MiniCKind.PERCENT)
            .prefix(8, MiniCKind.PREFIX, MiniCKind.MINUS, MiniCKind.BANG)
            .postfixDelimited(9, MiniCKind.CALL, MiniCKind.L_PAREN, MiniCKind.R_PAREN, MiniCGrammar::arguments)
            .operandLabel("expression")
            .build();

    /**
     * Binds grammar conveniences to one parser cursor.
     *
     * @param parser single-use parser cursor
     */
    MiniCGrammar(@NotNull final Parser parser) {
        super(parser, MiniCKind.KINDS);
    }

    /**
     * Consumes declarations wrapped by the facade-owned file root.
     */
    void file() {
        while (!this.atEof()) {
            final int mark = this.parser().position();
            if (this.at(MiniCKind.KW_IMPORT) || this.at(MiniCKind.KW_INT)) {
                this.item();
            } else {
                this.bumpError("expected a declaration");
            }
            this.parser().requireAdvanced(mark);
        }
    }

    /**
     * Parses one expression for a pattern-macro fragment.
     *
     * @return {@code true} when an expression began
     */
    boolean expressionFragment() {
        return Pratt.expression(this.parser(), OPERATORS, MiniCGrammar::atom) != null;
    }

    /**
     * Parses one import, function or file-scope variable declaration.
     */
    private void item() {
        if (this.at(MiniCKind.KW_IMPORT)) {
            final Marker declaration = this.open();
            this.bump();
            this.expect(MiniCKind.IDENT);
            this.expect(MiniCKind.SEMICOLON);
            this.complete(declaration, MiniCKind.IMPORT);
            return;
        }

        final Marker declaration = this.open();
        this.expect(MiniCKind.KW_INT);
        this.expect(MiniCKind.IDENT);
        if (this.at(MiniCKind.L_PAREN)) {
            this.parameters();
            this.block();
            this.complete(declaration, MiniCKind.FUNCTION);
        } else {
            this.initializer();
            this.expect(MiniCKind.SEMICOLON);
            this.complete(declaration, MiniCKind.VARIABLE);
        }
    }

    /**
     * Parses a function's parenthesized, comma-separated parameter list.
     */
    private void parameters() {
        this.expect(MiniCKind.L_PAREN);
        while (!this.atEof() && !this.at(MiniCKind.R_PAREN)) {
            final int mark = this.parser().position();
            if (!this.at(MiniCKind.KW_INT)
                    && !this.at(MiniCKind.IDENT)
                    && !this.at(MiniCKind.COMMA)) {
                final Marker error = this.open();
                this.parser().errorExpected();
                this.bump();
                this.complete(error, MiniCKind.ERROR);
            } else {
                final Marker parameter = this.open();
                this.expect(MiniCKind.KW_INT);
                this.expect(MiniCKind.IDENT);
                this.complete(parameter, MiniCKind.PARAM);
                if (!this.at(MiniCKind.R_PAREN)) {
                    this.expect(MiniCKind.COMMA);
                }
            }
            this.parser().requireAdvanced(mark);
        }
        this.expect(MiniCKind.R_PAREN);
    }

    /**
     * Parses an optional initializer beginning with {@code =}.
     */
    private void initializer() {
        if (this.at(MiniCKind.EQUAL)) {
            this.bump();
            if (Pratt.expression(this.parser(), OPERATORS, MiniCGrammar::atom) == null) {
                this.parser().errorExpected();
            }
        }
    }

    /**
     * Parses one nesting-guarded braced block and its statements.
     */
    private void block() {
        try (final NestingScope scope = this.nest()) {
            if (scope.overflowed()) {
                return;
            }
            final Marker block = this.open();
            this.expect(MiniCKind.L_BRACE);
            while (!this.atEof() && !this.at(MiniCKind.R_BRACE)) {
                final int mark = this.parser().position();
                this.statement();
                this.parser().requireAdvanced(mark);
            }
            this.expect(MiniCKind.R_BRACE);
            this.complete(block, MiniCKind.BLOCK);
        }
    }

    /**
     * Parses one block, declaration, return, empty or expression statement.
     */
    private void statement() {
        if (this.at(MiniCKind.L_BRACE)) {
            this.block();
            return;
        }
        if (this.at(MiniCKind.SEMICOLON)) {
            final Marker empty = this.open();
            this.bump();
            this.complete(empty, MiniCKind.EMPTY_STMT);
            return;
        }
        if (this.at(MiniCKind.KW_INT)) {
            final Marker local = this.open();
            this.bump();
            this.expect(MiniCKind.IDENT);
            this.initializer();
            this.expect(MiniCKind.SEMICOLON);
            this.complete(local, MiniCKind.LOCAL);
            return;
        }
        if (this.at(MiniCKind.KW_RETURN)) {
            final Marker returned = this.open();
            this.bump();
            if (!this.at(MiniCKind.SEMICOLON)
                    && Pratt.expression(this.parser(), OPERATORS, MiniCGrammar::atom) == null) {
                this.parser().errorExpected();
            }
            this.expect(MiniCKind.SEMICOLON);
            this.complete(returned, MiniCKind.RETURN);
            return;
        }
        final Marker expression = this.open();
        if (Pratt.expression(this.parser(), OPERATORS, MiniCGrammar::atom) == null) {
            expression.abandon();
            this.bumpError("expected a statement");
            return;
        }
        this.expect(MiniCKind.SEMICOLON);
        this.complete(expression, MiniCKind.EXPR_STMT);
    }

    /**
     * Parses one literal, name reference or parenthesized expression.
     *
     * @param parser active cursor supplied by the Pratt driver
     * @return completed atom marker, or {@code null} when no atom begins here
     */
    @Nullable
    private static CompletedMarker atom(@NotNull final Parser parser) {
        if (parser.at(MiniCKind.KINDS.kind(MiniCKind.NUMBER))
                || parser.at(MiniCKind.KINDS.kind(MiniCKind.STRING))
                || parser.at(MiniCKind.KINDS.kind(MiniCKind.CHAR))) {
            final Marker literal = parser.open();
            parser.bump();
            return literal.complete(MiniCKind.KINDS.kind(MiniCKind.LITERAL));
        }
        if (parser.at(MiniCKind.KINDS.kind(MiniCKind.IDENT))) {
            final Marker reference = parser.open();
            parser.bump();
            return reference.complete(MiniCKind.KINDS.kind(MiniCKind.NAME_REF));
        }
        if (!parser.at(MiniCKind.KINDS.kind(MiniCKind.L_PAREN))) {
            return null;
        }
        final Marker parenthesized = parser.open();
        parser.bump();
        if (Pratt.expression(parser, OPERATORS, MiniCGrammar::atom) == null) {
            parser.errorExpected();
        }
        parser.expect(MiniCKind.KINDS.kind(MiniCKind.R_PAREN));
        return parenthesized.complete(MiniCKind.KINDS.kind(MiniCKind.PAREN));
    }

    /**
     * Parses comma-separated call arguments between delimiters owned by the Pratt driver.
     *
     * @param parser active cursor supplied by the operator table
     */
    private static void arguments(@NotNull final Parser parser) {
        if (parser.at(MiniCKind.KINDS.kind(MiniCKind.R_PAREN))) {
            return;
        }
        while (!parser.atEof() && !parser.at(MiniCKind.KINDS.kind(MiniCKind.R_PAREN))) {
            final int mark = parser.position();
            if (Pratt.expression(parser, OPERATORS, MiniCGrammar::atom) == null) {
                parser.errorExpected();
                break;
            }
            if (!parser.at(MiniCKind.KINDS.kind(MiniCKind.R_PAREN))) {
                parser.expect(MiniCKind.KINDS.kind(MiniCKind.COMMA));
            }
            parser.requireAdvanced(mark);
        }
    }
}
