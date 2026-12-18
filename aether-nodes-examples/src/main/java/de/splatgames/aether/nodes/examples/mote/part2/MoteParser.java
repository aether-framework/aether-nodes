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

import de.splatgames.aether.nodes.lex.TokenFlags;
import de.splatgames.aether.nodes.parse.CompletedMarker;
import de.splatgames.aether.nodes.parse.Marker;
import de.splatgames.aether.nodes.parse.Parser;
import de.splatgames.aether.nodes.parse.grammar.OperatorTable;
import de.splatgames.aether.nodes.parse.grammar.ParserBase;
import de.splatgames.aether.nodes.parse.grammar.Pratt;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/**
 * Records the expression-only Mote concrete-syntax tree at the end of tutorial part two.
 *
 * <p>The Pratt driver owns precedence, associativity and nesting recovery. Malformed expressions produce a recovered
 * lossless tree and diagnostics rather than exceptions.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class MoteParser extends ParserBase<MoteKind> {

    // @formatter:off
    // @start region="motePart2Operators"
    /**
     * Mote expression precedence from logical-or through prefix operators.
     */
    @NotNull
    static final OperatorTable OPERATORS = OperatorTable.builder(MoteKind.KINDS)
            .infixLeft(2, MoteKind.BINARY, MoteKind.PIPE_PIPE)
            .infixLeft(3, MoteKind.BINARY, MoteKind.AMP_AMP)
            .infixNonAssociative(4, MoteKind.BINARY,
                    MoteKind.EQ_EQ, MoteKind.BANG_EQ, MoteKind.LT, MoteKind.LT_EQ,
                    MoteKind.GT, MoteKind.GT_EQ)
            .infixLeft(5, MoteKind.BINARY, MoteKind.PLUS, MoteKind.MINUS)
            .infixLeft(6, MoteKind.BINARY, MoteKind.STAR, MoteKind.SLASH)
            .prefix(7, MoteKind.PREFIX, MoteKind.MINUS, MoteKind.BANG)
            .operandLabel("expression")
            .build();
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

    // @formatter:off
    // @start region="motePart2Grammar"
    /**
     * Parses the one expression wrapped by the facade-owned file root.
     */
    void file() {
        this.expression();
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
     * Parses one literal, name or grouped expression.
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
        if (!this.at(MoteKind.L_PAREN)) {
            return null;
        }
        final Marker parenthesized = this.open();
        this.bump();
        this.expression();
        this.expect(MoteKind.R_PAREN);
        return this.complete(parenthesized, MoteKind.PAREN);
    }
    // @end
    // @formatter:on

    /**
     * Discards an over-deep operand tail without consuming its enclosing closing parenthesis.
     */
    private void discardOverflowedExpressionSuffix() {
        int parentheses = 0;
        while (!this.atEof()) {
            if (this.at(MoteKind.L_PAREN)) {
                parentheses++;
            } else if (this.at(MoteKind.R_PAREN)) {
                if (parentheses == 0) {
                    return;
                }
                parentheses--;
            }
            this.bump();
        }
    }
}
