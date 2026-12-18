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

package de.splatgames.aether.nodes.tree;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies partial-strategy factories and combinator truth tables.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class StrategyTest {

    @Test
    @DisplayName("identity always succeeds while fail always declines a non-null node")
    @SuppressWarnings("NullArgumentForNonNullParameter")
    void suppliesIdentityAndFailure() {
        final RecordFixtures.Expr node = new RecordFixtures.Num(1);

        assertAll(
                () -> assertThat(Strategy.<RecordFixtures.Expr>identity().apply(node)).isSameAs(node),
                () -> assertThat(Strategy.<RecordFixtures.Expr>fail().apply(node)).isNull(),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> Strategy.<RecordFixtures.Expr>identity().apply(null))
                        .withMessage("node"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> Strategy.<RecordFixtures.Expr>fail().apply(null))
                        .withMessage("node"));
    }

    @Test
    @DisplayName("orElse invokes its fallback only after the receiver fails")
    void fallsBackOnlyOnFailure() {
        final AtomicInteger fallbackCalls = new AtomicInteger();
        final Strategy<RecordFixtures.Expr> fallback = node -> {
            fallbackCalls.incrementAndGet();
            return new RecordFixtures.Num(9);
        };
        final Strategy<RecordFixtures.Expr> success = Strategy.identity();
        final Strategy<RecordFixtures.Expr> failure = Strategy.fail();
        final RecordFixtures.Expr node = new RecordFixtures.Num(1);

        assertThat(success.orElse(fallback).apply(node)).isSameAs(node);
        assertThat(fallbackCalls).hasValue(0);
        assertThat(failure.orElse(fallback).apply(node)).isEqualTo(new RecordFixtures.Num(9));
        assertThat(fallbackCalls).hasValue(1);
    }

    @Test
    @DisplayName("andThen requires both strategies to succeed and passes the first result")
    void sequencesSuccessfulResults() {
        final Strategy<RecordFixtures.Expr> increment = Strategy.rule(
                RecordFixtures.Num.class, number -> new RecordFixtures.Num(number.value() + 1));
        final Strategy<RecordFixtures.Expr> doubleValue = Strategy.rule(
                RecordFixtures.Num.class, number -> new RecordFixtures.Num(number.value() * 2));

        assertThat(increment.andThen(doubleValue).apply(new RecordFixtures.Num(3)))
                .isEqualTo(new RecordFixtures.Num(8));
        assertThat(Strategy.<RecordFixtures.Expr>fail().andThen(doubleValue)
                .apply(new RecordFixtures.Num(3))).isNull();
        assertThat(increment.andThen(Strategy.fail()).apply(new RecordFixtures.Num(3))).isNull();
    }

    @Test
    @DisplayName("attempt converts failure to identity and preserves successful results")
    void convertsFailureToIdentity() {
        final RecordFixtures.Expr number = new RecordFixtures.Num(2);
        final Strategy<RecordFixtures.Expr> negate = Strategy.rule(
                RecordFixtures.Num.class, value -> new RecordFixtures.Num(-value.value()));

        assertThat(Strategy.<RecordFixtures.Expr>fail().attempt().apply(number)).isSameAs(number);
        assertThat(negate.attempt().apply(number)).isEqualTo(new RecordFixtures.Num(-2));
    }

    @Test
    @DisplayName("typed rules distinguish subtype matches, mismatches, decline and unchanged success")
    void appliesTypedRules() {
        final RecordFixtures.Num number = new RecordFixtures.Num(4);
        final Strategy<RecordFixtures.Expr> match = Strategy.rule(
                RecordFixtures.Num.class, value -> new RecordFixtures.Num(value.value() + 1));
        final Strategy<RecordFixtures.Expr> decline = Strategy.rule(RecordFixtures.Num.class, value -> null);
        final Strategy<RecordFixtures.Expr> unchanged = Strategy.rule(RecordFixtures.Num.class, value -> value);

        assertAll(
                () -> assertThat(match.apply(number)).isEqualTo(new RecordFixtures.Num(5)),
                () -> assertThat(match.apply(RecordFixtures.Nil.INSTANCE)).isNull(),
                () -> assertThat(decline.apply(number)).isNull(),
                () -> assertThat(unchanged.apply(number)).isSameAs(number));
    }

    @Test
    @DisplayName("combinators reject null operands and returned strategies reject null nodes")
    @SuppressWarnings("NullArgumentForNonNullParameter")
    void rejectsNullArguments() {
        final Strategy<RecordFixtures.Expr> identity = Strategy.identity();

        assertAll(
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> identity.orElse(null))
                        .withMessage("other"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> identity.andThen(null))
                        .withMessage("next"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> Strategy.rule(null, value -> value))
                        .withMessage("type"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> Strategy.rule(RecordFixtures.Num.class, null))
                        .withMessage("function"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> identity.orElse(Strategy.fail()).apply(null))
                        .withMessage("node"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> identity.andThen(Strategy.identity()).apply(null))
                        .withMessage("node"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> identity.attempt().apply(null))
                        .withMessage("node"));
    }
}
