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

package de.splatgames.aether.nodes.examples.mote;

import de.splatgames.aether.nodes.kind.KindSet;
import de.splatgames.aether.nodes.lex.Token;
import de.splatgames.aether.nodes.lex.TokenFlags;
import de.splatgames.aether.nodes.parse.CompletedMarker;
import de.splatgames.aether.nodes.parse.Marker;
import de.splatgames.aether.nodes.parse.NestingScope;
import de.splatgames.aether.nodes.parse.Parser;
import de.splatgames.aether.nodes.parse.RecoveryScope;
import de.splatgames.aether.nodes.parse.grammar.OperatorTable;
import de.splatgames.aether.nodes.parse.grammar.ParserBase;
import de.splatgames.aether.nodes.parse.grammar.Pratt;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;

/**
 * Records a resilient lossless concrete-syntax tree for Mote.
 *
 * <p>Every source-shaped loop checks progress. Pratt expressions and recursive alternative branches share the parser's
 * nesting guard, and statement recovery stops an unclosed expression at the next statement boundary. Malformed input is
 * retained in recovery nodes and represented by diagnostics instead of exceptions.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class MoteParser extends ParserBase<MoteKind> {

    /**
     * Mote expression precedence from assignment through calls.
     */
    @NotNull
    static final OperatorTable OPERATORS = OperatorTable.builder(MoteKind.KINDS)
            .infixRight(1, MoteKind.ASSIGN, MoteKind.EQ)
            .infixLeft(2, MoteKind.BINARY, MoteKind.PIPE_PIPE)
            .infixLeft(3, MoteKind.BINARY, MoteKind.AMP_AMP)
            .infixNonAssociative(4, MoteKind.BINARY,
                    MoteKind.EQ_EQ, MoteKind.BANG_EQ, MoteKind.LT, MoteKind.LT_EQ, MoteKind.GT, MoteKind.GT_EQ)
            .infixLeft(5, MoteKind.BINARY, MoteKind.PLUS, MoteKind.MINUS)
            .infixLeft(6, MoteKind.BINARY, MoteKind.STAR, MoteKind.SLASH)
            .prefix(7, MoteKind.PREFIX, MoteKind.MINUS, MoteKind.BANG)
            .postfixDelimited(8, MoteKind.CALL, MoteKind.L_PAREN, MoteKind.R_PAREN,
                    parser -> new MoteParser(parser).arguments())
            .operandLabel("expression")
            .build();

    // @formatter:off
    // @start region="moteRecoveryScope"
    /**
     * Tokens that end recovery for one malformed statement.
     */
    @NotNull
    private static final KindSet STATEMENT_END = MoteKind.KINDS.setOf(
            MoteKind.SEMI, MoteKind.R_BRACE, MoteKind.LET, MoteKind.VAR, MoteKind.FN);

    /**
     * Tokens that can begin an argument expression.
     */
    @NotNull
    private static final KindSet EXPRESSION_FIRST = MoteKind.KINDS.setOf(
            MoteKind.INT, MoteKind.STRING, MoteKind.TRUE, MoteKind.FALSE, MoteKind.IDENT,
            MoteKind.L_PAREN, MoteKind.L_BRACE, MoteKind.IF, MoteKind.WHILE,
            MoteKind.MINUS, MoteKind.BANG);

    /**
     * Parses one statement under a recovery boundary that cannot consume a later statement.
     */
    private void statement() {
        try (final RecoveryScope _ = this.recoverAt(STATEMENT_END)) {
            this.statementBody();
        }
    }
    // @end
    // @formatter:on

    /**
     * Binds grammar conveniences to one parser cursor.
     *
     * @param parser the single-use parser cursor
     */
    MoteParser(@NotNull final Parser parser) {
        super(parser, MoteKind.KINDS);
    }

    /**
     * Consumes items wrapped by the facade-owned file root.
     */
    void file() {
        while (!this.atEof()) {
            final int mark = this.parser().position();
            if (this.at(MoteKind.FN)) {
                this.function(false);
            } else if (this.currentIs(MoteKind.R_BRACE)) {
                this.bumpError("unmatched `}`");
            } else {
                this.statement();
            }
            this.parser().requireAdvanced(mark);
        }
    }

    // @formatter:off
    // @start region="moteNestedFunction"
    /**
     * Parses one complete function declaration and diagnoses block-local declarations.
     *
     * <p>Its nesting scope prevents a malformed chain of nested declarations from consuming the host stack.
     *
     * @param nested whether the declaration appeared in statement position
     */
    private void function(final boolean nested) {
        try (final NestingScope scope = this.nest()) {
            if (scope.overflowed()) {
                this.discardOverflowedBracedSuffix();
                return;
            }
            final Marker function = this.open();
            final Token keyword = this.take(MoteKind.FN);
            if (nested) {
                this.reportAt(
                        MoteCodes.NESTED_FUNCTION,
                        MoteCodes.NESTED_FUNCTION.message(),
                        keyword);
            }
            this.expect(MoteKind.IDENT);
            this.expect(MoteKind.L_PAREN);
            this.separated(MoteKind.COMMA, MoteKind.R_PAREN, this.set(MoteKind.IDENT), this::parameter);
            this.expect(MoteKind.R_PAREN);
            if (this.eat(MoteKind.COLON)) {
                this.type();
            }
            this.block();
            this.complete(function, MoteKind.FUNCTION);
        }
    }
    // @end
    // @formatter:on

    /**
     * Parses one named and typed function parameter.
     *
     * @return the completed parameter marker
     */
    @NotNull
    private CompletedMarker parameter() {
        final Marker parameter = this.open();
        this.expect(MoteKind.IDENT);
        this.expect(MoteKind.COLON);
        this.type();
        return this.complete(parameter, MoteKind.PARAM);
    }

    /**
     * Parses one identifier type annotation.
     */
    private void type() {
        final Marker type = this.open();
        this.expect(MoteKind.IDENT);
        this.complete(type, MoteKind.TYPE);
    }

    /**
     * Parses one braced block. Pratt, statement-control or conditional entry points own the nesting scope.
     *
     * @return the completed block marker
     */
    @NotNull
    private CompletedMarker block() {
        final Marker block = this.open();
        this.expect(MoteKind.L_BRACE);
        while (!this.atEof() && !this.at(MoteKind.R_BRACE)) {
            final int mark = this.parser().position();
            this.statement();
            this.parser().requireAdvanced(mark);
        }
        this.expect(MoteKind.R_BRACE);
        return this.complete(block, MoteKind.BLOCK);
    }

    /**
     * Parses a binding, nested function or expression in statement position.
     */
    private void statementBody() {
        if (this.at(MoteKind.LET) || this.at(MoteKind.VAR)) {
            this.binding();
            return;
        }
        if (this.at(MoteKind.FN)) {
            this.function(true);
            return;
        }
        final Marker statement = this.open();
        final int expressionStart = this.parser().position();
        final CompletedMarker expression = this.statementExpression();
        if (expression == null) {
            statement.abandon();
            if (this.parser().position() == expressionStart) {
                this.bumpError("expected a statement");
            }
            return;
        }
        if (this.eat(MoteKind.SEMI)) {
            this.complete(statement, MoteKind.EXPR_STMT);
            return;
        }
        if (this.currentIs(MoteKind.R_BRACE) || this.atEof()
                || expression.kind().equals(MoteKind.KINDS.kind(MoteKind.IF_EXPR))
                || expression.kind().equals(MoteKind.KINDS.kind(MoteKind.WHILE_EXPR))
                || expression.kind().equals(MoteKind.KINDS.kind(MoteKind.BLOCK))) {
            statement.abandon();
            return;
        }
        this.expect(MoteKind.SEMI);
        this.complete(statement, MoteKind.EXPR_STMT);
    }

    /**
     * Parses a block-like expression as a complete statement before Pratt can absorb a following operator.
     *
     * @return the completed statement expression, or {@code null} after recovery
     */
    @Nullable
    private CompletedMarker statementExpression() {
        if (!this.at(MoteKind.IF) && !this.at(MoteKind.WHILE) && !this.at(MoteKind.L_BRACE)) {
            return this.expression();
        }
        try (final NestingScope scope = this.nest()) {
            if (scope.overflowed()) {
                this.discardOverflowedBracedSuffix();
                return null;
            }
            if (this.at(MoteKind.IF)) {
                return this.ifExpression();
            }
            if (this.at(MoteKind.WHILE)) {
                return this.whileExpression();
            }
            return this.block();
        }
    }

    /**
     * Parses one immutable or mutable binding statement.
     */
    private void binding() {
        final Marker binding = this.open();
        this.bump();
        this.expect(MoteKind.IDENT);
        this.expect(MoteKind.EQ);
        this.expression();
        this.expect(MoteKind.SEMI);
        this.complete(binding, MoteKind.LET_STMT);
    }

    /**
     * Parses one expression and reports when no atom can begin.
     *
     * @return completed expression marker, or {@code null} after recovery
     */
    @Nullable
    private CompletedMarker expression() {
        final int start = this.parser().position();
        final CompletedMarker result = Pratt.expression(this.parser(), OPERATORS, this::atom);
        if (result == null) {
            if (this.parser().position() == start) {
                this.parser().errorExpected();
            } else {
                this.discardOverflowedExpressionSuffix();
            }
        }
        return result;
    }

    /**
     * Parses one literal, name, grouped expression, block or control expression.
     *
     * @param parser the active parser supplied by the Pratt driver
     * @return completed atom marker, or {@code null} when no atom begins here
     */
    @Nullable
    private CompletedMarker atom(@NotNull final Parser parser) {
        if (this.at(MoteKind.INT)) {
            final Marker literal = this.open();
            if ((this.parser().currentFlags() & TokenFlags.MALFORMED) == 0) {
                this.takeLong(MoteKind.INT);
            } else {
                this.bump();
            }
            return this.complete(literal, MoteKind.LITERAL);
        }
        if (this.at(MoteKind.STRING) || this.at(MoteKind.TRUE) || this.at(MoteKind.FALSE)) {
            final Marker literal = this.open();
            this.bump();
            return this.complete(literal, MoteKind.LITERAL);
        }
        if (this.at(MoteKind.IDENT)) {
            final Marker name = this.open();
            this.bump();
            return this.complete(name, MoteKind.NAME);
        }
        if (this.at(MoteKind.L_PAREN)) {
            final Marker parenthesized = this.open();
            this.bump();
            this.expression();
            this.expect(MoteKind.R_PAREN);
            return this.complete(parenthesized, MoteKind.PAREN);
        }
        if (this.at(MoteKind.L_BRACE)) {
            return this.block();
        }
        if (this.at(MoteKind.IF)) {
            return this.ifExpression();
        }
        if (this.at(MoteKind.WHILE)) {
            return this.whileExpression();
        }
        return null;
    }

    /**
     * Parses one conditional and bounds each {@code else if} arm without recursing on the host stack.
     *
     * @return completed conditional marker, or {@code null} after nesting overflow
     */
    @Nullable
    private CompletedMarker ifExpression() {
        final List<NestingScope> scopes = new ArrayList<>();
        final List<Marker> conditionals = new ArrayList<>();
        try {
            if (!this.enterConditional(scopes)) {
                this.discardOverflowedBracedSuffix();
                return null;
            }
            while (true) {
                final Marker conditional = this.open();
                conditionals.add(conditional);
                this.expect(MoteKind.IF);
                final int conditionStart = this.parser().position();
                final CompletedMarker condition = this.expression();
                if (condition == null && this.parser().position() != conditionStart
                        && this.currentIs(MoteKind.L_BRACE)) {
                    this.discardOverflowedBracedSuffix();
                    break;
                }
                this.block();
                if (!this.eat(MoteKind.ELSE)) {
                    break;
                }
                if (!this.at(MoteKind.IF)) {
                    this.block();
                    break;
                }
                if (!this.enterConditional(scopes)) {
                    this.discardOverflowedBracedSuffix();
                    break;
                }
            }
            CompletedMarker result = null;
            for (int index = conditionals.size() - 1; index >= 0; index--) {
                result = this.complete(conditionals.get(index), MoteKind.IF_EXPR);
            }
            return result;
        } finally {
            for (int index = scopes.size() - 1; index >= 0; index--) {
                scopes.get(index).close();
            }
        }
    }

    /**
     * Parses one while expression with its condition and required body.
     *
     * @return the completed loop marker
     */
    @NotNull
    private CompletedMarker whileExpression() {
        final Marker loop = this.open();
        this.bump();
        this.expression();
        this.block();
        return this.complete(loop, MoteKind.WHILE_EXPR);
    }

    /**
     * Enters the persistent nesting scope for one arm of an {@code else if} chain.
     *
     * @param scopes scopes to close after the completed chain
     * @return {@code true} when another arm can be parsed
     */
    private boolean enterConditional(@NotNull final List<NestingScope> scopes) {
        final NestingScope scope = this.nest();
        if (scope.overflowed()) {
            return false;
        }
        scopes.add(scope);
        return true;
    }

    /**
     * Discards an over-deep expression tail without consuming its enclosing delimiter.
     *
     * <p>The parser has already skipped the atom that exceeded the nesting limit. This scan discards operators and
     * nested groups through the next enclosing delimiter so its owner can consume that delimiter without a cascade.
     */
    private void discardOverflowedExpressionSuffix() {
        int parentheses = 0;
        int blocks = 0;
        while (!this.atEof()) {
            if (this.currentIs(MoteKind.L_PAREN)) {
                parentheses++;
            } else if (this.currentIs(MoteKind.R_PAREN)) {
                if (parentheses == 0) {
                    return;
                }
                parentheses--;
            } else if (parentheses == 0 && blocks == 0 && this.currentIs(MoteKind.L_BRACE)) {
                return;
            } else if (this.currentIs(MoteKind.L_BRACE)) {
                blocks++;
            } else if (this.currentIs(MoteKind.R_BRACE)) {
                if (blocks == 0) {
                    return;
                }
                blocks--;
            } else if (parentheses == 0 && blocks == 0 && this.at(MoteKind.SEMI)) {
                return;
            }
            this.bump();
        }
    }

    /**
     * Consumes an over-deep construct tail without recursing or escaping its enclosing block.
     */
    private void discardOverflowedBracedSuffix() {
        int blocks = 0;
        while (!this.atEof()) {
            if (this.currentIs(MoteKind.L_BRACE)) {
                blocks++;
            } else if (this.currentIs(MoteKind.R_BRACE)) {
                if (blocks == 0) {
                    return;
                }
                blocks--;
            } else if (blocks == 0 && this.at(MoteKind.SEMI)) {
                return;
            }
            this.bump();
        }
    }

    /**
     * Reports whether the current token has a kind without recording a parser expectation.
     *
     * @param kind kind to compare with the current token
     * @return {@code true} when the current token has {@code kind}
     */
    private boolean currentIs(@NotNull final MoteKind kind) {
        return this.parser().peekIs(0, MoteKind.KINDS.kind(kind));
    }

    /**
     * Parses comma-separated call arguments between delimiters owned by the Pratt driver.
     */
    private void arguments() {
        this.separated(MoteKind.COMMA, MoteKind.R_PAREN, EXPRESSION_FIRST, this::expression);
    }
}
