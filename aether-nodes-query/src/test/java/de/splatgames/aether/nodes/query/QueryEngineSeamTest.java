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

package de.splatgames.aether.nodes.query;

import de.splatgames.aether.nodes.control.Cancellation;
import de.splatgames.aether.nodes.diagnostic.report.DiagnosticPolicy;
import de.splatgames.aether.nodes.pipeline.query.QueryDef;
import de.splatgames.aether.nodes.pipeline.query.QueryFrame;
import de.splatgames.aether.nodes.pipeline.query.engine.ScheduleHook;
import de.splatgames.aether.nodes.pipeline.query.engine.YieldSignal;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

import java.time.Duration;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertThrows;

/**
 * Verifies the incremental implementations of shared query-engine seam interfaces.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@Timeout(value = 120, unit = TimeUnit.SECONDS, threadMode = Timeout.ThreadMode.SEPARATE_THREAD)
class QueryEngineSeamTest {

    @Test
    @DisplayName("slot and active entries expose stable state, key, definition and chain position")
    void exposesSlotAndEntrySeams() {
        final QueryDef<String, Integer> query = QueryDef.of("q", (context, key) -> 1);
        final QuerySlot slot = new QuerySlot(query, "key", 0L);
        final Memo memo = memo();
        assertThat(slot.state()).isNull();
        slot.setVolatile(memo);

        final QueryTask root = task(null, 0);
        final VerifyEntry rootZero = push(root, new QuerySlot(query, "a", 0L), memo);
        final VerifyEntry rootOne = push(root, new QuerySlot(query, "b", 0L), memo);
        final QueryTask child = task(root, 2);
        final VerifyEntry childZero = push(child, new QuerySlot(query, "c", 0L), memo);

        assertAll(
                () -> assertThat(slot.state()).isSameAs(memo),
                () -> assertThat(slot.key()).isSameAs(slot.key),
                () -> assertThat(rootZero.definition()).isSameAs(query),
                () -> assertThat(rootZero.key()).isEqualTo("a"),
                () -> assertThat(rootZero.position()).isZero(),
                () -> assertThat(rootOne.position()).isEqualTo(1),
                () -> assertThat(childZero.position()).isEqualTo(2),
                () -> assertThat(child.entries()).containsExactly(rootZero, rootOne, childZero));
    }

    @Test
    @DisplayName("cross-task chain search uses a claim index before its entry is bound")
    void crossTaskChainUsesClaimIndexWithoutEntry() throws InterruptedException {
        final CountDownLatch parking = new CountDownLatch(1);
        final ScheduleHook hook = (point, key) -> {
            if (point == ScheduleHook.Point.WAIT_PARKING && "a".equals(key)) {
                parking.countDown();
            }
        };
        final QueryRuntime runtime = new QueryRuntime(
                DiagnosticPolicy.DEFAULT, 1_000, List.of(), null, 1_000_000L, 64, hook,
                new QueryDef<?, ?>[0], new int[0], 0, new java.util.IdentityHashMap<>());
        final QueryTask taskA = task(null, 0);
        final QueryTask taskB = task(null, 0);
        final QuerySlot slotA = slot("a");
        final QuerySlot slotB = slot("b");
        final Memo memo = memo();
        final Running claimA = new Running(taskA, memo, 0);
        final Running claimB = new Running(taskB, memo, 0);
        final VerifyEntry entryA = new VerifyEntry(slotA, taskA, 0, claimA, memo);
        final VerifyEntry entryB = new VerifyEntry(slotB, taskB, 0, claimB, memo);
        taskA.push(entryA);
        taskB.push(entryB);
        assertAll(
                () -> assertThat(slotA.compareAndSet(null, claimA)).isTrue(),
                () -> assertThat(slotB.compareAndSet(null, claimB)).isTrue(),
                () -> assertThat(claimA.entry).isNull(),
                () -> assertThat(claimB.entry).isNull());

        final AtomicReference<Throwable> waiterFailure = new AtomicReference<>();
        final Thread waiter = Thread.ofVirtual().unstarted(() -> {
            try {
                runtime.waitGraph().await(taskB, slotA, claimA);
            } catch (final Throwable failure) {
                waiterFailure.set(failure);
            }
        });
        try {
            waiter.start();
            assertThat(parking.await(60L, TimeUnit.SECONDS)).as("waiter did not park").isTrue();
            final YieldSignal signal = assertThrows(
                    YieldSignal.class, () -> runtime.waitGraph().await(taskA, slotB, claimB));
            assertAll(
                    () -> assertThat(signal.chain).containsExactly(entryB, entryA),
                    () -> assertThat(signal.detector).containsExactly(entryA),
                    () -> assertThat(signal.slot).isSameAs(slotB),
                    () -> assertThat(signal.running).isSameAs(claimB));
        } finally {
            slotA.setVolatile(memo);
            runtime.waitGraph().released(claimA);
            waiter.join(Duration.ofSeconds(60));
        }
        assertAll(
                () -> assertThat(waiter.isAlive()).as("waiter did not finish").isFalse(),
                () -> assertThat(waiterFailure.get()).isNull(),
                () -> assertThat(runtime.waitGraph().waitingTasks()).isZero());
    }

    @Test
    @DisplayName("concurrent entry descriptions publish one immutable frame instance")
    void concurrentDescriptionsReturnOneInstance() throws InterruptedException {
        final QueryTask task = task(null, 0);
        final VerifyEntry entry = push(task, slot("shared"), memo());
        final CountDownLatch start = new CountDownLatch(1);
        final AtomicReference<QueryFrame> first = new AtomicReference<>();
        final AtomicReference<QueryFrame> second = new AtomicReference<>();
        final Thread left = Thread.ofVirtual().unstarted(() -> {
            await(start);
            first.set(entry.description());
        });
        final Thread right = Thread.ofVirtual().unstarted(() -> {
            await(start);
            second.set(entry.description());
        });
        left.start();
        right.start();
        start.countDown();
        left.join(Duration.ofSeconds(60));
        right.join(Duration.ofSeconds(60));

        assertAll(
                () -> assertThat(left.isAlive()).isFalse(),
                () -> assertThat(right.isAlive()).isFalse(),
                () -> assertThat(first.get()).isSameAs(second.get()));
    }

    /**
     * Creates one empty task.
     *
     * @param parent the parent task, or {@code null}
     * @param basePosition the inherited entry count
     * @return the fresh task
     */
    @NotNull
    private static QueryTask task(@Nullable final QueryTask parent, final int basePosition) {
        return new QueryTask(parent, Cancellation.none(), 1L, new long[]{1L, 1L, 1L}, 0, basePosition);
    }

    /**
     * Creates one integer query slot.
     *
     * @param key the structural key
     * @return the fresh slot
     */
    @NotNull
    private static QuerySlot slot(@NotNull final String key) {
        return new QuerySlot(QueryDef.of("q", (context, ignored) -> 1), key, 0L);
    }

    /**
     * Creates one verified low-durability memo.
     *
     * @return the fresh memo
     */
    @NotNull
    private static Memo memo() {
        final Memo memo = new Memo(1, 1L, 0, false, Memo.EMPTY_DEPS, null, null);
        memo.markVerified(1L);
        return memo;
    }

    /**
     * Pushes one verifier with a bound claim.
     *
     * @param task the owning task
     * @param slot the claimed slot
     * @param memo the previous memo
     * @return the pushed verifier
     */
    @NotNull
    private static VerifyEntry push(@NotNull final QueryTask task, @NotNull final QuerySlot slot,
                                    @NotNull final Memo memo) {
        final Running claim = new Running(task, memo, task.size());
        final VerifyEntry entry = new VerifyEntry(slot, task, task.size(), claim, memo);
        claim.entry = entry;
        task.push(entry);
        return entry;
    }

    /**
     * Awaits a test latch with a bounded assertion.
     *
     * @param latch the latch to await
     */
    private static void await(@NotNull final CountDownLatch latch) {
        try {
            assertThat(latch.await(60L, TimeUnit.SECONDS)).as("start was not released").isTrue();
        } catch (final InterruptedException failure) {
            Thread.currentThread().interrupt();
            throw new AssertionError(failure);
        }
    }
}
