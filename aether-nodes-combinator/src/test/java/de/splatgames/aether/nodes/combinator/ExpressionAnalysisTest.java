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

package de.splatgames.aether.nodes.combinator;

import de.splatgames.aether.nodes.parse.grammar.OperatorTable;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static de.splatgames.aether.nodes.combinator.ExpressionFixture.EK.BANG;
import static de.splatgames.aether.nodes.combinator.ExpressionFixture.EK.LP;
import static de.splatgames.aether.nodes.combinator.ExpressionFixture.EK.MINUS;
import static de.splatgames.aether.nodes.combinator.ExpressionFixture.EK.NUMBER;
import static de.splatgames.aether.nodes.combinator.ExpressionFixture.EK.RP;
import static de.splatgames.aether.nodes.combinator.ExpressionFixture.kind;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies graph discovery, FIRST analysis, descriptions and definition failures for expression nodes.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class ExpressionAnalysisTest {

    @Test
    @DisplayName("expression FIRST combines atom starts and prefix operators")
    void computesExpressionFirst() {
        final Syntax<Long> number = Combinators.text(kind(NUMBER)).map(Long::parseLong);
        final Grammar<Long> grammar = Grammar.of(ExpressionFixture.vocabulary(),
                Combinators.expression(ExpressionFixture.TABLE, number, new ExpressionFixture.LongValues()));

        assertThat(grammar.first().toList()).containsExactly(kind(NUMBER), kind(MINUS), kind(BANG));
    }

    @Test
    @DisplayName("expression discovery reaches a recursive atom reference and describes it deterministically")
    void discoversAndDescribesRecursiveAtom() {
        final SyntaxRef<Long> expression = Combinators.ref("expr");
        final Syntax<Long> number = Combinators.text(kind(NUMBER)).map(Long::parseLong);
        final Syntax<Long> group = Combinators.token(kind(LP)).then(expression)
                .followedBy(Combinators.token(kind(RP)));
        expression.set(Combinators.expression(ExpressionFixture.TABLE,
                Combinators.anyOf(number, group), new ExpressionFixture.LongValues()));

        final Grammar<Long> grammar = Grammar.of(ExpressionFixture.vocabulary(), expression);

        assertAll(
                () -> assertThat(grammar.first().toList())
                        .containsExactly(kind(NUMBER), kind(LP), kind(MINUS), kind(BANG)),
                () -> assertThat(grammar.describe()).isEqualTo("""
                        root = expr ;
                        expr = expression(NUMBER | `(` expr `)`) ;"""),
                () -> assertThat(expression.definition()).hasToString("Syntax[expression]"));
    }

    @Test
    @DisplayName("left recursion through an expression atom reports the reference path")
    void rejectsLeftRecursiveExpressionAtom() {
        final SyntaxRef<Long> expression = Combinators.ref("expr");
        final Syntax<Long> number = Combinators.text(kind(NUMBER)).map(Long::parseLong);
        expression.set(Combinators.expression(ExpressionFixture.TABLE,
                Combinators.anyOf(number, expression), new ExpressionFixture.LongValues()));

        assertThatThrownBy(() -> Grammar.of(ExpressionFixture.vocabulary(), expression))
                .isInstanceOf(GrammarDefinitionException.class)
                .hasMessageContaining("left recursion: expr -> expr");
    }

    @Test
    @DisplayName("an expression conflicts with an alternative beginning with one of its prefix operators")
    void detectsPrefixChoiceConflict() {
        final OperatorTable table = OperatorTable.builder()
                .prefix(1, kind(ExpressionFixture.EK.PREFIX), kind(MINUS))
                .build();
        final Syntax<Long> number = Combinators.text(kind(NUMBER)).map(Long::parseLong);
        final Syntax<Long> expression = Combinators.expression(
                table, number, new ExpressionFixture.LongValues());
        final Syntax<Object> minus = Combinators.token(kind(MINUS)).map(token -> token);

        assertThatThrownBy(() -> Grammar.of(ExpressionFixture.vocabulary(),
                Combinators.anyOf(expression.map(value -> (Object) value), minus)))
                .isInstanceOf(GrammarDefinitionException.class)
                .hasMessageContaining("`-`");
    }

    @Test
    @DisplayName("one foreign operator table used by two expression nodes is reported once")
    void rejectsForeignTableOnce() {
        final OperatorTable foreign = OperatorTable.builder(ExpressionFixture.ForeignKind.KINDS)
                .infixLeft(1, ExpressionFixture.ForeignKind.NODE, ExpressionFixture.ForeignKind.OP)
                .build();
        final Syntax<Long> number = Combinators.text(kind(NUMBER)).map(Long::parseLong);
        final Syntax<Long> first = Combinators.expression(foreign, number, new ExpressionFixture.LongValues());
        final Syntax<Long> second = Combinators.expression(foreign, number, new ExpressionFixture.LongValues());

        try {
            final Grammar<Long> accepted = Grammar.of(ExpressionFixture.vocabulary(), first.then(second));
            throw new AssertionError("foreign table was accepted: " + accepted);
        } catch (final GrammarDefinitionException exception) {
            assertThat(exception.problems()).containsExactly(
                    "operator table belongs to another kind registry than the grammar's vocabulary");
        }
    }

    @Test
    @DisplayName("between discovers inner and closer references while FIRST comes from its opener")
    void analyzesBetweenReferences() {
        final SyntaxRef<String> inner = Combinators.ref("inner");
        final SyntaxRef<String> close = Combinators.ref("close");
        inner.set(Combinators.text(kind(ExpressionFixture.EK.IDENT)));
        close.set(Combinators.text(kind(RP)));
        final Grammar<String> grammar = Grammar.of(ExpressionFixture.vocabulary(),
                inner.between(Combinators.token(kind(LP)), close));

        assertAll(
                () -> assertThat(grammar.first().toList()).containsExactly(kind(LP)),
                () -> assertThat(grammar.describe()).isEqualTo("""
                        root = `(` inner close ;
                        inner = IDENT ;
                        close = `)` ;"""));
    }

    @Test
    @DisplayName("between and trailing separated lists have deterministic descriptions")
    void describesDelimitedAndTrailingLists() {
        final Syntax<String> identifier = Combinators.text(kind(ExpressionFixture.EK.IDENT));
        final Syntax<?> comma = Combinators.token(kind(ExpressionFixture.EK.COMMA));

        assertAll(
                () -> assertThat(Grammar.of(ExpressionFixture.vocabulary(),
                                identifier.many().between(
                                        Combinators.token(kind(LP)), Combinators.token(kind(RP))))
                                .describe())
                        .isEqualTo("root = `(` { IDENT } `)` ;"),
                () -> assertThat(Grammar.of(ExpressionFixture.vocabulary(),
                                identifier.separatedByAllowTrailing(comma)).describe())
                        .isEqualTo("root = [ IDENT { `,` IDENT } [ `,` ] ] ;"));
    }

    @Test
    @DisplayName("an expression facade has the bounded expression summary")
    void summarizesExpression() {
        final Syntax<Long> number = Combinators.text(kind(NUMBER)).map(Long::parseLong);

        assertThat(Combinators.expression(ExpressionFixture.TABLE, number,
                new ExpressionFixture.LongValues())).hasToString("Syntax[expression]");
    }
}
