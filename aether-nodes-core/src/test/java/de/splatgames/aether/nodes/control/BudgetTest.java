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

package de.splatgames.aether.nodes.control;

import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.io.InputStream;
import java.io.Serial;
import java.lang.classfile.Attributes;
import java.lang.classfile.ClassFile;
import java.lang.classfile.ClassModel;
import java.lang.classfile.MethodModel;
import java.lang.classfile.attribute.CodeAttribute;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.LongSupplier;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatIllegalStateException;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertThrows;

/**
 * Verifies budget accounting, check cadence, deadlines and sticky exhaustion.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class BudgetTest {

    @Test
    @DisplayName("defaults expose the documented limits, token, interval and text")
    void usesDocumentedDefaults() {
        final Budget budget = Budget.defaults();

        assertAll(
                () -> assertThat(budget.limits()).isSameAs(BudgetLimits.defaults()),
                () -> assertThat(budget.checkInterval()).isEqualTo(1_024),
                () -> assertThat(budget.cancellation()).isSameAs(Cancellation.NONE),
                () -> assertThat(budget.label()).isNull(),
                () -> assertThat(budget.exhaustion()).isNull(),
                () -> assertThat(budget).hasToString(
                        "Budget[steps=0/100000000, depth=0/10000, size=0/1073741824, "
                                + "timeout=none, label=none, exhausted=none]"));
    }

    @Test
    @DisplayName("single steps succeed exactly through every tested limit and interval")
    void enforcesExactStepLimit() {
        final long[] limits = {1L, 5L, 1_024L, 1_025L, 3_000L};
        final int[] intervals = {1, 2, 7, 1_024};
        for (final long limit : limits) {
            for (final int interval : intervals) {
                final Budget budget = Budget.builder()
                        .limits(BudgetLimits.defaults().withMaxSteps(limit))
                        .checkInterval(interval)
                        .build();
                for (long step = 0L; step < limit; step++) {
                    budget.step();
                }

                final BudgetExceededException exceeded =
                        assertThrows(BudgetExceededException.class, budget::step);

                assertAll(
                        () -> assertThat(exceeded.dimension()).isEqualTo(BudgetDimension.STEPS),
                        () -> assertThat(exceeded.limit()).isEqualTo(limit),
                        () -> assertThat(budget.steps()).isEqualTo(limit));
            }
        }
    }

    @Test
    @DisplayName("sticky exhaustion empties the window and wins every later budget operation")
    void keepsFirstExhaustionSticky() {
        final Budget budget = Budget.builder()
                .limits(BudgetLimits.defaults().withMaxSteps(5L))
                .checkInterval(4)
                .build();
        budget.step(5L);
        final BudgetExceededException exceeded = assertThrows(BudgetExceededException.class, budget::step);

        assertAll(
                () -> assertThatThrownBy(budget::step).isSameAs(exceeded),
                () -> assertThatThrownBy(() -> budget.step(0L)).isSameAs(exceeded),
                () -> assertThatThrownBy(() -> budget.step(3L)).isSameAs(exceeded),
                () -> assertThatThrownBy(budget::enter).isSameAs(exceeded),
                () -> assertThatThrownBy(() -> budget.charge(0L)).isSameAs(exceeded),
                () -> assertThatThrownBy(budget::check).isSameAs(exceeded),
                () -> assertThat(budget.tryChargeSteps(0L)).isFalse(),
                () -> assertThat(budget.exhaustion()).isSameAs(exceeded),
                () -> assertThatIllegalStateException()
                        .isThrownBy(budget::exit)
                        .withMessage("exit without matching enter: depth is 0"),
                () -> assertThat(budget.toString()).endsWith("exhausted=STEPS]"));
    }

    @Test
    @DisplayName("bulk steps cross windows without changing exact accounting")
    void chargesBulkStepsAcrossWindows() {
        final Budget budget = Budget.builder()
                .limits(BudgetLimits.defaults().withMaxSteps(100L))
                .checkInterval(4)
                .build();

        budget.step(10L);
        budget.step(0L);
        budget.step(90L);
        final BudgetExceededException exceeded = assertThrows(BudgetExceededException.class, budget::step);

        assertAll(
                () -> assertThat(exceeded.dimension()).isEqualTo(BudgetDimension.STEPS),
                () -> assertThat(budget.steps()).isEqualTo(100L),
                () -> assertThat(budget.remainingSteps()).isZero());
    }

    @Test
    @DisplayName("rejected step, depth and size charges leave counters at their limits")
    void rejectedChargesAreNotApplied() {
        final Budget steps = Budget.create(BudgetLimits.defaults().withMaxSteps(100L));
        steps.step(10L);
        assertThrows(BudgetExceededException.class, () -> steps.step(1_000L));

        final Budget depth = Budget.create(BudgetLimits.defaults().withMaxDepth(2));
        depth.enter();
        depth.enter();
        assertThrows(BudgetExceededException.class, depth::enter);

        final Budget size = Budget.create(BudgetLimits.defaults().withMaxSize(10L));
        size.charge(10L);
        assertThrows(BudgetExceededException.class, () -> size.charge(1L));

        assertAll(
                () -> assertThat(steps.steps()).isEqualTo(10L),
                () -> assertThat(steps.remainingSteps()).isEqualTo(90L),
                () -> assertThat(depth.depth()).isEqualTo(2),
                () -> assertThat(size.size()).isEqualTo(10L));
    }

    @Test
    @DisplayName("negative charges are rejected before sticky exhaustion")
    void validatesNegativeArgumentsFirst() {
        final Budget budget = Budget.create(BudgetLimits.defaults().withMaxSteps(1L));
        budget.exhaust(BudgetDimension.SIZE);

        assertAll(
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> budget.step(-1L))
                        .withMessage("count must not be negative: -1"),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> budget.tryChargeSteps(-1L))
                        .withMessage("steps must not be negative: -1"),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> budget.charge(-1L))
                        .withMessage("units must not be negative: -1"));
    }

    @Test
    @DisplayName("step reservations are all-or-nothing and do not establish exhaustion")
    void reservesStepsWithoutExhausting() {
        final Budget budget = Budget.create(BudgetLimits.defaults().withMaxSteps(10L));

        final boolean first = budget.tryChargeSteps(4L);
        final boolean rejected = budget.tryChargeSteps(7L);
        final boolean second = budget.tryChargeSteps(6L);
        final boolean over = budget.tryChargeSteps(1L);

        assertAll(
                () -> assertThat(first).isTrue(),
                () -> assertThat(rejected).isFalse(),
                () -> assertThat(second).isTrue(),
                () -> assertThat(over).isFalse(),
                () -> assertThat(budget.steps()).isEqualTo(10L),
                () -> assertThat(budget.exhaustion()).isNull(),
                () -> assertThatThrownBy(budget::step)
                        .isInstanceOf(BudgetExceededException.class));
    }

    @Test
    @DisplayName("step reservations poll neither cancellation nor the post-start clock")
    void reservationsSkipPeriodicChecks() {
        final Cancellation explodingCancellation = new ExplodingCancellation();
        final StartOnlyClock clock = new StartOnlyClock();
        final Budget budget = Budget.builder()
                .limits(BudgetLimits.defaults().withMaxSteps(10L).withTimeout(Duration.ofNanos(1L)))
                .cancellation(explodingCancellation)
                .clock(clock)
                .build();

        assertAll(
                () -> assertThat(budget.tryChargeSteps(4L)).isTrue(),
                () -> assertThat(budget.steps()).isEqualTo(4L),
                () -> assertThat(clock.calls()).isEqualTo(1));
    }

    @Test
    @DisplayName("explicit exhaustion records the first dimension and its configured unit")
    void firstExplicitExhaustionWins() {
        final Budget budget = Budget.builder()
                .limits(new BudgetLimits(50L, 7, 80L, Duration.ofSeconds(2L)))
                .checkInterval(4)
                .build();
        budget.step();

        final BudgetExceededException first = budget.exhaust(BudgetDimension.DEPTH);
        final BudgetExceededException second = budget.exhaust(BudgetDimension.STEPS);

        assertAll(
                () -> assertThat(first).isSameAs(second),
                () -> assertThat(first.dimension()).isEqualTo(BudgetDimension.DEPTH),
                () -> assertThat(first.limit()).isEqualTo(7L),
                () -> assertThatThrownBy(budget::step).isSameAs(first),
                () -> assertThat(Budget.create(BudgetLimits.defaults().withMaxSteps(11L))
                        .exhaust(BudgetDimension.STEPS).limit()).isEqualTo(11L),
                () -> assertThat(Budget.create(BudgetLimits.defaults().withMaxSize(12L))
                        .exhaust(BudgetDimension.SIZE).limit()).isEqualTo(12L),
                () -> assertThat(Budget.create(BudgetLimits.defaults().withTimeout(Duration.ofSeconds(2L)))
                        .exhaust(BudgetDimension.TIME).limit()).isEqualTo(2_000L));
    }

    @Test
    @DisplayName("time exhaustion without a timeout uses the no-limit sentinel")
    void exhaustsUnconfiguredTimeWithSentinel() {
        final BudgetExceededException exceeded = Budget.defaults().exhaust(BudgetDimension.TIME);

        assertAll(
                () -> assertThat(exceeded.limit()).isEqualTo(Long.MAX_VALUE),
                () -> assertThat(exceeded)
                        .hasMessage("time limit of 9223372036854775807 ms exceeded"));
    }

    @Test
    @DisplayName("depth allows the configured levels and exit remains usable after exhaustion")
    void metersNestingDepth() {
        final Budget budget = Budget.create(BudgetLimits.defaults().withMaxDepth(2));
        budget.enter();
        budget.enter();
        final BudgetExceededException exceeded = assertThrows(BudgetExceededException.class, budget::enter);
        budget.exit();
        budget.exit();

        assertAll(
                () -> assertThat(exceeded).hasMessage("nesting depth limit of 2 exceeded"),
                () -> assertThat(budget.depth()).isZero(),
                () -> assertThatIllegalStateException()
                        .isThrownBy(budget::exit)
                        .withMessage("exit without matching enter: depth is 0"));
    }

    @Test
    @DisplayName("size accounting reaches long maximum without overflow")
    void metersSizeWithoutOverflow() {
        final Budget ordinary = Budget.create(BudgetLimits.defaults().withMaxSize(10L));
        ordinary.charge(4L);
        ordinary.charge(6L);
        final BudgetExceededException ordinaryExceeded =
                assertThrows(BudgetExceededException.class, () -> ordinary.charge(1L));

        final Budget maximum = Budget.create(BudgetLimits.defaults().withMaxSize(Long.MAX_VALUE));
        maximum.charge(Long.MAX_VALUE);
        final BudgetExceededException maximumExceeded =
                assertThrows(BudgetExceededException.class, () -> maximum.charge(1L));

        assertAll(
                () -> assertThat(ordinaryExceeded).hasMessage("size limit of 10 units exceeded"),
                () -> assertThat(ordinary.size()).isEqualTo(10L),
                () -> assertThat(maximum.size()).isEqualTo(Long.MAX_VALUE),
                () -> assertThat(maximumExceeded.limit()).isEqualTo(Long.MAX_VALUE));
    }

    @Test
    @DisplayName("a label appears in exhaustion messages and budget text")
    void preservesLabel() {
        final Budget budget = Budget.builder()
                .limits(BudgetLimits.defaults().withMaxSteps(5L))
                .label("include")
                .build();
        budget.step(5L);
        final BudgetExceededException exceeded = assertThrows(BudgetExceededException.class, budget::step);

        assertAll(
                () -> assertThat(exceeded).hasMessage("step limit of 5 exceeded in include"),
                () -> assertThat(budget.label()).isEqualTo("include"),
                () -> assertThat(budget.toString()).contains("label=include"));
    }

    @Test
    @DisplayName("cancellation is checked first and then at the configured cadence without becoming sticky")
    void checksCancellationAtCadence() {
        final MutableCancellation cancelledAtStart = new MutableCancellation();
        cancelledAtStart.cancel();
        final Budget first = Budget.builder()
                .cancellation(cancelledAtStart)
                .checkInterval(4)
                .build();
        final CancelledException initial = assertThrows(CancelledException.class, first::step);
        cancelledAtStart.reset();
        first.step();

        final MutableCancellation later = new MutableCancellation();
        final Budget periodic = Budget.builder()
                .cancellation(later)
                .checkInterval(4)
                .build();
        periodic.step();
        later.cancel();
        periodic.step();
        periodic.step();
        periodic.step();
        final CancelledException delayed = assertThrows(CancelledException.class, periodic::step);
        later.reset();
        periodic.step();

        assertAll(
                () -> assertThat(initial).isSameAs(CancelledException.shared()),
                () -> assertThat(first.steps()).isEqualTo(1L),
                () -> assertThat(first.exhaustion()).isNull(),
                () -> assertThat(delayed).isSameAs(CancelledException.shared()),
                () -> assertThat(periodic.steps()).isEqualTo(5L),
                () -> assertThat(periodic.exhaustion()).isNull());
    }

    @Test
    @DisplayName("a zero step on an empty window performs cancellation checks without charging")
    void zeroStepChecksWhenWindowIsEmpty() {
        final MutableCancellation cancellation = new MutableCancellation();
        cancellation.cancel();
        final Budget budget = Budget.builder()
                .cancellation(cancellation)
                .checkInterval(4)
                .build();

        final CancelledException cancelled =
                assertThrows(CancelledException.class, () -> budget.step(0L));
        final long stepsAtCancellation = budget.steps();
        cancellation.reset();
        budget.step(0L);

        assertAll(
                () -> assertThat(cancelled).isSameAs(CancelledException.shared()),
                () -> assertThat(stepsAtCancellation).isZero(),
                () -> assertThat(budget.steps()).isZero(),
                () -> assertThat(budget.exhaustion()).isNull());
    }

    @Test
    @DisplayName("zero and exact-window bulk steps open a full next unchecked window")
    void bulkStepsMayPrecedeFourSingleStepsAfterACheck() {
        final MutableCancellation zeroCancellation = new MutableCancellation();
        final Budget zeroStep = Budget.builder()
                .cancellation(zeroCancellation)
                .checkInterval(4)
                .build();
        zeroStep.step(0L);
        zeroCancellation.cancel();
        zeroStep.step();
        zeroStep.step();
        zeroStep.step();
        zeroStep.step();
        final CancelledException zeroFailure = assertThrows(CancelledException.class, zeroStep::step);

        final MutableCancellation exactWindowCancellation = new MutableCancellation();
        final Budget exactWindow = Budget.builder()
                .cancellation(exactWindowCancellation)
                .checkInterval(4)
                .build();
        exactWindow.step();
        exactWindow.step(3L);
        exactWindowCancellation.cancel();
        exactWindow.step();
        exactWindow.step();
        exactWindow.step();
        exactWindow.step();
        final CancelledException exactWindowFailure = assertThrows(CancelledException.class, exactWindow::step);

        assertAll(
                () -> assertThat(zeroFailure).isSameAs(CancelledException.shared()),
                () -> assertThat(zeroStep.steps()).isEqualTo(4L),
                () -> assertThat(exactWindowFailure).isSameAs(CancelledException.shared()),
                () -> assertThat(exactWindow.steps()).isEqualTo(8L));
    }

    @Test
    @DisplayName("a custom cancellation reason propagates through the budget unchanged")
    void preservesCustomCancellationReason() {
        final TestCancelled reason = new TestCancelled("superseded");
        final Cancellation cancellation = new ReasonCancellation(reason);
        final Budget budget = Budget.create(BudgetLimits.defaults(), cancellation);

        assertThatThrownBy(budget::step).isSameAs(reason);
    }

    @Test
    @DisplayName("clock checks equal the ceiling of steps divided by the interval")
    void checksClockAtDocumentedCadence() {
        final MutableClock intervalFourClock = new MutableClock(0L);
        final Budget intervalFour = Budget.builder()
                .limits(BudgetLimits.defaults().withTimeout(Duration.ofDays(1L)))
                .clock(intervalFourClock)
                .checkInterval(4)
                .build();
        for (int step = 0; step < 10; step++) {
            intervalFour.step();
        }

        final MutableClock intervalOneClock = new MutableClock(0L);
        final Budget intervalOne = Budget.builder()
                .limits(BudgetLimits.defaults().withTimeout(Duration.ofDays(1L)))
                .clock(intervalOneClock)
                .checkInterval(1)
                .build();
        for (int step = 0; step < 10; step++) {
            intervalOne.step();
        }

        assertAll(
                () -> assertThat(intervalFourClock.calls()).isEqualTo(4),
                () -> assertThat(intervalOneClock.calls()).isEqualTo(11));
    }

    @Test
    @DisplayName("deadline remaining time reaches zero before the next slow-path step exhausts time")
    void enforcesDeadlineAtSlowPath() {
        final MutableClock clock = new MutableClock(0L);
        final Budget budget = Budget.builder()
                .limits(BudgetLimits.defaults().withTimeout(Duration.ofMillis(5L)))
                .clock(clock)
                .checkInterval(4)
                .build();
        budget.step();
        final long atStart = budget.remainingNanos();
        clock.set(4_000_000L);
        final long nearDeadline = budget.remainingNanos();
        clock.set(5_000_000L);
        final long expired = budget.remainingNanos();
        budget.step();
        budget.step();
        budget.step();
        final BudgetExceededException exceeded = assertThrows(BudgetExceededException.class, budget::step);

        assertAll(
                () -> assertThat(atStart).isEqualTo(5_000_000L),
                () -> assertThat(nearDeadline).isEqualTo(1_000_000L),
                () -> assertThat(expired).isZero(),
                () -> assertThat(exceeded.dimension()).isEqualTo(BudgetDimension.TIME),
                () -> assertThat(exceeded).hasMessage("time limit of 5 ms exceeded"),
                () -> assertThatThrownBy(budget::check).isSameAs(exceeded));
    }

    @Test
    @DisplayName("time exhaustion from an explicit check empties an open step window")
    void timeExhaustionEmptiesOpenWindow() {
        final MutableClock clock = new MutableClock(0L);
        final Budget budget = Budget.builder()
                .limits(BudgetLimits.defaults().withTimeout(Duration.ofNanos(5L)))
                .clock(clock)
                .checkInterval(4)
                .build();
        budget.step();
        clock.set(5L);

        final BudgetExceededException exceeded = assertThrows(BudgetExceededException.class, budget::check);

        assertAll(
                () -> assertThat(exceeded.dimension()).isEqualTo(BudgetDimension.TIME),
                () -> assertThat(budget.steps()).isEqualTo(1L),
                () -> assertThat(budget.remainingSteps())
                        .isEqualTo(BudgetLimits.DEFAULT_MAX_STEPS - 1L),
                () -> assertThatThrownBy(() -> budget.step(0L)).isSameAs(exceeded),
                () -> assertThatThrownBy(budget::step).isSameAs(exceeded));
    }

    @Test
    @DisplayName("an explicit check sees expiry immediately and a backward clock preserves the full timeout")
    void explicitDeadlineCheckAndBackwardClock() {
        final MutableClock expiredClock = new MutableClock(0L);
        final Budget expired = Budget.builder()
                .limits(BudgetLimits.defaults().withTimeout(Duration.ofMillis(5L)))
                .clock(expiredClock)
                .build();
        expiredClock.set(5_000_000L);

        final MutableClock backwardClock = new MutableClock(0L);
        final Budget backward = Budget.builder()
                .limits(BudgetLimits.defaults().withTimeout(Duration.ofMillis(5L)))
                .clock(backwardClock)
                .build();
        backwardClock.set(-10L);

        assertAll(
                () -> assertThatThrownBy(expired::check)
                        .isInstanceOf(BudgetExceededException.class)
                        .hasMessage("time limit of 5 ms exceeded"),
                () -> assertThat(backward.remainingNanos()).isEqualTo(5_000_000L),
                () -> assertDoesNotThrow(backward::check));
    }

    @Test
    @DisplayName("budgets without timeouts never read their configured clock")
    void noTimeoutNeverReadsClock() {
        final LongSupplier explodingClock = () -> {
            throw new AssertionError("clock must not be called");
        };
        final Budget budget = Budget.builder().clock(explodingClock).build();

        budget.step();
        budget.check();

        assertAll(
                () -> assertThat(budget.remainingNanos()).isEqualTo(Long.MAX_VALUE),
                () -> assertThat(budget.toString()).contains("timeout=none"));
    }

    @Test
    @DisplayName("very large timeouts saturate nanoseconds and milliseconds without conversion overflow")
    void saturatesVeryLargeTimeout() {
        final MutableClock clock = new MutableClock(0L);
        final Budget budget = Budget.builder()
                .limits(BudgetLimits.defaults().withTimeout(Duration.ofSeconds(Long.MAX_VALUE)))
                .clock(clock)
                .build();

        final BudgetExceededException exceeded = budget.exhaust(BudgetDimension.TIME);

        assertAll(
                () -> assertThat(budget.remainingNanos()).isEqualTo(Long.MAX_VALUE),
                () -> assertThat(exceeded.limit()).isEqualTo(Long.MAX_VALUE));
    }

    @Test
    @DisplayName("elapsed-time subtraction detects expiry across nano-clock wraparound")
    void handlesClockWraparound() {
        final MutableClock clock = new MutableClock(Long.MAX_VALUE - 10L);
        final Budget budget = Budget.builder()
                .limits(BudgetLimits.defaults().withTimeout(Duration.ofNanos(100L)))
                .clock(clock)
                .build();
        clock.advance(110L);

        assertThatThrownBy(budget::check)
                .isInstanceOf(BudgetExceededException.class)
                .hasMessage("time limit of 0 ms exceeded");
    }

    @Test
    @DisplayName("long-maximum step accounting reaches the limit without overflow")
    void handlesLongMaximumStepLimit() {
        final Budget budget = Budget.create(BudgetLimits.defaults().withMaxSteps(Long.MAX_VALUE));

        budget.step(Long.MAX_VALUE);
        final BudgetExceededException exceeded = assertThrows(BudgetExceededException.class, budget::step);

        assertAll(
                () -> assertThat(budget.steps()).isEqualTo(Long.MAX_VALUE),
                () -> assertThat(budget.remainingSteps()).isZero(),
                () -> assertThat(exceeded.limit()).isEqualTo(Long.MAX_VALUE));
    }

    @Test
    @DisplayName("check interval one checks every step and the maximum interval caps grants by remaining steps")
    void supportsCheckIntervalBounds() {
        final MutableCancellation everyStepCancellation = new MutableCancellation();
        final Budget everyStep = Budget.builder()
                .cancellation(everyStepCancellation)
                .checkInterval(1)
                .build();
        everyStep.step();
        everyStepCancellation.cancel();
        final CancelledException cancelled = assertThrows(CancelledException.class, everyStep::step);

        final Budget maximum = Budget.builder()
                .limits(BudgetLimits.defaults().withMaxSteps(3L))
                .checkInterval(Budget.MAX_CHECK_INTERVAL)
                .build();
        maximum.step();
        maximum.step();
        maximum.step();
        final BudgetExceededException exceeded = assertThrows(BudgetExceededException.class, maximum::step);

        assertAll(
                () -> assertThat(cancelled).isSameAs(CancelledException.shared()),
                () -> assertThat(maximum.steps()).isEqualTo(3L),
                () -> assertThat(exceeded.limit()).isEqualTo(3L));
    }

    @Test
    @DisplayName("builder and factories reject nulls and out-of-range intervals immediately")
    void validatesBuilderAndFactories() {
        final Budget.Builder builder = Budget.builder();

        assertAll(
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> builder.limits(null))
                        .withMessage("limits"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> builder.cancellation(null))
                        .withMessage("cancellation"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> builder.clock(null))
                        .withMessage("nanoTime"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> Budget.create(null))
                        .withMessage("limits"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> Budget.create(BudgetLimits.defaults(), null))
                        .withMessage("cancellation"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> Budget.defaults().exhaust(null))
                        .withMessage("dimension"),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> builder.checkInterval(0))
                        .withMessage("checkInterval must be in [1, 1048576]: 0"),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> builder.checkInterval(1_048_577))
                        .withMessage("checkInterval must be in [1, 1048576]: 1048577"),
                () -> assertThat(builder.checkInterval(1)).isSameAs(builder),
                () -> assertThat(builder.checkInterval(Budget.MAX_CHECK_INTERVAL)).isSameAs(builder));
    }

    @Test
    @DisplayName("repeated builds create independent counters and deadlines")
    void builderCreatesIndependentBudgets() {
        final MutableClock clock = new MutableClock(10L);
        final Budget.Builder builder = Budget.builder()
                .limits(BudgetLimits.defaults().withTimeout(Duration.ofNanos(100L)))
                .clock(clock);
        final Budget first = builder.build();
        clock.set(20L);
        final Budget second = builder.build();
        first.step();

        assertAll(
                () -> assertThat(first).isNotSameAs(second),
                () -> assertThat(first.steps()).isEqualTo(1L),
                () -> assertThat(second.steps()).isZero(),
                () -> assertThat(first.remainingNanos()).isEqualTo(90L),
                () -> assertThat(second.remainingNanos()).isEqualTo(100L));
    }

    @Test
    @DisplayName("step-limit rejection precedes cancellation and deadline checks")
    void stepLimitHasSlowPathPrecedence() {
        final MutableCancellation cancellation = new MutableCancellation();
        cancellation.cancel();
        final MutableClock clock = new MutableClock(0L);
        final Budget budget = Budget.builder()
                .limits(BudgetLimits.defaults().withMaxSteps(5L).withTimeout(Duration.ofNanos(1L)))
                .cancellation(cancellation)
                .clock(clock)
                .build();
        clock.set(2L);

        final BudgetExceededException exceeded =
                assertThrows(BudgetExceededException.class, () -> budget.step(6L));

        assertThat(exceeded.dimension()).isEqualTo(BudgetDimension.STEPS);
    }

    @Test
    @DisplayName("cancellation precedes an expired deadline without recording exhaustion")
    void cancellationPrecedesExpiredDeadline() {
        final MutableCancellation cancellation = new MutableCancellation();
        cancellation.cancel();
        final MutableClock clock = new MutableClock(0L);
        final Budget budget = Budget.builder()
                .limits(BudgetLimits.defaults().withTimeout(Duration.ofNanos(1L)))
                .cancellation(cancellation)
                .clock(clock)
                .build();
        clock.set(1L);

        final CancelledException cancelled = assertThrows(CancelledException.class, budget::check);

        assertAll(
                () -> assertThat(cancelled).isSameAs(CancelledException.shared()),
                () -> assertThat(budget.exhaustion()).isNull());
    }

    @Test
    @DisplayName("compiled snippet scenarios produce their literal documented results")
    // Sticky exhaustion is deliberately compared by identity in the documented scenario.
    @SuppressWarnings("ReferenceEquality")
    void snippetScenariosMatchDocumentation() {
        final Budget loop = Budget.create(BudgetLimits.defaults().withMaxSteps(1_000L));
        int iterations = 0;
        String loopResult = "";
        try {
            while (true) {
                loop.step();
                iterations++;
            }
        } catch (final BudgetExceededException exceeded) {
            loopResult = iterations + ": " + exceeded.getMessage();
        }

        final Budget nesting = Budget.create(BudgetLimits.defaults().withMaxDepth(3));
        int entered = 0;
        String nestingResult = "";
        try {
            for (int level = 0; level < 5; level++) {
                nesting.enter();
                entered++;
            }
        } catch (final BudgetExceededException exceeded) {
            nestingResult = exceeded.getMessage();
        } finally {
            for (int index = 0; index < entered; index++) {
                nesting.exit();
            }
        }

        final Budget pool = Budget.create(BudgetLimits.defaults().withMaxSteps(10_000L));
        final boolean firstReservation = pool.tryChargeSteps(4_096L);
        final boolean secondReservation = pool.tryChargeSteps(8_192L);
        final BudgetExceededException shared = pool.exhaust(BudgetDimension.STEPS);
        final BudgetExceededException observed = assertThrows(BudgetExceededException.class, pool::check);

        final CancellationSource server = CancellationSource.create();
        final List<String> events = new ArrayList<>();
        try (CancellationSource request = CancellationSource.linkedTo(server.token())) {
            request.onCancel(() -> events.add("request cancelled"));
            server.cancel();
            events.add(String.valueOf(request.isCancelled()));
        }

        final CancellationSource user = CancellationSource.create();
        final CancellationSource shutdown = CancellationSource.create();
        final Cancellation token = Cancellation.anyOf(user.token(), shutdown.token());
        int processed = 0;
        try {
            for (int item = 0; item < 10; item++) {
                token.checkCancelled();
                processed++;
                if (processed == 4) {
                    user.cancel();
                }
            }
        } catch (final CancelledException ignored) {
            // The boundary keeps the number of completed items.
        }

        final String completedLoopResult = loopResult;
        final String completedNestingResult = nestingResult;
        final boolean sameExhaustion = observed == shared;
        final int completedItems = processed;
        assertAll(
                () -> assertThat(completedLoopResult).isEqualTo("1000: step limit of 1000 exceeded"),
                () -> assertThat(completedNestingResult).isEqualTo("nesting depth limit of 3 exceeded"),
                () -> assertThat(new boolean[]{firstReservation, secondReservation, sameExhaustion})
                        .containsExactly(true, false, true),
                () -> assertThat(events).containsExactly("request cancelled", "true"),
                () -> assertThat(completedItems).isEqualTo(4));
    }

    @Test
    @DisplayName("the single-step hot path fits the ordinary HotSpot inlining threshold")
    void stepHotPathFitsInliningLimit() throws IOException {
        final byte[] bytes;
        try (InputStream stream = Objects.requireNonNull(
                Budget.class.getResourceAsStream("Budget.class"), "Budget.class")) {
            bytes = stream.readAllBytes();
        }
        final ClassModel model = ClassFile.of().parse(bytes);
        final MethodModel step = model.methods().stream()
                .filter(method -> method.methodName().equalsString("step")
                        && method.methodType().equalsString("()V"))
                .findFirst()
                .orElseThrow();
        final CodeAttribute code = step.findAttribute(Attributes.code()).orElseThrow();

        assertThat(code.codeLength()).isLessThanOrEqualTo(35);
    }

    /**
     * Supplies a manually controlled clock and records every read.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class MutableClock implements LongSupplier {

        /**
         * Current synthetic nanosecond value.
         */
        private long value;

        /**
         * Number of supplier reads.
         */
        private int calls;

        /**
         * Creates a clock at a chosen value.
         *
         * @param value the initial synthetic nanosecond value
         */
        private MutableClock(final long value) {
            this.value = value;
        }

        /**
         * Returns the current value and counts the read.
         *
         * @return the current synthetic nanosecond value
         */
        @Override
        public long getAsLong() {
            this.calls++;
            return this.value;
        }

        /**
         * Replaces the synthetic reading.
         *
         * @param value the next clock value
         */
        private void set(final long value) {
            this.value = value;
        }

        /**
         * Advances with ordinary two's-complement wraparound.
         *
         * @param amount the signed increment
         */
        private void advance(final long amount) {
            this.value += amount;
        }

        /**
         * Returns the number of reads.
         *
         * @return the read count
         */
        private int calls() {
            return this.calls;
        }
    }

    /**
     * Allows the construction-time clock read and rejects every later read.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class StartOnlyClock implements LongSupplier {

        /**
         * Number of attempted clock reads.
         */
        private int calls;

        /**
         * Creates an unused start-only clock.
         */
        private StartOnlyClock() {
        }

        /**
         * Returns zero once and fails if periodic work reads the clock.
         *
         * @return zero on the first call
         * @throws AssertionError after the construction-time call
         */
        @Override
        public long getAsLong() {
            this.calls++;
            if (this.calls != 1) {
                throw new AssertionError("clock must not be polled");
            }
            return 0L;
        }

        /**
         * Returns the number of reads.
         *
         * @return the read count
         */
        private int calls() {
            return this.calls;
        }
    }

    /**
     * Supplies a resettable thread-safe cancellation token.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class MutableCancellation implements Cancellation {

        /**
         * Current polling state.
         */
        @NotNull
        private final AtomicBoolean cancelled = new AtomicBoolean();

        /**
         * Creates an initially live token.
         */
        private MutableCancellation() {
        }

        /**
         * Reports the current state.
         *
         * @return the current flag
         */
        @Override
        public boolean isCancelled() {
            return this.cancelled.get();
        }

        /**
         * Requests cancellation.
         */
        private void cancel() {
            this.cancelled.set(true);
        }

        /**
         * Clears the polling request.
         */
        private void reset() {
            this.cancelled.set(false);
        }
    }

    /**
     * Fails if a reservation accidentally polls cancellation.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class ExplodingCancellation implements Cancellation {

        /**
         * Creates an assertion-only token.
         */
        private ExplodingCancellation() {
        }

        /**
         * Fails because reservations must not poll.
         *
         * @return no value because the method always fails
         * @throws AssertionError always
         */
        @Override
        public boolean isCancelled() {
            throw new AssertionError("cancellation must not be polled");
        }

        /**
         * Fails because reservations must not check.
         *
         * @throws AssertionError always
         */
        @Override
        public void checkCancelled() {
            throw new AssertionError("cancellation must not be checked");
        }
    }

    /**
     * Always throws one preallocated cancellation reason from the check operation.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class ReasonCancellation implements Cancellation {

        /**
         * Exact reason expected from budget polling.
         */
        @NotNull
        private final TestCancelled reason;

        /**
         * Creates a reason-carrying token.
         *
         * @param reason the exception to propagate
         */
        private ReasonCancellation(@NotNull final TestCancelled reason) {
            this.reason = reason;
        }

        /**
         * Reports cancellation.
         *
         * @return always {@code true}
         */
        @Override
        public boolean isCancelled() {
            return true;
        }

        /**
         * Throws the configured reason.
         *
         * @throws TestCancelled always
         */
        @Override
        public void checkCancelled() {
            throw this.reason;
        }
    }

    /**
     * Exposes a stackless reason subtype for propagation tests.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class TestCancelled extends CancelledException {

        /**
         * Serialization version for the test subtype.
         */
        @Serial
        private static final long serialVersionUID = 1L;

        /**
         * Creates a stackless reason.
         *
         * @param message the reason text
         */
        private TestCancelled(@NotNull final String message) {
            super(message, false);
        }
    }
}
