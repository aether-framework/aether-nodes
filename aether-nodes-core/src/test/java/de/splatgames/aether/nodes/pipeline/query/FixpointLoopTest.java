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

import de.splatgames.aether.nodes.control.Cancellation;
import de.splatgames.aether.nodes.pipeline.query.engine.FixpointLoop;
import de.splatgames.aether.nodes.pipeline.query.engine.ProvisionalHold;
import de.splatgames.aether.nodes.pipeline.query.engine.ScheduleHook;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalStateException;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies fixpoint-loop iteration state, secondary protocol and nested-loop transfer.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class FixpointLoopTest {

    @Test
    @DisplayName("advance publishes the next assumption with its incremented iteration")
    void advancesAssumptionAndIteration() {
        final Fixture fixture = fixture();

        fixture.lowLoop().advance(7);

        assertAll(
                () -> assertThat(fixture.lowLoop().assumption()).isEqualTo(7),
                () -> assertThat(fixture.lowLoop().iteration()).isOne(),
                () -> assertThat(fixture.lowLoop().toString())
                        .isEqualTo("FixpointLoop[head=low, iteration=1, held=0]"));
    }

    @Test
    @DisplayName("find follows a three-loop merge chain to the lowest owner")
    void findsRootAcrossMergeChain() {
        final Fixture fixture = fixture();
        final QueryEvaluator evaluator = QueryEvaluator.create();

        fixture.highLoop().mergeInto(fixture.middleLoop(), evaluator::transferHold);
        fixture.middleLoop().mergeInto(fixture.lowLoop(), evaluator::transferHold);

        assertAll(
                () -> assertThat(fixture.highLoop().find()).isSameAs(fixture.lowLoop()),
                () -> assertThat(fixture.middleLoop().find()).isSameAs(fixture.lowLoop()),
                () -> assertThat(fixture.lowLoop().find()).isSameAs(fixture.lowLoop()),
                () -> assertThat(fixture.highLoop().merged()).isTrue(),
                () -> assertThat(fixture.lowLoop().merged()).isFalse());
    }

    @Test
    @DisplayName("held slot registration is identity-idempotent and insertion ordered")
    void holdsSlotsOnceInOrder() {
        final Fixture fixture = fixture();
        final Slot first = new Slot(fixture.low().definition, 10);
        final Slot second = new Slot(fixture.low().definition, 11);

        fixture.lowLoop().hold(first);
        fixture.lowLoop().hold(second);
        fixture.lowLoop().hold(first);

        assertAll(
                () -> assertThat(fixture.lowLoop().heldSlots()).containsExactly(first, second),
                () -> assertThat(fixture.lowLoop().heldSlots()).isUnmodifiable());
    }

    @Test
    @DisplayName("secondary entry reuses current assumptions and seeds later iterations")
    void secondaryProtocolCarriesSeeds() {
        final Fixture fixture = fixture();
        final QueryCycle cycle = cycle(fixture.middle());

        assertThat(fixture.lowLoop().tryEnterSecondary(fixture.middle().slot)).isNull();
        final boolean created = fixture.lowLoop().enterSecondary(fixture.middle(), cycle, 3);
        final boolean raced = fixture.lowLoop().enterSecondary(fixture.middle(), cycle, 99);
        fixture.lowLoop().recordComputed(fixture.middle().slot, 4);
        final FixpointLoop.Secondary secondary = fixture.lowLoop().secondaries().getFirst();
        final FixpointLoop.SecondaryState first = fixture.lowLoop().secondaryState(secondary);

        fixture.lowLoop().seedSecondary(secondary, 0, 5);
        fixture.lowLoop().advance(8);
        final Object seeded = fixture.lowLoop().tryEnterSecondary(fixture.middle().slot);
        final FixpointLoop.SecondaryState second = fixture.lowLoop().secondaryState(secondary);

        assertAll(
                () -> assertThat(created).isTrue(),
                () -> assertThat(raced).isFalse(),
                () -> assertThat(first.assumed()).isEqualTo(3),
                () -> assertThat(first.computed()).isEqualTo(4),
                () -> assertThat(seeded).isEqualTo(5),
                () -> assertThat(second.assumedAt()).isOne(),
                () -> assertThat(second.computed()).isNull());
    }

    @Test
    @DisplayName("secondary operations reject absent entries")
    void rejectsAbsentSecondaryOperations() {
        final Fixture fixture = fixture();
        final Slot absent = new Slot(fixture.low().definition, 99);

        assertAll(
                () -> assertThatIllegalStateException()
                        .isThrownBy(() -> fixture.lowLoop().recordComputed(absent, 1))
                        .withMessage("a computed secondary fixpoint head has no entry"),
                () -> assertThatIllegalStateException()
                        .isThrownBy(() -> fixture.lowLoop().secondaryAssumption(absent))
                        .withMessage("a secondary fixpoint head has no entry"));
    }

    @Test
    @DisplayName("merge transfers current and stale holds to the lower owner")
    void mergeTransfersProvisionalClaims() {
        final Fixture fixture = fixture();
        final QueryEvaluator evaluator = QueryEvaluator.create();
        final Memo currentMemo = new Memo(1, Memo.EMPTY_DEPS, null, null);
        final Memo staleMemo = new Memo(2, Memo.EMPTY_DEPS, null, null);
        final Slot currentSlot = new Slot(fixture.high().definition, 10);
        final Slot staleSlot = new Slot(fixture.high().definition, 11);
        final Running currentRunning = new Running(
                fixture.high().task,
                fixture.high(),
                new ProvisionalHold(fixture.highLoop(), 0, currentMemo, null, 0L));
        final Running staleRunning = new Running(
                fixture.high().task,
                fixture.high(),
                new ProvisionalHold(fixture.highLoop(), FixpointLoop.STALE, staleMemo, null, 0L));
        currentSlot.state(currentRunning);
        staleSlot.state(staleRunning);
        fixture.highLoop().hold(currentSlot);
        fixture.highLoop().hold(staleSlot);

        fixture.highLoop().mergeInto(fixture.lowLoop(), evaluator::transferHold);

        final Running transferredCurrent = (Running) currentSlot.state();
        final Running transferredStale = (Running) staleSlot.state();
        final ProvisionalHold currentHold = (ProvisionalHold) transferredCurrent.hold();
        final ProvisionalHold staleHold = (ProvisionalHold) transferredStale.hold();
        assertAll(
                () -> assertThat(transferredCurrent.owner()).isSameAs(fixture.low().task),
                () -> assertThat(transferredCurrent.frame()).isSameAs(fixture.low()),
                () -> assertThat(currentHold.loop).isSameAs(fixture.lowLoop()),
                () -> assertThat(currentHold.iteration).isEqualTo(fixture.lowLoop().iteration()),
                () -> assertThat(staleHold.loop).isSameAs(fixture.lowLoop()),
                () -> assertThat(staleHold.iteration).isEqualTo(FixpointLoop.STALE),
                () -> assertThat(fixture.lowLoop().heldSlots()).containsExactly(currentSlot, staleSlot),
                () -> assertThatIllegalStateException()
                        .isThrownBy(() -> fixture.lowLoop().mergeInto(fixture.lowLoop(), evaluator::transferHold))
                        .withMessage("a fixpoint loop cannot merge into itself"));
    }

    @Test
    @DisplayName("merge transfer wakes an outsider and makes it re-park on the replacement hold")
    void mergeTransferPreservesWaiters() throws Exception {
        final int key = 73;
        final CountDownLatch firstParking = new CountDownLatch(1);
        final CountDownLatch secondParking = new CountDownLatch(1);
        final AtomicInteger parkingCount = new AtomicInteger();
        final AtomicReference<Slot> capturedSlot = new AtomicReference<>();
        final QueryEvaluator evaluator = QueryEvaluator.builder()
                .waitPollNanos(TimeUnit.MILLISECONDS.toNanos(10))
                .scheduleHook((point, reachedKey) -> {
                    if (point == ScheduleHook.Point.WAIT_PARKING && reachedKey.equals(key)) {
                        if (parkingCount.incrementAndGet() == 1) {
                            firstParking.countDown();
                        } else {
                            secondParking.countDown();
                        }
                    }
                })
                .build();
        final QueryDef<Integer, Integer> query = QueryDef.of("participant", (context, value) -> {
            capturedSlot.compareAndSet(null, ((ExecutionFrame) context).slot);
            return value;
        });
        assertThat(evaluator.get(query, key)).isEqualTo(key);
        final Slot slot = capturedSlot.get();
        final Memo memo = (Memo) slot.state();
        final Fixture fixture = fixture();
        final Running sourceRunning = new Running(
                fixture.high().task,
                fixture.high(),
                new ProvisionalHold(fixture.highLoop(), 0, memo, null, 0L));
        slot.state(sourceRunning);
        fixture.highLoop().hold(slot);

        try (ExecutorService roots = Executors.newSingleThreadExecutor()) {
            final Future<Integer> waiting = roots.submit(() -> evaluator.get(query, key));
            assertThat(firstParking.await(60, TimeUnit.SECONDS)).isTrue();

            fixture.highLoop().mergeInto(fixture.lowLoop(), evaluator::transferHold);

            assertThat(secondParking.await(60, TimeUnit.SECONDS)).isTrue();
            final Running transferred = (Running) slot.state();
            final ProvisionalHold hold = (ProvisionalHold) transferred.hold();
            slot.state(memo);
            assertAll(
                    () -> assertThat(waiting.get(60, TimeUnit.SECONDS)).isEqualTo(key),
                    () -> assertThat(hold.loop).isSameAs(fixture.lowLoop()),
                    () -> assertThat(parkingCount).hasValueGreaterThanOrEqualTo(2),
                    () -> assertThat(evaluator.waitingTasks()).isZero());
        }
    }

    /**
     * Creates three ordered potential heads and their independent loops.
     *
     * @return the fresh fixture
     */
    @NotNull
    private static Fixture fixture() {
        final QueryTask task = new QueryTask(null, Cancellation.NONE, 0);
        final QueryEvaluator evaluator = QueryEvaluator.create();
        final ExecutionFrame low = frame(evaluator, task, "low", 0);
        final ExecutionFrame middle = frame(evaluator, task, "middle", 1);
        final ExecutionFrame high = frame(evaluator, task, "high", 2);
        return new Fixture(
                low,
                middle,
                high,
                loop(low),
                loop(middle),
                loop(high));
    }

    /**
     * Creates one fixpoint head frame at a global position.
     *
     * @param evaluator the owning evaluator
     * @param task the owning task
     * @param name the definition name
     * @param index the task-local frame index
     * @return the inactive frame
     */
    @NotNull
    private static ExecutionFrame frame(@NotNull final QueryEvaluator evaluator,
                                        @NotNull final QueryTask task,
                                        @NotNull final String name,
                                        final int index) {
        final QueryDef<Integer, Integer> query = QueryDef
                .<Integer, Integer>builder(name, (context, key) -> key)
                .cycleStrategy(CycleStrategy.fixpoint(key -> 0, (assumed, computed) -> computed))
                .build();
        return new ExecutionFrame(evaluator, task, new Slot(query, index), query, index, index);
    }

    /**
     * Creates an independent loop for one potential head.
     *
     * @param owner the owner frame
     * @return the root loop
     */
    @NotNull
    @SuppressWarnings("unchecked") // The helper creates every definition with a matching Integer fixpoint strategy.
    private static FixpointLoop loop(@NotNull final ExecutionFrame owner) {
        return new FixpointLoop(
                owner,
                (CycleStrategy.Fixpoint<Object, Object>) owner.definition.cycleStrategy(),
                cycle(owner),
                0);
    }

    /**
     * Creates a self-cycle report for one frame.
     *
     * @param frame the reported head
     * @return the immutable cycle
     */
    @NotNull
    private static QueryCycle cycle(@NotNull final ExecutionFrame frame) {
        return new QueryCycle(List.of(frame.description()));
    }

    /**
     * Groups ordered frames and loops used by each test.
     *
     * @param low the lowest frame
     * @param middle the middle frame
     * @param high the highest frame
     * @param lowLoop the lowest loop
     * @param middleLoop the middle loop
     * @param highLoop the highest loop
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record Fixture(@NotNull ExecutionFrame low,
                           @NotNull ExecutionFrame middle,
                           @NotNull ExecutionFrame high,
                           @NotNull FixpointLoop lowLoop,
                           @NotNull FixpointLoop middleLoop,
                           @NotNull FixpointLoop highLoop) {
    }
}
