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
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies provisional-hold stamps, payload validation and bounded rendering.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class ProvisionalHoldTest {

    @Test
    @DisplayName("current follows the loop iteration while the stale stamp is never current")
    void currentTracksIteration() {
        final FixpointLoop loop = loop();
        final Memo memo = new Memo(7, Memo.EMPTY_DEPS, null, null);
        final ProvisionalHold current = new ProvisionalHold(loop, 0, memo, null, 0L);
        final ProvisionalHold stale = new ProvisionalHold(loop, FixpointLoop.STALE, memo, null, 0L);

        assertAll(
                () -> assertThat(current.current()).isTrue(),
                () -> assertThat(stale.current()).isFalse(),
                () -> assertThat(current.toString()).isEqualTo("ProvisionalHold[iteration=0]"));

        loop.advance(8);

        assertAll(
                () -> assertThat(current.current()).isFalse(),
                () -> assertThat(stale.current()).isFalse());
    }

    @Test
    @DisplayName("provisional hold rejects null loop and memo")
    void rejectsNullPayload() {
        final FixpointLoop loop = loop();
        final Memo memo = new Memo(7, Memo.EMPTY_DEPS, null, null);

        assertAll(
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> new ProvisionalHold(null, 0, memo, null, 0L))
                        .withMessage("loop"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> new ProvisionalHold(loop, 0, null, null, 0L))
                        .withMessage("memo"));
    }

    /**
     * Creates one unmerged loop with a self-cycle report.
     *
     * @return the fresh loop
     */
    @NotNull
    private static FixpointLoop loop() {
        final QueryDef<Integer, Integer> query = QueryDef.of("q", (context, key) -> key);
        final QueryTask task = new QueryTask(null, Cancellation.NONE, 0);
        final ExecutionFrame owner = new ExecutionFrame(
                QueryEvaluator.create(), task, new Slot(query, 1), query, 1, 0);
        final QueryCycle cycle = new QueryCycle(List.of(new QueryFrame(query, 1, "q(1)")));
        final CycleStrategy.Fixpoint<Object, Object> strategy =
                new CycleStrategy.Fixpoint<>(key -> 0, (assumed, computed) -> computed, 3);
        return new FixpointLoop(owner, strategy, cycle, 0);
    }
}
