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

import de.splatgames.aether.nodes.kind.KindSet;
import de.splatgames.aether.nodes.kind.KindSpec;
import de.splatgames.aether.nodes.kind.SyntaxKind;
import de.splatgames.aether.nodes.parse.ParseOptions;
import de.splatgames.aether.nodes.parse.ParseResult;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.Objects;
import java.util.concurrent.atomic.AtomicInteger;

import static de.splatgames.aether.nodes.parse.grammar.PrattKind.BANG;
import static de.splatgames.aether.nodes.parse.grammar.PrattKind.BINARY;
import static de.splatgames.aether.nodes.parse.grammar.PrattKind.COLON;
import static de.splatgames.aether.nodes.parse.grammar.PrattKind.COMPARISON;
import static de.splatgames.aether.nodes.parse.grammar.PrattKind.CONDITIONAL;
import static de.splatgames.aether.nodes.parse.grammar.PrattKind.EOF;
import static de.splatgames.aether.nodes.parse.grammar.PrattKind.EQ;
import static de.splatgames.aether.nodes.parse.grammar.PrattKind.EQ_EQ;
import static de.splatgames.aether.nodes.parse.grammar.PrattKind.GT;
import static de.splatgames.aether.nodes.parse.grammar.PrattKind.INDEX;
import static de.splatgames.aether.nodes.parse.grammar.PrattKind.L_BRACKET;
import static de.splatgames.aether.nodes.parse.grammar.PrattKind.LT;
import static de.splatgames.aether.nodes.parse.grammar.PrattKind.MINUS;
import static de.splatgames.aether.nodes.parse.grammar.PrattKind.NUMBER;
import static de.splatgames.aether.nodes.parse.grammar.PrattKind.PLUS;
import static de.splatgames.aether.nodes.parse.grammar.PrattKind.POSTFIX;
import static de.splatgames.aether.nodes.parse.grammar.PrattKind.PREFIX;
import static de.splatgames.aether.nodes.parse.grammar.PrattKind.QUESTION;
import static de.splatgames.aether.nodes.parse.grammar.PrattKind.R_BRACKET;
import static de.splatgames.aether.nodes.parse.grammar.PrattKind.SHR;
import static de.splatgames.aether.nodes.parse.grammar.PrattKind.STAR;
import static de.splatgames.aether.nodes.parse.grammar.PrattKind.WHITESPACE;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies operator registration, validation, derivation and enum mapping.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class OperatorTableTest {

    @Test
    @DisplayName("build computes every role's documented binding powers")
    void computesBindingPowers() {
        final OperatorTable table = OperatorTable.builder()
                .infixLeft(1, kind(BINARY), kind(PLUS))
                .infixRight(2, kind(BINARY), kind(EQ))
                .infixNonAssociative(3, kind(COMPARISON), kind(EQ_EQ))
                .infixGlued(4, OperatorTable.Associativity.RIGHT, kind(BINARY), kind(SHR),
                        kind(GT), kind(GT))
                .prefix(5, kind(PREFIX), kind(MINUS))
                .postfix(6, kind(POSTFIX), kind(BANG))
                .postfixDelimited(7, kind(INDEX), kind(L_BRACKET), kind(R_BRACKET), parser -> { })
                .ternary(8, kind(CONDITIONAL), kind(QUESTION), kind(COLON))
                .build();

        final Operator left = table.led(kind(PLUS).id());
        final Operator right = table.led(kind(EQ).id());
        final Operator none = table.led(kind(EQ_EQ).id());
        final Operator glued = table.glued(kind(GT).id())[0];
        final Operator prefix = table.nud(kind(MINUS).id());
        final Operator postfix = table.led(kind(BANG).id());
        final Operator delimited = table.led(kind(L_BRACKET).id());
        final Operator ternary = table.led(kind(QUESTION).id());

        assertAll(
                () -> assertPowers(left, Operator.Role.INFIX, 2, 3, false),
                () -> assertPowers(right, Operator.Role.INFIX, 5, 4, false),
                () -> assertPowers(none, Operator.Role.INFIX, 6, 7, true),
                () -> assertPowers(glued, Operator.Role.INFIX, 9, 8, false),
                () -> assertPowers(prefix, Operator.Role.PREFIX, 0, 11, false),
                () -> assertPowers(postfix, Operator.Role.POSTFIX, 12, 0, false),
                () -> assertPowers(delimited, Operator.Role.DELIMITED, 14, 0, false),
                () -> assertPowers(ternary, Operator.Role.TERNARY, 17, 16, false),
                () -> assertThat(glued.gluedCount).isEqualTo(2));
    }

    @Test
    @DisplayName("operand label defaults to null and later builder calls replace it")
    void retainsAndReplacesOperandLabel() {
        final OperatorTable unlabeled = OperatorTable.builder()
                .infixLeft(1, kind(BINARY), kind(PLUS))
                .build();
        final OperatorTable labeled = OperatorTable.builder()
                .operandLabel("value")
                .operandLabel("expression")
                .infixLeft(1, kind(BINARY), kind(PLUS))
                .build();

        assertAll(
                () -> assertThat(unlabeled.operandLabel()).isNull(),
                () -> assertThat(labeled.operandLabel()).isEqualTo("expression"));
    }

    @Test
    @DisplayName("without preserves the immutable operand label")
    void withoutKeepsOperandLabel() {
        final OperatorTable table = OperatorTable.builder()
                .operandLabel("expression")
                .infixLeft(1, kind(BINARY), kind(PLUS))
                .prefix(2, kind(PREFIX), kind(MINUS))
                .build();

        assertThat(table.without(kind(PLUS)).operandLabel()).isEqualTo("expression");
    }

    @Test
    @DisplayName("operand label rejects null, blank and closed-builder calls")
    @SuppressWarnings("NullArgumentForNonNullParameter")
    void operandLabelRejectsInvalidCalls() {
        final OperatorTable.Builder builder = OperatorTable.builder()
                .infixLeft(1, kind(BINARY), kind(PLUS));
        final OperatorTable.EnumBuilder<PrattKind> enumBuilder = OperatorTable.builder(PrattKind.KINDS)
                .infixLeft(1, BINARY, PLUS);

        assertAll(
                () -> assertThatNullPointerException().isThrownBy(() -> OperatorTable.builder().operandLabel(null))
                        .withMessage("label"),
                () -> assertThatIllegalArgumentException().isThrownBy(
                                () -> OperatorTable.builder().operandLabel(" \t"))
                        .withMessage("operand label must not be blank"),
                () -> assertThatNullPointerException().isThrownBy(
                                () -> OperatorTable.builder(PrattKind.KINDS).operandLabel(null))
                        .withMessage("label"));
        assertThat(builder.build()).isNotNull();
        assertThat(enumBuilder.build()).isNotNull();

        assertAll(
                () -> assertThatThrownBy(() -> builder.operandLabel(null))
                        .isInstanceOf(IllegalStateException.class)
                        .hasMessage("operator table builder was already built"),
                () -> assertThatThrownBy(() -> enumBuilder.operandLabel(null))
                        .isInstanceOf(IllegalStateException.class)
                        .hasMessage("operator table builder was already built"));
    }

    @Test
    @DisplayName("enum builder maps an operand label and labels do not change table summaries")
    void enumBuilderMapsOperandLabelWithoutChangingToString() {
        final OperatorTable plain = OperatorTable.builder(PrattKind.KINDS)
                .infixLeft(1, BINARY, PLUS)
                .build();
        final OperatorTable labeled = OperatorTable.builder(PrattKind.KINDS)
                .operandLabel("expression")
                .infixLeft(1, BINARY, PLUS)
                .build();

        assertAll(
                () -> assertThat(labeled.operandLabel()).isEqualTo("expression"),
                () -> assertThat(labeled.toString()).isEqualTo(plain.toString()));
    }

    @Test
    @DisplayName("builder methods reject every null reference and indexed variadic null")
    @SuppressWarnings({"NullAway", "DataFlowIssue"})
    void rejectsNullBuilderArguments() {
        final SyntaxKind node = kind(BINARY);
        final SyntaxKind plus = kind(PLUS);

        assertAll(
                () -> assertThatNullPointerException().isThrownBy(() -> OperatorTable.builder(null)),
                () -> assertThatNullPointerException().isThrownBy(
                        () -> OperatorTable.builder().infixLeft(1, null, plus)),
                () -> assertThatNullPointerException().isThrownBy(
                        () -> OperatorTable.builder().infixLeft(1, node, null)),
                () -> assertThatNullPointerException().isThrownBy(
                        () -> OperatorTable.builder().infixLeft(1, node, plus, (SyntaxKind[]) null)),
                () -> assertThatNullPointerException().isThrownBy(
                                () -> OperatorTable.builder().infixLeft(1, node, plus, kind(MINUS), null))
                        .withMessage("more[1]"),
                () -> assertThatNullPointerException().isThrownBy(
                        () -> OperatorTable.builder().infixRight(1, null, plus)),
                () -> assertThatNullPointerException().isThrownBy(
                        () -> OperatorTable.builder().infixNonAssociative(1, node, null)),
                () -> assertThatNullPointerException().isThrownBy(
                        () -> OperatorTable.builder().prefix(1, node, null)),
                () -> assertThatNullPointerException().isThrownBy(
                        () -> OperatorTable.builder().postfix(1, null, plus)),
                () -> assertThatNullPointerException().isThrownBy(() -> OperatorTable.builder().infixGlued(
                        1, null, node, kind(SHR), kind(GT), kind(GT))),
                () -> assertThatNullPointerException().isThrownBy(() -> OperatorTable.builder().infixGlued(
                        1, OperatorTable.Associativity.LEFT, null, kind(SHR), kind(GT), kind(GT))),
                () -> assertThatNullPointerException().isThrownBy(() -> OperatorTable.builder().infixGlued(
                        1, OperatorTable.Associativity.LEFT, node, null, kind(GT), kind(GT))),
                () -> assertThatNullPointerException().isThrownBy(() -> OperatorTable.builder().infixGlued(
                        1, OperatorTable.Associativity.LEFT, node, kind(SHR), null, kind(GT))),
                () -> assertThatNullPointerException().isThrownBy(() -> OperatorTable.builder().infixGlued(
                        1, OperatorTable.Associativity.LEFT, node, kind(SHR), kind(GT), null)),
                () -> assertThatNullPointerException().isThrownBy(() -> OperatorTable.builder().infixGlued(
                        1, OperatorTable.Associativity.LEFT, node, kind(SHR), kind(GT), kind(GT),
                        (SyntaxKind[]) null)),
                () -> assertThatNullPointerException().isThrownBy(() -> OperatorTable.builder().postfixDelimited(
                        1, null, kind(L_BRACKET), kind(R_BRACKET), parser -> { })),
                () -> assertThatNullPointerException().isThrownBy(() -> OperatorTable.builder().postfixDelimited(
                        1, node, null, kind(R_BRACKET), parser -> { })),
                () -> assertThatNullPointerException().isThrownBy(() -> OperatorTable.builder().postfixDelimited(
                        1, node, kind(L_BRACKET), null, parser -> { })),
                () -> assertThatNullPointerException().isThrownBy(() -> OperatorTable.builder().postfixDelimited(
                        1, node, kind(L_BRACKET), kind(R_BRACKET), null)),
                () -> assertThatNullPointerException().isThrownBy(
                        () -> OperatorTable.builder().ternary(1, null, kind(QUESTION), kind(COLON))),
                () -> assertThatNullPointerException().isThrownBy(
                        () -> OperatorTable.builder().ternary(1, node, null, kind(COLON))),
                () -> assertThatNullPointerException().isThrownBy(
                        () -> OperatorTable.builder().ternary(1, node, kind(QUESTION), null)));
    }

    @Test
    @DisplayName("levels one and one thousand are accepted while values outside the range are rejected")
    void validatesLevels() {
        final SyntaxKind node = kind(BINARY);
        final SyntaxKind plus = kind(PLUS);

        assertAll(
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> OperatorTable.builder().infixLeft(0, node, plus))
                        .withMessage("operator level must be in [1, 1000]: 0"),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> OperatorTable.builder().infixLeft(-1, node, plus))
                        .withMessage("operator level must be in [1, 1000]: -1"),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> OperatorTable.builder().infixLeft(1001, node, plus))
                        .withMessage("operator level must be in [1, 1000]: 1001"),
                () -> assertThat(OperatorTable.builder()
                        .infixLeft(1, node, plus)
                        .prefix(1000, kind(PREFIX), kind(MINUS))
                        .build().toString()).contains("levels=1..1000"));
    }

    @Test
    @DisplayName("registrations reject foreign kinds and invalid node and token categories")
    void validatesRegistriesAndCategories() {
        final SyntaxKind foreign = PrattParsers.ForeignKind.KINDS.kind(PrattParsers.ForeignKind.OP);

        assertAll(
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> OperatorTable.builder()
                                .infixLeft(1, kind(BINARY), kind(PLUS), foreign))
                        .withMessage("kind foreignkind:OP belongs to a different registry"),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> OperatorTable.builder().infixLeft(1, kind(PLUS), kind(MINUS)))
                        .withMessageContaining("is not a node kind"),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> OperatorTable.builder().infixLeft(1, kind(BINARY), kind(BINARY)))
                        .withMessageContaining("is not usable as an operator token"),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> OperatorTable.builder().infixLeft(1, kind(BINARY), kind(WHITESPACE)))
                        .withMessageContaining("is not usable as an operator token"),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> OperatorTable.builder().infixLeft(1, kind(BINARY), kind(EOF)))
                        .withMessageContaining("is the end-of-input kind"));
    }

    @Test
    @DisplayName("glued registrations accept two and eight components and reject nine")
    void validatesGluedArity() {
        final OperatorTable two = OperatorTable.builder()
                .infixGlued(1, OperatorTable.Associativity.LEFT, kind(BINARY), kind(SHR), kind(GT), kind(GT))
                .build();
        final OperatorTable eight = OperatorTable.builder()
                .infixGlued(1, OperatorTable.Associativity.LEFT, kind(BINARY), kind(SHR), kind(GT), kind(GT),
                        kind(GT), kind(GT), kind(GT), kind(GT), kind(GT), kind(GT))
                .build();

        assertAll(
                () -> assertThat(two.glued(kind(GT).id())[0].gluedCount).isEqualTo(2),
                () -> assertThat(eight.glued(kind(GT).id())[0].gluedCount).isEqualTo(8),
                () -> assertThatIllegalArgumentException().isThrownBy(() -> OperatorTable.builder().infixGlued(
                                1, OperatorTable.Associativity.LEFT, kind(BINARY), kind(SHR), kind(GT), kind(GT),
                                kind(GT), kind(GT), kind(GT), kind(GT), kind(GT), kind(GT), kind(GT)))
                        .withMessage("glued operator arity must be in [2, 8]: 9"));
    }

    @Test
    @DisplayName("glued candidates are longest first with stable registration order for ties")
    void ordersGluedCandidatesDeterministically() {
        final OperatorTable table = OperatorTable.builder()
                .infixGlued(1, OperatorTable.Associativity.LEFT, kind(BINARY), kind(SHR),
                        kind(GT), kind(GT))
                .infixGlued(1, OperatorTable.Associativity.LEFT, kind(BINARY), kind(EQ_EQ),
                        kind(GT), kind(PLUS))
                .infixGlued(1, OperatorTable.Associativity.LEFT, kind(BINARY), kind(LT),
                        kind(GT), kind(GT), kind(GT))
                .build();

        final Operator[] candidates = table.glued(kind(GT).id());

        assertThat(candidates).extracting(operator -> operator.operator)
                .containsExactly(kind(LT), kind(SHR), kind(EQ_EQ));
    }

    @Test
    @DisplayName("plain, prefix and glued roles enforce only their own conflict keys")
    void validatesRoleConflicts() {
        assertAll(
                () -> assertThatThrownBy(() -> OperatorTable.builder()
                        .infixLeft(1, kind(BINARY), kind(PLUS))
                        .infixRight(2, kind(BINARY), kind(PLUS)))
                        .isInstanceOf(IllegalStateException.class)
                        .hasMessageContaining("already registered as an infix, postfix or ternary operator"),
                () -> assertThatThrownBy(() -> OperatorTable.builder()
                        .infixLeft(1, kind(BINARY), kind(PLUS))
                        .postfix(2, kind(POSTFIX), kind(PLUS)))
                        .isInstanceOf(IllegalStateException.class),
                () -> assertThatThrownBy(() -> OperatorTable.builder()
                        .postfix(1, kind(POSTFIX), kind(QUESTION))
                        .ternary(2, kind(CONDITIONAL), kind(QUESTION), kind(COLON)))
                        .isInstanceOf(IllegalStateException.class),
                () -> assertThatThrownBy(() -> OperatorTable.builder()
                        .ternary(1, kind(CONDITIONAL), kind(L_BRACKET), kind(COLON))
                        .postfixDelimited(2, kind(INDEX), kind(L_BRACKET), kind(R_BRACKET), parser -> { }))
                        .isInstanceOf(IllegalStateException.class),
                () -> assertThatThrownBy(() -> OperatorTable.builder()
                        .prefix(1, kind(PREFIX), kind(MINUS))
                        .prefix(2, kind(PREFIX), kind(MINUS)))
                        .isInstanceOf(IllegalStateException.class)
                        .hasMessageContaining("already registered as a prefix operator"),
                () -> assertThat(OperatorTable.builder()
                        .infixLeft(1, kind(BINARY), kind(MINUS))
                        .prefix(2, kind(PREFIX), kind(MINUS))
                        .build()).isNotNull(),
                () -> assertThat(OperatorTable.builder()
                        .infixLeft(1, kind(BINARY), kind(GT))
                        .infixGlued(2, OperatorTable.Associativity.LEFT, kind(BINARY), kind(SHR),
                                kind(GT), kind(GT))
                        .build()).isNotNull(),
                () -> assertThatThrownBy(() -> OperatorTable.builder()
                        .infixGlued(1, OperatorTable.Associativity.LEFT, kind(BINARY), kind(SHR),
                                kind(GT), kind(GT))
                        .infixGlued(2, OperatorTable.Associativity.LEFT, kind(BINARY), kind(EQ),
                                kind(GT), kind(GT)))
                        .isInstanceOf(IllegalStateException.class)
                        .hasMessageContaining("glued operator"));
    }

    @Test
    @DisplayName("a level rejects mixed left and right infix shapes but accepts exempt roles")
    void validatesAssociativityPerLevel() {
        assertAll(
                () -> assertThatThrownBy(() -> OperatorTable.builder()
                        .infixLeft(1, kind(BINARY), kind(PLUS))
                        .infixRight(1, kind(BINARY), kind(EQ)))
                        .isInstanceOf(IllegalStateException.class)
                        .hasMessage("level 1 already holds left-associative infix operators"),
                () -> assertThatThrownBy(() -> OperatorTable.builder()
                        .infixRight(1, kind(BINARY), kind(EQ))
                        .infixNonAssociative(1, kind(COMPARISON), kind(EQ_EQ)))
                        .isInstanceOf(IllegalStateException.class)
                        .hasMessage("level 1 already holds right-associative infix operators"),
                () -> assertThat(OperatorTable.builder()
                        .infixLeft(1, kind(BINARY), kind(PLUS))
                        .infixNonAssociative(1, kind(COMPARISON), kind(EQ_EQ))
                        .prefix(1, kind(PREFIX), kind(MINUS))
                        .ternary(1, kind(CONDITIONAL), kind(QUESTION), kind(COLON))
                        .build()).isNotNull());
    }

    @Test
    @DisplayName("empty, reused and already-built builders fail with stable lifecycle messages")
    void enforcesBuilderLifecycle() {
        final OperatorTable.Builder builder = OperatorTable.builder()
                .infixLeft(1, kind(BINARY), kind(PLUS));
        assertThat(builder.build()).isNotNull();

        assertAll(
                () -> assertThatThrownBy(() -> OperatorTable.builder().build())
                        .isInstanceOf(IllegalStateException.class)
                        .hasMessage("an operator table needs at least one operator"),
                () -> assertThatThrownBy(builder::build)
                        .isInstanceOf(IllegalStateException.class)
                        .hasMessage("operator table builder was already built"),
                () -> assertThatThrownBy(() -> builder.prefix(2, kind(PREFIX), kind(MINUS)))
                        .isInstanceOf(IllegalStateException.class)
                        .hasMessage("operator table builder was already built"));
    }

    @Test
    @DisplayName("a closed builder reports its lifecycle state before validating mutator arguments")
    void checksBuilderLifecycleBeforeMutatorArguments() {
        final OperatorTable.Builder builder = OperatorTable.builder()
                .infixLeft(1, kind(BINARY), kind(PLUS));
        final OperatorTable.EnumBuilder<PrattKind> enumBuilder = OperatorTable.builder(PrattKind.KINDS)
                .infixLeft(1, BINARY, PLUS);
        assertThat(builder.build()).isNotNull();
        assertThat(enumBuilder.build()).isNotNull();

        assertAll(
                () -> assertThatThrownBy(() -> builder.infixLeft(0, kind(BINARY), kind(PLUS)))
                        .isInstanceOf(IllegalStateException.class)
                        .hasMessage("operator table builder was already built"),
                () -> assertThatThrownBy(() -> builder.infixRight(1, kind(BINARY), kind(EQ)))
                        .isInstanceOf(IllegalStateException.class)
                        .hasMessage("operator table builder was already built"),
                () -> assertThatThrownBy(() -> enumBuilder.infixLeft(0, BINARY, PLUS))
                        .isInstanceOf(IllegalStateException.class)
                        .hasMessage("operator table builder was already built"));
    }

    @Test
    @DisplayName("a rejected registration leaves an unbound builder reusable")
    void rejectedRegistrationIsAtomic() {
        final OperatorTable.Builder builder = OperatorTable.builder();
        assertThatIllegalArgumentException()
                .isThrownBy(() -> builder.infixLeft(0, kind(BINARY), kind(PLUS)));

        final OperatorTable table = builder.infixLeft(1, kind(BINARY), kind(PLUS)).build();

        assertThat(table.led(kind(PLUS).id())).isNotNull();
    }

    @Test
    @DisplayName("construction retains but never invokes a delimited inner rule")
    void doesNotInvokeRulesWhileBuilding() {
        final AtomicInteger calls = new AtomicInteger();

        final OperatorTable table = OperatorTable.builder().postfixDelimited(
                1, kind(INDEX), kind(L_BRACKET), kind(R_BRACKET), parser -> calls.incrementAndGet()).build();

        assertAll(
                () -> assertThat(table).isNotNull(),
                () -> assertThat(calls).hasValue(0));
    }

    @Test
    @DisplayName("prefix operator sets are cached, immutable and registry-bound")
    void exposesPrefixOperators() {
        final OperatorTable table = OperatorTable.builder()
                .infixLeft(1, kind(BINARY), kind(PLUS))
                .prefix(2, kind(PREFIX), kind(MINUS), kind(BANG))
                .build();
        final KindSet expected = KindSet.of(kind(MINUS), kind(BANG));
        final KindSet first = table.prefixOperators();

        assertAll(
                () -> assertThat(first).isEqualTo(expected),
                () -> assertThat(table.prefixOperators()).isSameAs(first),
                () -> assertThat(table.without(kind(PLUS)).prefixOperators()).isEqualTo(expected),
                () -> assertThat(OperatorTable.builder().infixLeft(1, kind(BINARY), kind(PLUS))
                        .build().prefixOperators().registry()).isSameAs(PrattKind.KINDS.registry()));
    }

    @Test
    @DisplayName("operator token sets contain every role component and follow derivation")
    void exposesOperatorTokens() {
        final OperatorTable table = OperatorTable.builder()
                .infixLeft(1, kind(BINARY), kind(PLUS), kind(MINUS))
                .infixGlued(2, OperatorTable.Associativity.LEFT, kind(BINARY), kind(SHR), kind(GT), kind(GT))
                .prefix(3, kind(PREFIX), kind(MINUS), kind(BANG))
                .postfix(4, kind(POSTFIX), kind(BANG))
                .postfixDelimited(5, kind(INDEX), kind(L_BRACKET), kind(R_BRACKET), parser -> { })
                .ternary(6, kind(CONDITIONAL), kind(QUESTION), kind(COLON))
                .build();
        final KindSet first = table.operatorTokens();
        final OperatorTable empty = table.without(
                kind(PLUS), kind(MINUS), kind(SHR), kind(BANG), kind(L_BRACKET), kind(QUESTION));

        assertAll(
                () -> assertThat(first.toList()).containsExactly(
                        kind(PLUS), kind(MINUS), kind(BANG), kind(GT), kind(SHR), kind(QUESTION), kind(COLON),
                        kind(L_BRACKET), kind(R_BRACKET)),
                () -> assertThat(table.operatorTokens()).isSameAs(first),
                () -> assertThat(table.without(kind(PLUS)).operatorTokens().toList())
                        .contains(kind(MINUS))
                        .doesNotContain(kind(PLUS)),
                () -> assertThat(empty.operatorTokens().toList()).isEmpty(),
                () -> assertThat(empty.operatorTokens().registry()).isSameAs(PrattKind.KINDS.registry()));
    }

    @Test
    @DisplayName("without removes each named role while preserving receiver state and registry")
    void derivesRestrictedTables() {
        final OperatorTable table = OperatorTable.builder()
                .infixLeft(1, kind(BINARY), kind(PLUS), kind(EQ_EQ))
                .infixGlued(2, OperatorTable.Associativity.LEFT, kind(BINARY), kind(SHR), kind(GT), kind(GT))
                .prefix(3, kind(PREFIX), kind(MINUS))
                .postfixDelimited(4, kind(INDEX), kind(L_BRACKET), kind(R_BRACKET), parser -> { })
                .ternary(5, kind(CONDITIONAL), kind(QUESTION), kind(COLON))
                .build();

        final OperatorTable noPlain = table.without(kind(EQ_EQ));
        final OperatorTable noGlued = table.without(kind(SHR));
        final OperatorTable noDelimited = table.without(kind(L_BRACKET));
        final OperatorTable noTernary = table.without(kind(QUESTION));
        final OperatorTable unknown = table.without(kind(STAR));
        final OperatorTable empty = table.without(
                kind(PLUS), kind(EQ_EQ), kind(SHR), kind(MINUS), kind(L_BRACKET), kind(QUESTION));

        assertAll(
                () -> assertThat(noPlain.led(kind(EQ_EQ).id())).isNull(),
                () -> assertThat(noGlued.glued(kind(GT).id())).isNull(),
                () -> assertThat(noDelimited.led(kind(L_BRACKET).id())).isNull(),
                () -> assertThat(noTernary.led(kind(QUESTION).id())).isNull(),
                () -> assertThat(unknown.led(kind(PLUS).id())).isNotNull(),
                () -> assertThat(empty.prefixOperators().toList()).isEmpty(),
                () -> assertThat(empty.prefixOperators().registry()).isSameAs(PrattKind.KINDS.registry()),
                () -> assertThat(table.led(kind(EQ_EQ).id())).isNotNull(),
                () -> assertThat(table.glued(kind(GT).id())).isNotNull(),
                () -> assertThat(table.nud(kind(MINUS).id())).isNotNull());
    }

    @Test
    @DisplayName("without removes every role registered under one shared operator token")
    void removesEveryRoleNamedBySharedOperatorToken() {
        final OperatorTable table = OperatorTable.builder()
                .infixLeft(1, kind(BINARY), kind(MINUS))
                .prefix(2, kind(PREFIX), kind(MINUS))
                .build();

        final OperatorTable restricted = table.without(kind(MINUS));

        assertAll(
                () -> assertThat(restricted.led(kind(MINUS).id())).isNull(),
                () -> assertThat(restricted.nud(kind(MINUS).id())).isNull(),
                () -> assertThat(restricted).hasToString(
                        "OperatorTable[operators=0, levels=empty, registry=" + PrattKind.KINDS.registry() + "]"),
                () -> assertThat(table.led(kind(MINUS).id())).isNotNull(),
                () -> assertThat(table.nud(kind(MINUS).id())).isNotNull());
    }

    @Test
    @DisplayName("without rejects null and foreign kinds")
    @SuppressWarnings({"NullAway", "DataFlowIssue"})
    void validatesWithoutArguments() {
        final OperatorTable table = OperatorTable.builder().infixLeft(1, kind(BINARY), kind(PLUS)).build();
        final SyntaxKind foreign = PrattParsers.ForeignKind.KINDS.kind(PrattParsers.ForeignKind.OP);

        assertAll(
                () -> assertThatNullPointerException().isThrownBy(() -> table.without(null)),
                () -> assertThatNullPointerException().isThrownBy(
                        () -> table.without(kind(PLUS), (SyntaxKind[]) null)),
                () -> assertThatNullPointerException().isThrownBy(
                                () -> table.without(kind(PLUS), kind(MINUS), null))
                        .withMessage("rest[1]"),
                () -> assertThatIllegalArgumentException().isThrownBy(() -> table.without(foreign))
                        .withMessage("kind foreignkind:OP belongs to a different registry"));
    }

    @Test
    @DisplayName("bounded string form reports registration count and level range")
    void summarizesTable() {
        final OperatorTable table = OperatorTable.builder()
                .infixLeft(1, kind(BINARY), kind(PLUS))
                .prefix(4, kind(PREFIX), kind(MINUS))
                .build();

        assertAll(
                () -> assertThat(table.toString()).contains("operators=2", "levels=1..4", "registry="),
                () -> assertThat(table.toString()).doesNotContain("\n"),
                () -> assertThat(table.without(kind(PLUS), kind(MINUS)).toString())
                        .contains("operators=0", "levels=empty"),
                () -> assertThat(table.nud(kind(MINUS).id()).toString())
                        .isEqualTo("Operator[PREFIX `-` level=4 lbp=0 rbp=9]"));
    }

    @Test
    @DisplayName("enum and syntax-kind builders produce identical event parses")
    void enumBuilderMatchesSyntaxKindBuilder() {
        final OperatorTable direct = OperatorTable.builder()
                .infixLeft(1, kind(BINARY), kind(PLUS), kind(MINUS))
                .build();
        final OperatorTable mapped = OperatorTable.builder(PrattKind.KINDS)
                .infixLeft(1, BINARY, PLUS, MINUS)
                .build();

        assertThat(parseDump(mapped)).isEqualTo(parseDump(direct));
    }

    @Test
    @DisplayName("enum builder maps every role and preserves delegate failures")
    @SuppressWarnings({"NullAway", "DataFlowIssue"})
    void mapsEnumBuilderMethods() {
        final OperatorTable table = OperatorTable.builder(PrattKind.KINDS)
                .infixLeft(1, BINARY, PLUS)
                .infixRight(2, BINARY, EQ)
                .infixNonAssociative(3, COMPARISON, EQ_EQ)
                .infixGlued(4, OperatorTable.Associativity.LEFT, BINARY, SHR, GT, GT)
                .prefix(5, PREFIX, MINUS)
                .postfix(6, POSTFIX, BANG)
                .postfixDelimited(7, INDEX, L_BRACKET, R_BRACKET, parser -> { })
                .ternary(8, CONDITIONAL, QUESTION, COLON)
                .build();

        assertAll(
                () -> assertThat(table.led(kind(PLUS).id())).isNotNull(),
                () -> assertThat(table.led(kind(EQ).id())).isNotNull(),
                () -> assertThat(table.led(kind(EQ_EQ).id())).isNotNull(),
                () -> assertThat(table.glued(kind(GT).id())).isNotNull(),
                () -> assertThat(table.nud(kind(MINUS).id())).isNotNull(),
                () -> assertThat(table.led(kind(BANG).id())).isNotNull(),
                () -> assertThat(table.led(kind(L_BRACKET).id())).isNotNull(),
                () -> assertThat(table.led(kind(QUESTION).id())).isNotNull(),
                () -> assertThatNullPointerException().isThrownBy(
                        () -> OperatorTable.builder(PrattKind.KINDS).infixLeft(1, null, PLUS)),
                () -> assertThatIllegalArgumentException().isThrownBy(
                                () -> OperatorTable.builder(PrattKind.KINDS).prefix(0, PREFIX, MINUS))
                        .withMessage("operator level must be in [1, 1000]: 0"));
    }

    @Test
    @DisplayName("lookups return null for a kind registered after the table was built")
    void boundsChecksLateKindIds() {
        final OperatorTable table = OperatorTable.builder()
                .infixLeft(1, kind(BINARY), kind(PLUS))
                .build();
        final SyntaxKind late = PrattKind.KINDS.registry().register("late", "TOKEN", KindSpec.token());

        assertAll(
                () -> assertThat(table.led(late.id())).isNull(),
                () -> assertThat(table.nud(late.id())).isNull(),
                () -> assertThat(table.glued(late.id())).isNull());
    }

    /**
     * Resolves one fixture declaration.
     *
     * @param declaration the declaration to resolve
     * @return the shared syntax kind
     */
    @NotNull
    private static SyntaxKind kind(@NotNull final PrattKind declaration) {
        return PrattParsers.kind(declaration);
    }

    /**
     * Asserts the complete internal binding-power tuple of one present operator.
     *
     * @param operator the operator entry to inspect
     * @param role the expected reduction role
     * @param lbp the expected left binding power
     * @param rbp the expected right binding power
     * @param nonAssociative whether the entry must diagnose chaining
     */
    private static void assertPowers(@Nullable final Operator operator, @NotNull final Operator.Role role,
                                     final int lbp, final int rbp, final boolean nonAssociative) {
        assertThat(operator).isNotNull();
        assertAll(
                () -> assertThat(operator.role).isEqualTo(role),
                () -> assertThat(operator.lbp).isEqualTo(lbp),
                () -> assertThat(operator.rbp).isEqualTo(rbp),
                () -> assertThat(operator.nonAssociative).isEqualTo(nonAssociative));
    }

    /**
     * Parses one fixed expression for enum/direct builder equivalence.
     *
     * @param table the table under test
     * @return the literal event dump
     */
    @NotNull
    private static String parseDump(@NotNull final OperatorTable table) {
        final ParseResult<Void> result = PrattParsers.treeResult(PrattParsers.buffer(
                        PrattParsers.piece(NUMBER, "1"),
                        PrattParsers.piece(PLUS, "+"),
                        PrattParsers.piece(NUMBER, "2")),
                ParseOptions.tree(), parser -> Pratt.expression(parser, table, PrattParsers::recordingAtom));
        return Objects.requireNonNull(result.events(), "events").dump();
    }
}
