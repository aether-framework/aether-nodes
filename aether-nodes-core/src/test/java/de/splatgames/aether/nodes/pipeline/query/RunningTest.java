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
import de.splatgames.aether.nodes.pipeline.query.engine.CycleSignal;
import de.splatgames.aether.nodes.pipeline.query.engine.FallbackHold;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.concurrent.locks.Condition;
import java.util.concurrent.locks.ReentrantLock;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies claim identity, waiter state, conditions, outcomes and bounded display.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class RunningTest {

    @Test
    @DisplayName("query claims keep identity and round-trip waiter and terminal state")
    void queryClaimState() {
        final QueryTask task = new QueryTask(null, Cancellation.NONE, 0);
        final QueryDef<Integer, Integer> query = QueryDef.of("value", (context, key) -> key);
        final ExecutionFrame frame = new ExecutionFrame(
                QueryEvaluator.create(), task, new Slot(query, 1), query, 1, 0);
        final Running first = new Running(task, frame);
        final Running second = new Running(task, frame);
        final IllegalStateException failure = new IllegalStateException("broken");
        final ReentrantLock lock = new ReentrantLock();

        assertThat(first.hasWaiters()).isFalse();
        first.markWaiters();
        first.terminal(failure);
        final Condition one;
        final Condition two;
        lock.lock();
        try {
            one = first.condition(lock);
            two = first.condition(lock);
        } finally {
            lock.unlock();
        }

        assertAll(
                () -> assertThat(first.owner()).isSameAs(task),
                () -> assertThat(first.frame()).isSameAs(frame),
                () -> assertThat(first.hold()).isNull(),
                () -> assertThat(first).isNotEqualTo(second),
                () -> assertThat(first.hasWaiters()).isTrue(),
                () -> assertThat(first.terminal()).isSameAs(failure),
                () -> assertThat(one).isSameAs(two),
                () -> assertThat(first.toString()).isEqualTo("Running[query=value]"));
    }

    @Test
    @DisplayName("hold claims retain their payload head and bounded kind description")
    void holdClaimState() {
        final QueryTask task = new QueryTask(null, Cancellation.NONE, 0);
        final QueryDef<Integer, Integer> query = QueryDef.of("value", (context, key) -> key);
        final ExecutionFrame head = new ExecutionFrame(
                QueryEvaluator.create(), task, new Slot(query, 1), query, 1, 0);
        final QueryCycle cycle = new QueryCycle(List.of(new QueryFrame(query, 1, "value(1)")));
        final FallbackHold hold = new FallbackHold(new CycleSignal(head, cycle), Memo.EMPTY_DEPS, 0);
        final Running running = new Running(task, head, hold);

        assertAll(
                () -> assertThat(running.owner()).isSameAs(task),
                () -> assertThat(running.frame()).isSameAs(head),
                () -> assertThat(running.hold()).isSameAs(hold),
                () -> assertThat(running.toString())
                        .isEqualTo("Running[query=value, hold=fallback]"),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> new Running(task, null, hold))
                        .withMessage("a hold claim requires a query frame"));
    }

    @Test
    @DisplayName("input claims omit a frame and reject a null owner")
    void inputClaimAndValidation() {
        final QueryTask task = new QueryTask(null, Cancellation.NONE, 0);
        final Running running = new Running(task, null);

        assertAll(
                () -> assertThat(running.frame()).isNull(),
                () -> assertThat(running.toString()).isEqualTo("Running[input]"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> new Running(null, null))
                        .withMessage("owner"));
    }
}
