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

package de.splatgames.aether.nodes.pipeline.query.engine.surface;

import de.splatgames.aether.nodes.control.Cancellation;
import de.splatgames.aether.nodes.pipeline.fork.ForkCancellation;
import de.splatgames.aether.nodes.pipeline.fork.LinkedCancellation;
import de.splatgames.aether.nodes.pipeline.fork.TaskGroup;
import de.splatgames.aether.nodes.pipeline.query.CycleStrategy;
import de.splatgames.aether.nodes.pipeline.query.QueryCycle;
import de.splatgames.aether.nodes.pipeline.query.QueryDef;
import de.splatgames.aether.nodes.pipeline.query.QueryFrame;
import de.splatgames.aether.nodes.pipeline.query.engine.Claim;
import de.splatgames.aether.nodes.pipeline.query.engine.ClaimSlot;
import de.splatgames.aether.nodes.pipeline.query.engine.CycleFrame;
import de.splatgames.aether.nodes.pipeline.query.engine.CycleSignal;
import de.splatgames.aether.nodes.pipeline.query.engine.EngineTask;
import de.splatgames.aether.nodes.pipeline.query.engine.FallbackHold;
import de.splatgames.aether.nodes.pipeline.query.engine.FixpointLoop;
import de.splatgames.aether.nodes.pipeline.query.engine.Hold;
import de.splatgames.aether.nodes.pipeline.query.engine.LoopHead;
import de.splatgames.aether.nodes.pipeline.query.engine.ProvisionalHold;
import de.splatgames.aether.nodes.pipeline.query.engine.ScheduleHook;
import de.splatgames.aether.nodes.pipeline.query.engine.WaitGraph;
import de.splatgames.aether.nodes.pipeline.query.engine.YieldSignal;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies that an engine in another package can drive every shared scheduling and recovery type.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class EngineSurfaceTest {

    /**
     * Maximum wait for deterministic test coordination.
     */
    private static final long TIMEOUT_SECONDS = 60L;

    @Test
    @DisplayName("a waiter parks on another task's claim and returns after its release")
    void waiterParksAndReturnsAfterRelease() throws Exception {
        final CountDownLatch parking = new CountDownLatch(1);
        final WaitGraph graph = new WaitGraph(Long.MAX_VALUE, (point, key) -> {
            if (point == ScheduleHook.Point.WAIT_PARKING) {
                parking.countDown();
            }
        });
        final SurfaceTask owner = new SurfaceTask(Cancellation.NONE);
        final SurfaceFrame frame = owner.push("a", 0, 0);
        final SurfaceSlot slot = frame.slot;
        final SurfaceClaim claim = new SurfaceClaim(owner, 0, null);
        slot.set(claim);
        final SurfaceTask waiter = new SurfaceTask(Cancellation.NONE);
        waiter.push("b", 0, 0);

        try (ExecutorService executor = Executors.newVirtualThreadPerTaskExecutor()) {
            final Future<Void> result = executor.submit(() -> {
                graph.await(waiter, slot, claim);
                return null;
            });
            try {
                assertThat(parking.await(TIMEOUT_SECONDS, TimeUnit.SECONDS)).isTrue();
                assertThat(graph.waitingTasks()).isOne();
            } finally {
                slot.set(null);
                graph.released(claim);
            }
            assertThat(result.get(TIMEOUT_SECONDS, TimeUnit.SECONDS)).isNull();
        }
        assertThat(graph.waitingTasks()).isZero();
    }

    @Test
    @DisplayName("a wait edge that closes a cross-task cycle yields with a head-first chain")
    void cycleWaitYieldsHeadFirstChain() throws Exception {
        final CountDownLatch parking = new CountDownLatch(1);
        final AtomicInteger yielding = new AtomicInteger();
        final WaitGraph graph = new WaitGraph(Long.MAX_VALUE, (point, key) -> {
            if (point == ScheduleHook.Point.WAIT_PARKING) {
                parking.countDown();
            } else if (point == ScheduleHook.Point.YIELDING) {
                yielding.incrementAndGet();
            }
        });
        final SurfaceTask taskA = new SurfaceTask(Cancellation.NONE);
        final SurfaceFrame frameA = taskA.push("a", 0, 0);
        final SurfaceClaim claimA = new SurfaceClaim(taskA, 0, null);
        frameA.slot.set(claimA);
        final SurfaceTask taskB = new SurfaceTask(Cancellation.NONE);
        final SurfaceFrame frameB = taskB.push("b", 0, 0);
        final SurfaceClaim claimB = new SurfaceClaim(taskB, 0, null);
        frameB.slot.set(claimB);

        try (ExecutorService executor = Executors.newVirtualThreadPerTaskExecutor()) {
            final Future<Void> waiting = executor.submit(() -> {
                graph.await(taskB, frameA.slot, claimA);
                return null;
            });
            try {
                assertThat(parking.await(TIMEOUT_SECONDS, TimeUnit.SECONDS)).isTrue();
                final Future<YieldSignal> yieldingA = executor.submit(() -> {
                    try {
                        graph.await(taskA, frameB.slot, claimB);
                    } catch (final YieldSignal signal) {
                        return signal;
                    }
                    throw new AssertionError("cycle wait returned without yielding");
                });
                final YieldSignal signal = yieldingA.get(TIMEOUT_SECONDS, TimeUnit.SECONDS);
                assertAll(
                        () -> assertThat(signal.chain).containsExactly(frameB, frameA),
                        () -> assertThat(signal.detector).containsExactly(frameA),
                        () -> assertThat(signal.slot).isSameAs(frameB.slot),
                        () -> assertThat(signal.running).isSameAs(claimB),
                        () -> assertThat(yielding).hasValue(1));
            } finally {
                frameB.slot.set(null);
                graph.released(claimB);
                frameA.slot.set(null);
                graph.released(claimA);
            }
            assertThat(waiting.get(TIMEOUT_SECONDS, TimeUnit.SECONDS)).isNull();
        }
    }

    @Test
    @DisplayName("a join edge leads the cycle search into a fresh child")
    void joinEdgeLeadsSearchIntoChild() throws Exception {
        final WaitGraph graph = new WaitGraph(Long.MAX_VALUE, null);
        final SurfaceTask parent = new SurfaceTask(Cancellation.NONE);
        final SurfaceFrame parentFrame = parent.push("p", 0, 0);
        final SurfaceClaim parentClaim = new SurfaceClaim(parent, 0, null);
        parentFrame.slot.set(parentClaim);
        final SurfaceTask child = new SurfaceTask(Cancellation.NONE);
        final SurfaceFrame childFrame = child.push("c", 0, 0);
        graph.beginJoin(parent, new SurfaceTask[]{child});

        try (ExecutorService executor = Executors.newVirtualThreadPerTaskExecutor()) {
            final Future<YieldSignal> yielding = executor.submit(() -> {
                try {
                    graph.await(child, parentFrame.slot, parentClaim);
                } catch (final YieldSignal signal) {
                    return signal;
                }
                throw new AssertionError("join cycle wait returned without yielding");
            });
            try {
                final YieldSignal signal = yielding.get(TIMEOUT_SECONDS, TimeUnit.SECONDS);
                assertThat(signal.chain).containsExactly(parentFrame, childFrame);
            } finally {
                graph.endJoin(parent);
                parentFrame.slot.set(null);
                graph.released(parentClaim);
            }
        }
        try (ExecutorService executor = Executors.newVirtualThreadPerTaskExecutor()) {
            final Future<Void> releasedWait = executor.submit(() -> {
                graph.await(child, parentFrame.slot, parentClaim);
                return null;
            });
            assertThat(releasedWait.get(TIMEOUT_SECONDS, TimeUnit.SECONDS)).isNull();
        }
    }

    @Test
    @DisplayName("a claim without a stack entry is never reported as a cycle head")
    void framelessClaimNeverHeadsCycle() throws Exception {
        final CountDownLatch firstParking = new CountDownLatch(1);
        final CountDownLatch bothParking = new CountDownLatch(2);
        final AtomicInteger parkingCalls = new AtomicInteger();
        final AtomicInteger yielding = new AtomicInteger();
        final WaitGraph graph = new WaitGraph(Long.MAX_VALUE, (point, key) -> {
            if (point == ScheduleHook.Point.WAIT_PARKING) {
                parkingCalls.incrementAndGet();
                firstParking.countDown();
                bothParking.countDown();
            } else if (point == ScheduleHook.Point.YIELDING) {
                yielding.incrementAndGet();
            }
        });
        final SurfaceTask taskA = new SurfaceTask(Cancellation.NONE);
        final SurfaceFrame frameA = taskA.push("a", 0, 0);
        final SurfaceClaim claimA = new SurfaceClaim(taskA, 0, null);
        frameA.slot.set(claimA);
        final SurfaceTask taskB = new SurfaceTask(Cancellation.NONE);
        taskB.push("b", 0, 0);
        final SurfaceSlot loaderSlot = new SurfaceSlot("loader");
        final SurfaceClaim loaderClaim = new SurfaceClaim(taskB, -1, null);
        loaderSlot.set(loaderClaim);

        try (ExecutorService executor = Executors.newVirtualThreadPerTaskExecutor()) {
            final Future<Void> waitingB = executor.submit(() -> {
                graph.await(taskB, frameA.slot, claimA);
                return null;
            });
            Future<Void> waitingA = null;
            try {
                assertThat(firstParking.await(TIMEOUT_SECONDS, TimeUnit.SECONDS)).isTrue();
                waitingA = executor.submit(() -> {
                    graph.await(taskA, loaderSlot, loaderClaim);
                    return null;
                });
                assertThat(bothParking.await(TIMEOUT_SECONDS, TimeUnit.SECONDS)).isTrue();
                assertAll(
                        () -> assertThat(parkingCalls).hasValue(2),
                        () -> assertThat(yielding).hasValue(0));
            } finally {
                loaderSlot.set(null);
                graph.released(loaderClaim);
                frameA.slot.set(null);
                graph.released(claimA);
            }
            assertThat(Objects.requireNonNull(waitingA, "waitingA")
                    .get(TIMEOUT_SECONDS, TimeUnit.SECONDS)).isNull();
            assertThat(waitingB.get(TIMEOUT_SECONDS, TimeUnit.SECONDS)).isNull();
        }
        assertThat(graph.waitingTasks()).isZero();
    }

    @Test
    @DisplayName("a fixpoint merge hands every held slot to the engine's transfer")
    void fixpointMergeUsesEngineTransfer() {
        final SurfaceTask lowTask = new SurfaceTask(Cancellation.NONE);
        final SurfaceFrame low = lowTask.push("low", 0, 0);
        final SurfaceTask highTask = new SurfaceTask(Cancellation.NONE);
        final SurfaceFrame high = highTask.push("high", 0, 2);
        final FixpointLoop lowLoop = loop(low);
        final FixpointLoop highLoop = loop(high);
        final String payload = "provisional";
        final SurfaceSlot held = new SurfaceSlot("held");
        final ProvisionalHold hold = new ProvisionalHold(highLoop, 0, payload, null, 0L);
        final SurfaceClaim original = new SurfaceClaim(highTask, 2, hold);
        held.set(original);
        highLoop.hold(held);
        final AtomicInteger transfers = new AtomicInteger();
        final AtomicReference<ClaimSlot> transferredSlot = new AtomicReference<>();
        final AtomicReference<Claim<?>> transferredExpected = new AtomicReference<>();
        final AtomicReference<ProvisionalHold> transferredHold = new AtomicReference<>();
        final AtomicReference<SurfaceClaim> replacement = new AtomicReference<>();

        highLoop.mergeInto(lowLoop, (slot, expected, transferred) -> {
            transfers.incrementAndGet();
            transferredSlot.set(slot);
            transferredExpected.set(expected);
            transferredHold.set(transferred);
            final SurfaceFrame owner = (SurfaceFrame) transferred.loop.owner;
            final SurfaceClaim next = new SurfaceClaim(owner.task, owner.position(), transferred);
            if (!((SurfaceSlot) slot).compareAndSet(expected, next)) {
                throw new IllegalStateException("test transfer lost its expected claim");
            }
            replacement.set(next);
        });

        assertAll(
                () -> assertThat(transfers).hasValue(1),
                () -> assertThat(transferredSlot.get()).isSameAs(held),
                () -> assertThat(transferredExpected.get()).isSameAs(original),
                () -> assertThat(transferredHold.get().loop).isSameAs(lowLoop),
                () -> assertThat(transferredHold.get().iteration).isZero(),
                () -> assertThat(transferredHold.get().memo).isSameAs(payload),
                () -> assertThat(held.state()).isSameAs(replacement.get()),
                () -> assertThat(high.rebound.get()).isSameAs(lowLoop),
                () -> assertThat(highLoop.merged()).isTrue(),
                () -> assertThat(highLoop.find()).isSameAs(lowLoop),
                () -> assertThat(lowLoop.hasSecondary(high.slot())).isTrue(),
                () -> assertThat(lowLoop.heldSlots()).containsExactly(held),
                () -> assertThat(highLoop.toString()).startsWith("FixpointLoop[head=high"));
    }

    @Test
    @DisplayName("a fixpoint merge rejects a null transfer")
    void fixpointMergeRejectsNullTransfer() {
        final SurfaceTask lowTask = new SurfaceTask(Cancellation.NONE);
        final SurfaceFrame low = lowTask.push("low", 0, 0);
        final SurfaceTask highTask = new SurfaceTask(Cancellation.NONE);
        final SurfaceFrame high = highTask.push("high", 0, 2);
        final FixpointLoop lowLoop = loop(low);
        final FixpointLoop highLoop = loop(high);

        assertThatThrownBy(() -> highLoop.mergeInto(lowLoop, null))
                .isInstanceOf(NullPointerException.class)
                .hasMessage("transfer");
        assertAll(
                () -> assertThat(highLoop.merged()).isFalse(),
                () -> assertThat(high.rebound.get()).isNull());
    }

    @Test
    @DisplayName("a failed fixpoint transfer leaves the source loop unmerged")
    void failedFixpointTransferLeavesSourceUnmerged() {
        final SurfaceTask lowTask = new SurfaceTask(Cancellation.NONE);
        final SurfaceFrame low = lowTask.push("low", 0, 0);
        final SurfaceTask highTask = new SurfaceTask(Cancellation.NONE);
        final SurfaceFrame high = highTask.push("high", 0, 2);
        final FixpointLoop lowLoop = loop(low);
        final FixpointLoop highLoop = loop(high);
        final SurfaceSlot held = new SurfaceSlot("held");
        final SurfaceClaim original = new SurfaceClaim(
                highTask, 2, new ProvisionalHold(highLoop, 0, "provisional", null, 0L));
        final Object competingState = new Object();
        held.set(original);
        highLoop.hold(held);

        assertThatThrownBy(() -> highLoop.mergeInto(lowLoop, (slot, expected, transferred) -> {
                    final SurfaceSlot transferSlot = (SurfaceSlot) slot;
                    transferSlot.set(competingState);
                    if (!transferSlot.compareAndSet(expected, expected)) {
                        throw new IllegalStateException("test transfer lost its expected claim");
                    }
                }))
                .isInstanceOf(IllegalStateException.class)
                .hasMessage("test transfer lost its expected claim");
        assertAll(
                () -> assertThat(held.state()).isSameAs(competingState),
                () -> assertThat(highLoop.merged()).isFalse(),
                () -> assertThat(highLoop.find()).isSameAs(highLoop),
                () -> assertThat(high.rebound.get()).isNull());
    }

    @Test
    @DisplayName("signals and holds carry engine types unchanged")
    void signalsAndHoldsRetainEngineTypes() {
        final SurfaceTask task = new SurfaceTask(Cancellation.NONE);
        final SurfaceFrame frame = task.push("frame", 1, 0);
        final QueryCycle cycle = QueryCycle.of(List.of(frame.description()));
        final CycleSignal signal = new CycleSignal(frame, cycle);
        final SurfaceSlot dependency = new SurfaceSlot("dependency");
        final Object[] dependencies = {dependency};
        final FallbackHold hold = new FallbackHold(signal, dependencies, 3);

        assertAll(
                () -> assertThat(signal.head).isSameAs(frame),
                () -> assertThat(signal.cycle).isSameAs(cycle),
                () -> assertThat(hold.deps).isSameAs(dependencies),
                () -> assertThat(hold.position).isEqualTo(3),
                () -> assertThat(hold.toString()).isEqualTo("FallbackHold[position=3]"));
    }

    @Test
    @DisplayName("the fork helpers join every child and cancel only higher indices")
    void forkHelpersJoinAndCancelByIndex() {
        final AtomicInteger failedIndex = new AtomicInteger(Integer.MAX_VALUE);
        final TaskGroup group = new TaskGroup(3, new LinkedCancellation(Cancellation.NONE), null);
        final ForkCancellation[] tokens = {
                new ForkCancellation(Cancellation.NONE, failedIndex, 0),
                new ForkCancellation(Cancellation.NONE, failedIndex, 1),
                new ForkCancellation(Cancellation.NONE, failedIndex, 2)
        };
        final IllegalStateException failure = new IllegalStateException("one");

        group.run(index -> switch (index) {
            case 0 -> "zero";
            case 1 -> {
                failedIndex.accumulateAndGet(1, Math::min);
                throw failure;
            }
            case 2 -> tokens[2].isCancelled();
            default -> throw new AssertionError("unexpected child index " + index);
        });

        assertAll(
                () -> assertThat(group.result(0)).isEqualTo("zero"),
                () -> assertThat(group.failure(1)).isSameAs(failure),
                () -> assertThat(group.result(2)).isEqualTo(Boolean.TRUE),
                () -> assertThat(group.selectFailure()).isSameAs(failure),
                () -> assertThat(tokens[0].isCancelled()).isFalse());
    }

    /**
     * Creates a fresh fixpoint loop for one surface frame.
     *
     * @param owner the loop owner
     * @return the unmerged loop
     */
    @NotNull
    private static FixpointLoop loop(@NotNull final SurfaceFrame owner) {
        final CycleStrategy.Fixpoint<Object, Object> strategy =
                new CycleStrategy.Fixpoint<>(key -> 0, (assumed, computed) -> computed, 3);
        return new FixpointLoop(
                owner, strategy, QueryCycle.of(List.of(owner.description())), 0);
    }

    /**
     * Supplies an atomically claimed engine slot.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class SurfaceSlot implements ClaimSlot {

        /**
         * Stable structural key.
         */
        @NotNull
        private final Object key;

        /**
         * Atomic state used by test transfer callbacks.
         */
        @NotNull
        private final AtomicReference<Object> state = new AtomicReference<>();

        /**
         * Creates an empty slot.
         *
         * @param key the structural key
         */
        private SurfaceSlot(@NotNull final Object key) {
            this.key = Objects.requireNonNull(key, "key");
        }

        /**
         * Returns the volatile state.
         *
         * @return the current claim or {@code null}
         */
        @Nullable
        @Override
        public Object state() {
            return this.state.get();
        }

        /**
         * Returns the structural key.
         *
         * @return the stable key
         */
        @NotNull
        @Override
        public Object key() {
            return this.key;
        }

        /**
         * Replaces the state with a volatile write.
         *
         * @param update the replacement state, or {@code null}
         */
        private void set(@Nullable final Object update) {
            this.state.set(update);
        }

        /**
         * Atomically replaces the exact expected state.
         *
         * @param expected the expected identity
         * @param update the replacement claim
         * @return {@code true} when the transfer succeeded
         */
        private boolean compareAndSet(@NotNull final Object expected, @NotNull final Object update) {
            return this.state.compareAndSet(expected, update);
        }
    }

    /**
     * Supplies a task-local stack and cancellation token to the shared engine machinery.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class SurfaceTask extends EngineTask {

        /**
         * Task cancellation token.
         */
        @NotNull
        private final Cancellation cancellation;

        /**
         * Active task-local frames.
         */
        @NotNull
        private final ArrayList<SurfaceFrame> frames = new ArrayList<>();

        /**
         * Creates an empty surface task.
         *
         * @param cancellation the task token
         */
        private SurfaceTask(@NotNull final Cancellation cancellation) {
            this.cancellation = Objects.requireNonNull(cancellation, "cancellation");
        }

        /**
         * Creates and pushes one fixpoint-capable frame.
         *
         * @param name the query name
         * @param key the structural key
         * @param position the global frame position
         * @return the pushed frame
         */
        @NotNull
        private SurfaceFrame push(@NotNull final String name, final int key, final int position) {
            final QueryDef<Integer, Integer> definition = QueryDef
                    .<Integer, Integer>builder(name, (context, value) -> value)
                    .cycleStrategy(CycleStrategy.fixpoint(value -> 0, (assumed, computed) -> computed))
                    .build();
            final SurfaceFrame frame = new SurfaceFrame(
                    this, new SurfaceSlot(key), definition, key, position);
            this.frames.add(frame);
            return frame;
        }

        /**
         * Returns the task token.
         *
         * @return the stable cancellation token
         */
        @NotNull
        @Override
        protected Cancellation cancellation() {
            return this.cancellation;
        }

        /**
         * Returns the active frame count.
         *
         * @return the task-local stack size
         */
        @Override
        protected int size() {
            return this.frames.size();
        }

        /**
         * Returns one active frame.
         *
         * @param index the task-local frame index
         * @return the active frame
         * @throws IndexOutOfBoundsException if {@code index} is outside the stack
         */
        @NotNull
        @Override
        protected SurfaceFrame entry(final int index) {
            return this.frames.get(index);
        }

        /**
         * Captures the active frame stack.
         *
         * @return a new outermost-first frame array
         */
        @NotNull
        @Override
        protected CycleFrame[] entries() {
            return this.frames.toArray(CycleFrame[]::new);
        }
    }

    /**
     * Supplies an engine claim with a fixed stack-entry index.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class SurfaceClaim extends Claim<SurfaceTask> {

        /**
         * Fixed task-local entry index, or {@code -1}.
         */
        private final int index;

        /**
         * Creates one surface claim.
         *
         * @param owner the owning task
         * @param index the task-local entry index, or {@code -1}
         * @param hold the completed recovery hold, or {@code null}
         */
        private SurfaceClaim(@NotNull final SurfaceTask owner, final int index, @Nullable final Hold hold) {
            super(owner, hold);
            this.index = index;
        }

        /**
         * Returns the fixed task-local index.
         *
         * @return the represented entry index, or {@code -1}
         */
        @Override
        protected int entryIndex() {
            return this.index;
        }
    }

    /**
     * Supplies a cycle frame and records a loop root published after a merge.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class SurfaceFrame implements LoopHead {

        /**
         * Task whose stack owns the frame.
         */
        @NotNull
        private final SurfaceTask task;

        /**
         * Claimed slot.
         */
        @NotNull
        private final SurfaceSlot slot;

        /**
         * Matching query definition.
         */
        @NotNull
        private final QueryDef<Integer, Integer> definition;

        /**
         * Structural integer key.
         */
        private final int key;

        /**
         * Global frame position.
         */
        private final int position;

        /**
         * Root received through {@link #loop(FixpointLoop)}.
         */
        @NotNull
        private final AtomicReference<FixpointLoop> rebound = new AtomicReference<>();

        /**
         * Creates one immutable surface frame.
         *
         * @param task the owning task
         * @param slot the claimed slot
         * @param definition the matching query definition
         * @param key the structural key
         * @param position the global position
         */
        private SurfaceFrame(@NotNull final SurfaceTask task,
                             @NotNull final SurfaceSlot slot,
                             @NotNull final QueryDef<Integer, Integer> definition,
                             final int key,
                             final int position) {
            this.task = Objects.requireNonNull(task, "task");
            this.slot = Objects.requireNonNull(slot, "slot");
            this.definition = Objects.requireNonNull(definition, "definition");
            this.key = key;
            this.position = position;
        }

        /**
         * Returns the claimed slot.
         *
         * @return the surface slot
         */
        @NotNull
        @Override
        public SurfaceSlot slot() {
            return this.slot;
        }

        /**
         * Returns the query definition.
         *
         * @return the matching definition
         */
        @NotNull
        @Override
        public QueryDef<?, ?> definition() {
            return this.definition;
        }

        /**
         * Returns the structural key.
         *
         * @return the boxed integer key
         */
        @NotNull
        @Override
        public Object key() {
            return this.key;
        }

        /**
         * Returns the global frame position.
         *
         * @return the root-to-leaf position
         */
        @Override
        public int position() {
            return this.position;
        }

        /**
         * Creates the public frame description.
         *
         * @return the immutable described frame
         */
        @NotNull
        @Override
        public QueryFrame description() {
            return new QueryFrame(this.definition, this.key, this.definition.describe(this.key));
        }

        /**
         * Records the root that absorbed this frame's loop.
         *
         * @param root the unmerged lower root
         */
        @Override
        public void loop(@NotNull final FixpointLoop root) {
            this.rebound.set(Objects.requireNonNull(root, "root"));
        }
    }
}
