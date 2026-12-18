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

package de.splatgames.aether.nodes.pipeline.query.engine;

import de.splatgames.aether.nodes.control.CancelledException;
import de.splatgames.aether.nodes.control.Cancellation;
import de.splatgames.aether.nodes.pipeline.query.QueryDef;
import de.splatgames.aether.nodes.pipeline.query.QueryFrame;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.Objects;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies waits-for search, join edges, claim liveness, signalling and interrupt preservation.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class WaitGraphTest {

    @Test
    @DisplayName("a wait path followed by a join edge yields a head-first cycle chain")
    void findsCycleThroughWaitAndJoinEdges() {
        final TestTask requester = new TestTask(Cancellation.NONE);
        final TestTask owner = new TestTask(Cancellation.NONE);
        final TestTask middle = new TestTask(Cancellation.NONE);
        final TestFrame requesterFrame = requester.push("requester", 3);
        final TestFrame ownerFrame = owner.push("owner", 1);
        final TestFrame middleFrame = middle.push("middle", 2);
        final TestSlot contested = ownerFrame.slot;
        final TestClaim ownerClaim = new TestClaim(owner, ownerFrame.position());
        contested.set(ownerClaim);
        final TestSlot middleSlot = middleFrame.slot;
        final TestClaim middleClaim = new TestClaim(middle, middleFrame.position());
        middleSlot.set(middleClaim);
        owner.waitingSlot = middleSlot;
        owner.waitingClaim = middleClaim;
        middle.joining = new TestTask[]{requester};
        final AtomicInteger yields = new AtomicInteger();
        final WaitGraph graph = new WaitGraph(Long.MAX_VALUE, (point, key) -> {
            if (point == ScheduleHook.Point.YIELDING) {
                yields.incrementAndGet();
            }
        });

        assertThatThrownBy(() -> graph.await(requester, contested, ownerClaim))
                .isInstanceOfSatisfying(YieldSignal.class, signal -> assertAll(
                        () -> assertThat(signal.chain).extracting(frame -> frame.description().description())
                                .containsExactly("owner(1)", "middle(2)", "requester(3)"),
                        () -> assertThat(signal.detector).containsExactly(requesterFrame),
                        () -> assertThat(signal.slot).isSameAs(contested),
                        () -> assertThat(signal.running).isSameAs(ownerClaim)));
        assertAll(
                () -> assertThat(yields).hasValue(1),
                () -> assertThat(graph.waitingTasks()).isZero(),
                () -> assertThat(graph.toString()).isEqualTo("WaitGraph[waiting=0]"));
    }

    @Test
    @DisplayName("a diamond search visits its shared descendant only once")
    void diamondSearchVisitsEachTaskOnce() {
        final TestTask requester = new TestTask(new SequenceCancellation());
        final TestTask owner = new TestTask(Cancellation.NONE);
        final TestTask left = new TestTask(Cancellation.NONE);
        final TestTask right = new TestTask(Cancellation.NONE);
        final TestTask shared = new TestTask(Cancellation.NONE);
        final TestFrame ownerFrame = owner.push("owner", 1);
        left.push("left", 2);
        right.push("right", 3);
        shared.push("shared", 4);
        owner.joining = new TestTask[]{left, right};
        left.joining = new TestTask[]{shared};
        right.joining = new TestTask[]{shared};
        final TestSlot contested = ownerFrame.slot;
        final TestClaim ownerClaim = new TestClaim(owner, ownerFrame.position());
        contested.set(ownerClaim);
        final WaitGraph graph = new WaitGraph(1L, null);

        assertThatThrownBy(() -> graph.await(requester, contested, ownerClaim))
                .isSameAs(CancelledException.shared());
        assertAll(
                () -> assertThat(graph.lastSearchVisits()).isEqualTo(4),
                () -> assertThat(graph.waitingTasks()).isZero());
    }

    @Test
    @DisplayName("a released registered claim is not followed as a wait edge")
    void ignoresReleasedWaitEdge() {
        final SequenceCancellation cancellation = new SequenceCancellation();
        final TestTask requester = new TestTask(cancellation);
        final TestTask owner = new TestTask(Cancellation.NONE);
        final TestTask staleOwner = new TestTask(Cancellation.NONE);
        final TestFrame requesterFrame = requester.push("requester", 1);
        final TestFrame ownerFrame = owner.push("owner", 2);
        final TestFrame staleFrame = staleOwner.push("stale", 3);
        final TestSlot staleSlot = staleFrame.slot;
        final TestClaim staleClaim = new TestClaim(staleOwner, staleFrame.position());
        owner.waitingSlot = staleSlot;
        owner.waitingClaim = staleClaim;
        staleSlot.set(null);
        final TestSlot contested = ownerFrame.slot;
        final TestClaim ownerClaim = new TestClaim(owner, ownerFrame.position());
        contested.set(ownerClaim);
        final WaitGraph graph = new WaitGraph(1L, null);

        assertThatThrownBy(() -> graph.await(requester, contested, ownerClaim))
                .isSameAs(CancelledException.shared());
        assertAll(
                () -> assertThat(requesterFrame).isSameAs(requester.entry(0)),
                () -> assertThat(graph.waitingTasks()).isZero());
    }

    @Test
    @DisplayName("a parked waiter wakes by signal and preserves an interrupt without spinning")
    void signalsAndPreservesInterrupt() throws Exception {
        final CountDownLatch firstPark = new CountDownLatch(1);
        final CountDownLatch parkedTwice = new CountDownLatch(2);
        final AtomicInteger parkingCalls = new AtomicInteger();
        final WaitGraph graph = new WaitGraph(Long.MAX_VALUE, (point, key) -> {
            if (point == ScheduleHook.Point.WAIT_PARKING) {
                parkingCalls.incrementAndGet();
                firstPark.countDown();
                parkedTwice.countDown();
            }
        });
        final TestTask owner = new TestTask(Cancellation.NONE);
        final TestFrame ownerFrame = owner.push("owner", 1);
        final TestSlot slot = ownerFrame.slot;
        final TestClaim claim = new TestClaim(owner, ownerFrame.position());
        slot.set(claim);
        final TestTask waiter = new TestTask(Cancellation.NONE);
        waiter.push("waiter", 2);
        final AtomicReference<Thread> waitingThread = new AtomicReference<>();

        try (ExecutorService executor = Executors.newVirtualThreadPerTaskExecutor()) {
            final Future<Boolean> result = executor.submit(() -> {
                waitingThread.set(Thread.currentThread());
                graph.await(waiter, slot, claim);
                return Thread.currentThread().isInterrupted();
            });
            assertThat(firstPark.await(60, TimeUnit.SECONDS)).isTrue();
            assertThat(graph.waitingTasks()).isOne();
            waitingThread.get().interrupt();
            assertThat(parkedTwice.await(60, TimeUnit.SECONDS)).isTrue();
            slot.set(null);
            graph.released(claim);

            assertThat(result.get(60, TimeUnit.SECONDS)).isTrue();
        }
        assertAll(
                () -> assertThat(parkingCalls.get()).isBetween(2, 3),
                () -> assertThat(graph.waitingTasks()).isZero());
    }

    @Test
    @DisplayName("a waiter entering interrupted parks once and restores its interrupt flag")
    void initiallyInterruptedWaiterParks() throws Exception {
        final CountDownLatch parking = new CountDownLatch(1);
        final AtomicInteger parkingCalls = new AtomicInteger();
        final WaitGraph graph = new WaitGraph(Long.MAX_VALUE, (point, key) -> {
            if (point == ScheduleHook.Point.WAIT_PARKING) {
                parkingCalls.incrementAndGet();
                parking.countDown();
            }
        });
        final TestTask owner = new TestTask(Cancellation.NONE);
        final TestFrame ownerFrame = owner.push("owner", 1);
        final TestSlot slot = ownerFrame.slot;
        final TestClaim claim = new TestClaim(owner, ownerFrame.position());
        slot.set(claim);
        final TestTask waiter = new TestTask(Cancellation.NONE);
        waiter.push("waiter", 2);

        try (ExecutorService executor = Executors.newVirtualThreadPerTaskExecutor()) {
            final Future<Boolean> result = executor.submit(() -> {
                Thread.currentThread().interrupt();
                graph.await(waiter, slot, claim);
                return Thread.currentThread().isInterrupted();
            });
            assertThat(parking.await(60, TimeUnit.SECONDS)).isTrue();
            assertThat(parkingCalls).hasValue(1);
            slot.set(null);
            graph.released(claim);
            assertThat(result.get(60, TimeUnit.SECONDS)).isTrue();
        }
        assertThat(graph.waitingTasks()).isZero();
    }

    @Test
    @DisplayName("a cancelled requester stops an iterative search after one thousand twenty-four visits")
    void cancelledRequesterStopsLongSearch() {
        final int taskCount = 2_048;
        final TestTask[] tasks = new TestTask[taskCount];
        final TestSlot[] slots = new TestSlot[taskCount];
        final TestClaim[] claims = new TestClaim[taskCount];
        for (int index = 0; index < taskCount; index++) {
            final TestTask task = new TestTask(Cancellation.NONE);
            final TestFrame frame = task.push("node", index);
            final TestSlot slot = frame.slot;
            final TestClaim claim = new TestClaim(task, frame.position());
            slot.set(claim);
            tasks[index] = task;
            slots[index] = slot;
            claims[index] = claim;
        }
        for (int index = 0; index < taskCount - 1; index++) {
            tasks[index].waitingSlot = slots[index + 1];
            tasks[index].waitingClaim = claims[index + 1];
        }
        final TestTask requester = new TestTask(new SequenceCancellation());
        final WaitGraph graph = new WaitGraph(Long.MAX_VALUE, null);

        assertThatThrownBy(() -> graph.await(requester, slots[0], claims[0]))
                .isSameAs(CancelledException.shared());
        assertAll(
                () -> assertThat(graph.lastSearchVisits()).isEqualTo(1_024),
                () -> assertThat(graph.waitingTasks()).isZero());
    }

    @Test
    @DisplayName("join registration is visible until the matching end and poll intervals must be positive")
    void joinLifecycleAndValidation() {
        final WaitGraph graph = new WaitGraph(1L, null);
        final TestTask parent = new TestTask(Cancellation.NONE);
        final TestTask child = new TestTask(Cancellation.NONE);
        graph.beginJoin(parent, new TestTask[]{child});

        assertThat(parent.joining).containsExactly(child);
        graph.endJoin(parent);

        assertAll(
                () -> assertThat(parent.joining).isNull(),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> new WaitGraph(0L, null))
                        .withMessage("pollNanos must be positive: 0"));
    }

    /**
     * Supplies a volatile slot state and a stable structural key.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class TestSlot implements ClaimSlot {

        /**
         * Stable structural key.
         */
        @NotNull
        private final Object key;

        /**
         * Volatile state observed by the wait graph.
         */
        @Nullable
        private volatile Object state;

        /**
         * Creates an empty test slot.
         *
         * @param key the structural key
         */
        private TestSlot(@NotNull final Object key) {
            this.key = Objects.requireNonNull(key, "key");
        }

        /**
         * Returns the current volatile state.
         *
         * @return the current state
         */
        @Nullable
        @Override
        public Object state() {
            return this.state;
        }

        /**
         * Returns the stable structural key.
         *
         * @return the slot key
         */
        @NotNull
        @Override
        public Object key() {
            return this.key;
        }

        /**
         * Replaces the state with a volatile write.
         *
         * @param update the new state, or {@code null}
         */
        private void set(@Nullable final Object update) {
            this.state = update;
        }
    }

    /**
     * Supplies a task-local frame stack and cancellation token.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class TestTask extends EngineTask {

        /**
         * Token polled by graph operations.
         */
        @NotNull
        private final Cancellation token;

        /**
         * Active task-local frames.
         */
        @NotNull
        private final ArrayList<TestFrame> frames = new ArrayList<>();

        /**
         * Creates an empty task.
         *
         * @param token the task token
         */
        private TestTask(@NotNull final Cancellation token) {
            this.token = Objects.requireNonNull(token, "token");
        }

        /**
         * Creates and pushes one frame.
         *
         * @param name the query name
         * @param key the structural key
         * @return the pushed frame
         */
        @NotNull
        private TestFrame push(@NotNull final String name, final int key) {
            final QueryDef<Integer, Integer> definition = QueryDef.of(name, (context, value) -> value);
            final TestFrame frame = new TestFrame(
                    new TestSlot(key), definition, key, this.frames.size());
            this.frames.add(frame);
            return frame;
        }

        /**
         * Returns the task token.
         *
         * @return the stable token
         */
        @NotNull
        @Override
        protected Cancellation cancellation() {
            return this.token;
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
         * @param index the task-local index
         * @return the active frame
         * @throws IndexOutOfBoundsException if {@code index} is outside the stack
         */
        @NotNull
        @Override
        protected TestFrame entry(final int index) {
            return this.frames.get(index);
        }

        /**
         * Captures the active frames.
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
     * Supplies a claim with a fixed task-local entry index.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class TestClaim extends Claim<TestTask> {

        /**
         * Fixed task-local entry index, or {@code -1}.
         */
        private final int index;

        /**
         * Creates an active test claim.
         *
         * @param owner the owning task
         * @param index the represented frame index, or {@code -1}
         */
        private TestClaim(@NotNull final TestTask owner, final int index) {
            super(owner, null);
            this.index = index;
        }

        /**
         * Returns the fixed task-local entry index.
         *
         * @return the represented index, or {@code -1}
         */
        @Override
        protected int entryIndex() {
            return this.index;
        }
    }

    /**
     * Supplies one immutable cycle-search frame.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class TestFrame implements CycleFrame {

        /**
         * Claimed test slot.
         */
        @NotNull
        private final TestSlot slot;

        /**
         * Definition used for the literal frame description.
         */
        @NotNull
        private final QueryDef<Integer, Integer> definition;

        /**
         * Structural integer key.
         */
        private final int key;

        /**
         * Task-local frame index.
         */
        private final int position;

        /**
         * Creates one immutable test frame.
         *
         * @param slot the claimed slot
         * @param definition the matching query definition
         * @param key the structural key
         * @param position the task-local position
         */
        private TestFrame(@NotNull final TestSlot slot,
                          @NotNull final QueryDef<Integer, Integer> definition,
                          final int key,
                          final int position) {
            this.slot = Objects.requireNonNull(slot, "slot");
            this.definition = Objects.requireNonNull(definition, "definition");
            this.key = key;
            this.position = position;
        }

        /**
         * Returns the claimed slot.
         *
         * @return the test slot
         */
        @NotNull
        @Override
        public TestSlot slot() {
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
         * Returns the task-local position.
         *
         * @return the frame index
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
    }

    /**
     * Becomes cancelled after the initial entry check so the wait search still runs.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class SequenceCancellation implements Cancellation {

        /**
         * Number of observed polls.
         */
        @NotNull
        private final AtomicInteger polls = new AtomicInteger();

        /**
         * Creates one initially active sequence.
         */
        private SequenceCancellation() {
        }

        /**
         * Reports cancellation after the first poll.
         *
         * @return {@code true} from the second poll onward
         */
        @Override
        public boolean isCancelled() {
            return this.polls.incrementAndGet() > 1;
        }
    }
}
