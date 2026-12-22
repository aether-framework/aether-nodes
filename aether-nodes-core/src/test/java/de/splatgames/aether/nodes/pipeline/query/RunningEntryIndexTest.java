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
import de.splatgames.aether.nodes.pipeline.query.engine.ScheduleHook;
import de.splatgames.aether.nodes.pipeline.query.engine.WaitGraph;
import de.splatgames.aether.nodes.pipeline.query.engine.YieldSignal;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertThrows;

/**
 * Verifies that a running batch claim identifies the frame that installed it.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class RunningEntryIndexTest {

    /**
     * Maximum wait for deterministic worker coordination.
     */
    private static final long TIMEOUT_SECONDS = 60L;

    @Test
    @DisplayName("a claim on an inner frame starts the cycle chain at that frame")
    void innerClaimStartsCycleChainAtItsFrame() throws Exception {
        final CountDownLatch parked = new CountDownLatch(1);
        final WaitGraph graph = new WaitGraph(Long.MAX_VALUE, (point, key) -> {
            if (point == ScheduleHook.Point.WAIT_PARKING) {
                parked.countDown();
            }
        });
        final QueryEvaluator evaluator = QueryEvaluator.create();
        final QueryDef<Integer, Integer> outer = QueryDef.of("outer", (context, key) -> key);
        final QueryDef<Integer, Integer> inner = QueryDef.of("inner", (context, key) -> key);
        final QueryDef<Integer, Integer> peer = QueryDef.of("peer", (context, key) -> key);
        final QueryTask first = new QueryTask(null, Cancellation.NONE, 0);
        final Slot outerSlot = new Slot(outer, 1);
        final ExecutionFrame outerFrame = new ExecutionFrame(evaluator, first, outerSlot, outer, 1, 0);
        first.push(outerFrame);
        final Slot innerSlot = new Slot(inner, 1);
        final ExecutionFrame innerFrame = new ExecutionFrame(evaluator, first, innerSlot, inner, 1, 1);
        first.push(innerFrame);
        final Running innerClaim = new Running(first, innerFrame);
        innerSlot.state(innerClaim);
        final QueryTask second = new QueryTask(null, Cancellation.NONE, 0);
        final Slot peerSlot = new Slot(peer, 1);
        final ExecutionFrame peerFrame = new ExecutionFrame(evaluator, second, peerSlot, peer, 1, 0);
        second.push(peerFrame);
        final Running peerClaim = new Running(second, peerFrame);
        peerSlot.state(peerClaim);

        try (ExecutorService executor = Executors.newVirtualThreadPerTaskExecutor()) {
            final Future<Void> waiting = executor.submit(() -> {
                graph.await(second, innerSlot, innerClaim);
                return null;
            });
            try {
                assertThat(parked.await(TIMEOUT_SECONDS, TimeUnit.SECONDS)).isTrue();
                final YieldSignal signal = assertThrows(
                        YieldSignal.class, () -> graph.await(first, peerSlot, peerClaim));

                assertAll(
                        () -> assertThat(signal.chain).containsExactly(peerFrame, innerFrame),
                        () -> assertThat(signal.detector).containsExactly(outerFrame, innerFrame));
            } finally {
                peerSlot.state(null);
                graph.released(peerClaim);
                innerSlot.state(null);
                graph.released(innerClaim);
            }
            assertThat(waiting.get(TIMEOUT_SECONDS, TimeUnit.SECONDS)).isNull();
        }
        assertThat(graph.waitingTasks()).isZero();
    }

    @Test
    @DisplayName("a frame-less input claim never starts a cross-task cycle")
    void framelessInputClaimNeverStartsCycle() throws Exception {
        final CountDownLatch firstParking = new CountDownLatch(1);
        final CountDownLatch secondParking = new CountDownLatch(1);
        final AtomicInteger parkingCalls = new AtomicInteger();
        final AtomicInteger yielding = new AtomicInteger();
        final WaitGraph graph = new WaitGraph(Long.MAX_VALUE, (point, key) -> {
            if (point == ScheduleHook.Point.WAIT_PARKING) {
                if (parkingCalls.incrementAndGet() == 1) {
                    firstParking.countDown();
                } else {
                    secondParking.countDown();
                }
            } else if (point == ScheduleHook.Point.YIELDING) {
                yielding.incrementAndGet();
            }
        });
        final QueryEvaluator evaluator = QueryEvaluator.create();
        final QueryDef<Integer, Integer> firstDefinition = QueryDef.of("first", (context, key) -> key);
        final QueryDef<Integer, Integer> secondDefinition = QueryDef.of("second", (context, key) -> key);
        final QueryTask first = new QueryTask(null, Cancellation.NONE, 0);
        final Slot firstSlot = new Slot(firstDefinition, 1);
        final ExecutionFrame firstFrame = new ExecutionFrame(
                evaluator, first, firstSlot, firstDefinition, 1, 0);
        first.push(firstFrame);
        final Running firstClaim = new Running(first, firstFrame);
        firstSlot.state(firstClaim);
        final QueryTask second = new QueryTask(null, Cancellation.NONE, 0);
        final Slot secondSlot = new Slot(secondDefinition, 1);
        final ExecutionFrame secondFrame = new ExecutionFrame(
                evaluator, second, secondSlot, secondDefinition, 1, 0);
        second.push(secondFrame);
        final Slot loaderSlot = new Slot("loader", 1);
        final Running loaderClaim = new Running(second, null);
        loaderSlot.state(loaderClaim);

        try (ExecutorService executor = Executors.newVirtualThreadPerTaskExecutor()) {
            final Future<Void> waitingSecond = executor.submit(() -> {
                graph.await(second, firstSlot, firstClaim);
                return null;
            });
            try {
                assertThat(firstParking.await(TIMEOUT_SECONDS, TimeUnit.SECONDS)).isTrue();
                final Future<Void> waitingFirst = executor.submit(() -> {
                    graph.await(first, loaderSlot, loaderClaim);
                    return null;
                });
                try {
                    assertThat(secondParking.await(TIMEOUT_SECONDS, TimeUnit.SECONDS)).isTrue();
                    assertAll(
                            () -> assertThat(parkingCalls).hasValue(2),
                            () -> assertThat(yielding).hasValue(0));
                } finally {
                    loaderSlot.state(null);
                    graph.released(loaderClaim);
                    firstSlot.state(null);
                    graph.released(firstClaim);
                }
                assertThat(waitingSecond.get(TIMEOUT_SECONDS, TimeUnit.SECONDS)).isNull();
                assertThat(waitingFirst.get(TIMEOUT_SECONDS, TimeUnit.SECONDS)).isNull();
            } finally {
                loaderSlot.state(null);
                graph.released(loaderClaim);
                firstSlot.state(null);
                graph.released(firstClaim);
            }
        }
        assertThat(graph.waitingTasks()).isZero();
    }
}
