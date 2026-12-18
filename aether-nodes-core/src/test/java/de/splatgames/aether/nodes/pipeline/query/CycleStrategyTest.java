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

package de.splatgames.aether.nodes.pipeline.query;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.BinaryOperator;
import java.util.function.Function;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies all cycle-strategy values and unsupported evaluator branches.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class CycleStrategyTest {

    @Test
    @DisplayName("fail factory returns one shared interchangeable strategy")
    void failIsShared() {
        assertThat(CycleStrategy.<Integer, Integer>fail())
                .isSameAs(CycleStrategy.<String, String>fail());
    }

    @Test
    @DisplayName("fallback stores its callback and rejects null")
    void fallbackValidatesCallback() {
        final CycleFallback<Integer, Integer> callback = (cycle, key, diagnostics) -> key;
        final CycleStrategy<Integer, Integer> strategy = CycleStrategy.fallback(callback);

        assertAll(
                () -> assertThat(strategy).isEqualTo(new CycleStrategy.Fallback<>(callback)),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> CycleStrategy.fallback(null))
                        .withMessage("fallback"));
    }

    @Test
    @DisplayName("fixpoint factory uses 200 and validates functions and explicit limits")
    void fixpointValidatesConfiguration() {
        final Function<Integer, Integer> initial = key -> 0;
        final BinaryOperator<Integer> iterate = Integer::sum;
        final CycleStrategy.Fixpoint<Integer, Integer> strategy =
                (CycleStrategy.Fixpoint<Integer, Integer>) CycleStrategy.fixpoint(initial, iterate);

        assertAll(
                () -> assertThat(strategy.maxIterations()).isEqualTo(200),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> new CycleStrategy.Fixpoint<Integer, Integer>(null, iterate, 1))
                        .withMessage("initial"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> new CycleStrategy.Fixpoint<>(initial, null, 1))
                        .withMessage("iterate"),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> new CycleStrategy.Fixpoint<>(initial, iterate, 0))
                        .withMessage("maxIterations must be between 1 and 100000: 0"),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> new CycleStrategy.Fixpoint<>(initial, iterate, 100_001))
                        .withMessage("maxIterations must be between 1 and 100000: 100001"));
    }

    @Test
    @DisplayName("fallback-headed self-cycle returns and memoizes its fallback")
    void fallbackHeadedSelfCycleReturnsFallback() {
        final AtomicInteger fallbackCalls = new AtomicInteger();
        final AtomicReference<QueryCycle> observedCycle = new AtomicReference<>();
        final AtomicReference<QueryDef<Integer, Integer>> reference = new AtomicReference<>();
        final QueryDef<Integer, Integer> definition = QueryDef
                .<Integer, Integer>builder("fallbackHead", (context, key) -> context.get(reference.get(), key))
                .cycleStrategy(CycleStrategy.fallback((cycle, key, diagnostics) -> {
                    fallbackCalls.incrementAndGet();
                    observedCycle.set(cycle);
                    return key + 1;
                }))
                .build();
        reference.set(definition);
        final QueryEvaluator evaluator = QueryEvaluator.create();

        assertAll(
                () -> assertThat(evaluator.get(definition, 1)).isEqualTo(2),
                () -> assertThat(evaluator.get(definition, 1)).isEqualTo(2),
                () -> assertThat(fallbackCalls).hasValue(1),
                () -> assertThat(observedCycle.get().frames()).hasSize(1),
                () -> assertThat(observedCycle.get().head().query()).isSameAs(definition),
                () -> assertThat(evaluator.statistics().cycles()).isOne(),
                () -> assertThat(evaluator.statistics().liveMemos()).isOne());
    }

    @Test
    @DisplayName("fixpoint-headed self-cycle converges from its initial assumption")
    void fixpointHeadedSelfCycleConverges() {
        final AtomicInteger invocations = new AtomicInteger();
        final AtomicReference<QueryDef<Integer, Integer>> reference = new AtomicReference<>();
        final QueryDef<Integer, Integer> definition = QueryDef
                .<Integer, Integer>builder("fixpointHead", (context, key) -> {
                    invocations.incrementAndGet();
                    return context.get(reference.get(), key);
                })
                .cycleStrategy(CycleStrategy.fixpoint(key -> 7, (assumed, computed) -> computed))
                .build();
        reference.set(definition);
        final QueryEvaluator evaluator = QueryEvaluator.create();

        assertAll(
                () -> assertThat(evaluator.get(definition, 1)).isEqualTo(7),
                () -> assertThat(evaluator.get(definition, 1)).isEqualTo(7),
                () -> assertThat(invocations).hasValue(1),
                () -> assertThat(evaluator.statistics().cycles()).isOne(),
                () -> assertThat(evaluator.statistics().liveMemos()).isOne());
    }
}
