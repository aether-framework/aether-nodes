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

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies immutable fallback hand-over payloads and deterministic positions.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class FallbackHoldTest {

    @Test
    @DisplayName("fallback hold retains exact signal dependency array and position")
    void retainsExactPayload() {
        final QueryDef<Integer, Integer> query = QueryDef.of("q", (context, key) -> key);
        final QueryTask task = new QueryTask(null, Cancellation.NONE, 0);
        final ExecutionFrame head = new ExecutionFrame(
                QueryEvaluator.create(), task, new Slot(query, 1), query, 1, 0);
        final QueryCycle cycle = new QueryCycle(List.of(new QueryFrame(query, 1, "q(1)")));
        final CycleSignal signal = new CycleSignal(head, cycle);
        final Slot[] dependencies = {new Slot(query, 2)};
        final FallbackHold hold = new FallbackHold(signal, dependencies, 4);

        assertAll(
                () -> assertThat(hold.signal).isSameAs(signal),
                () -> assertThat(hold.deps).isSameAs(dependencies),
                () -> assertThat(hold.position).isEqualTo(4),
                () -> assertThat(hold.toString()).isEqualTo("FallbackHold[position=4]"));
    }

    @Test
    @DisplayName("fallback hold rejects null payloads and negative positions")
    void rejectsInvalidPayload() {
        final QueryDef<Integer, Integer> query = QueryDef.of("q", (context, key) -> key);
        final QueryTask task = new QueryTask(null, Cancellation.NONE, 0);
        final ExecutionFrame head = new ExecutionFrame(
                QueryEvaluator.create(), task, new Slot(query, 1), query, 1, 0);
        final QueryCycle cycle = new QueryCycle(List.of(new QueryFrame(query, 1, "q(1)")));
        final CycleSignal signal = new CycleSignal(head, cycle);

        assertAll(
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> new FallbackHold(null, Memo.EMPTY_DEPS, 0))
                        .withMessage("signal"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> new FallbackHold(signal, null, 0))
                        .withMessage("deps"),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> new FallbackHold(signal, Memo.EMPTY_DEPS, -1))
                        .withMessage("position must not be negative: -1"));
    }
}
