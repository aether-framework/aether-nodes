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

package de.splatgames.aether.nodes.runtime.code;

import de.splatgames.aether.nodes.runtime.ExecutionContext;
import de.splatgames.aether.nodes.runtime.ExecutionLimits;
import de.splatgames.aether.nodes.runtime.StepLimitExceeded;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies trampoline values, exact metering, aborts and constant-stack execution.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class TrampolineTest {

    @Test
    @DisplayName("an initial done bounce returns its nullable value without charging a step")
    void runsDoneWithoutCharge() {
        final ExecutionContext context = unlimitedContext();

        assertAll(
                () -> assertThat(Trampoline.run(Bounce.done("value"), context)).isEqualTo("value"),
                () -> assertThat(context.stepsUsed()).isZero());
    }

    @Test
    @DisplayName("one thousand deferred additions produce the literal sum and step count")
    void sumsOneThousandBounces() {
        final ExecutionContext context = unlimitedContext();

        final Long result = Trampoline.run(sumDown(1_000L, 0L), context);

        assertAll(
                () -> assertThat(result).isEqualTo(500_500L),
                () -> assertThat(context.stepsUsed()).isEqualTo(1_000L));
    }

    @Test
    @Timeout(60)
    @DisplayName("ten million bounces complete on a 256 KiB stack")
    void runsTenMillionBouncesOnConstantStack() throws InterruptedException {
        final ExecutionContext context = unlimitedContext();
        final AtomicReference<Long> result = new AtomicReference<>();
        final AtomicReference<Throwable> failure = new AtomicReference<>();
        final Thread thread = new Thread(null, () -> {
            try {
                result.set(Trampoline.run(countDown(10_000_000L), context));
            } catch (final Throwable throwable) {
                failure.set(throwable);
            }
        }, "trampoline", 262_144L);
        thread.setDaemon(true);

        thread.start();
        thread.join(60_000L);
        if (thread.isAlive()) {
            thread.interrupt();
            thread.join(60_000L);
        }

        assertAll(
                () -> assertThat(thread.isAlive()).isFalse(),
                () -> assertThat(failure.get()).isNull(),
                () -> assertThat(result.get()).isEqualTo(0L),
                () -> assertThat(context.stepsUsed()).isEqualTo(10_000_000L));
    }

    @Test
    @DisplayName("the eleventh bounce aborts an exact ten-step context")
    void enforcesStepLimitBeforeExecutingRejectedBounce() {
        final ExecutionContext context = ExecutionContext.builder()
                .limits(ExecutionLimits.DEFAULTS.withMaxSteps(10L))
                .build();
        final AtomicInteger callbacks = new AtomicInteger();

        assertAll(
                () -> assertThatThrownBy(() -> Trampoline.run(countDown(11L, callbacks), context))
                        .isInstanceOf(StepLimitExceeded.class),
                () -> assertThat(context.stepsUsed()).isEqualTo(10L),
                () -> assertThat(callbacks).hasValue(10));
    }

    @Test
    @DisplayName("null inputs and a null step result fail with named messages")
    void rejectsNulls() {
        final ExecutionContext context = unlimitedContext();
        final Bounce<Long> start = Bounce.more(ignored -> null);

        assertAll(
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> Trampoline.run(null, context))
                        .withMessage("start"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> Trampoline.run(Bounce.done(1L), null))
                        .withMessage("context"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> Trampoline.run(start, context))
                        .withMessage("bounce step returned null"));
    }

    /**
     * Creates an unlimited context for exact trampoline step assertions.
     *
     * @return a fresh unlimited context
     */
    @NotNull
    private static ExecutionContext unlimitedContext() {
        return ExecutionContext.builder().limits(ExecutionLimits.UNLIMITED).build();
    }

    /**
     * Defers one addition for each remaining positive integer.
     *
     * @param remaining next integer to add
     * @param sum accumulated sum
     * @return the next deferred or completed bounce
     */
    @NotNull
    private static Bounce<Long> sumDown(final long remaining, final long sum) {
        if (remaining == 0L) {
            return Bounce.done(sum);
        }
        return Bounce.more(context -> sumDown(remaining - 1L, sum + remaining));
    }

    /**
     * Defers exactly one bounce per remaining count.
     *
     * @param remaining number of deferred transitions left
     * @return the next deferred or completed bounce
     */
    @NotNull
    private static Bounce<Long> countDown(final long remaining) {
        if (remaining == 0L) {
            return Bounce.done(0L);
        }
        return Bounce.more(context -> countDown(remaining - 1L));
    }

    /**
     * Defers one counted callback per remaining transition.
     *
     * @param remaining number of deferred transitions left
     * @param callbacks counter incremented only after a bounce's step was accepted
     * @return the next deferred or completed bounce
     */
    @NotNull
    private static Bounce<Long> countDown(final long remaining, @NotNull final AtomicInteger callbacks) {
        if (remaining == 0L) {
            return Bounce.done(0L);
        }
        return Bounce.more(context -> {
            callbacks.incrementAndGet();
            return countDown(remaining - 1L, callbacks);
        });
    }
}
