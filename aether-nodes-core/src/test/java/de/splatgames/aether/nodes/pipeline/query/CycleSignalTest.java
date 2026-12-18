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
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies identity-bearing stackless fallback-cycle signals.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class CycleSignalTest {

    @Test
    @DisplayName("cycle signal is stackless suppression-free and retains head and cycle identities")
    void retainsIdentityWithoutThrowableState() {
        final QueryDef<Integer, Integer> query = QueryDef.of("q", (context, key) -> key);
        final QueryTask task = new QueryTask(null, Cancellation.NONE, 0);
        final ExecutionFrame head = new ExecutionFrame(
                QueryEvaluator.create(), task, new Slot(query, 1), query, 1, 0);
        final QueryCycle cycle = new QueryCycle(List.of(new QueryFrame(query, 1, "q(1)")));
        final CycleSignal signal = new CycleSignal(head, cycle);
        signal.addSuppressed(new IllegalStateException("ignored"));

        assertAll(
                () -> assertThat(signal.head).isSameAs(head),
                () -> assertThat(signal.cycle).isSameAs(cycle),
                () -> assertThat(signal.getStackTrace()).isEmpty(),
                () -> assertThat(signal.getSuppressed()).isEmpty(),
                () -> assertThat(signal.getCause()).isNull(),
                () -> assertThat(signal.getMessage())
                        .isEqualTo("a query cycle is being resolved by its fallback head"));
    }

    @Test
    @DisplayName("cycle signal rejects null head and cycle")
    void rejectsNullArguments() {
        final QueryDef<Integer, Integer> query = QueryDef.of("q", (context, key) -> key);
        final QueryTask task = new QueryTask(null, Cancellation.NONE, 0);
        final ExecutionFrame head = new ExecutionFrame(
                QueryEvaluator.create(), task, new Slot(query, 1), query, 1, 0);
        final QueryCycle cycle = new QueryCycle(List.of(new QueryFrame(query, 1, "q(1)")));

        assertAll(
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> new CycleSignal(null, cycle))
                        .withMessage("head"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> new CycleSignal(head, null))
                        .withMessage("cycle"));
    }
}
