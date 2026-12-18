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

import de.splatgames.aether.nodes.control.CancelledException;
import de.splatgames.aether.nodes.control.Cancellation;
import de.splatgames.aether.nodes.pipeline.query.engine.YieldSignal;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies the internal yield signal's stackless immutable representation.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class YieldSignalTest {

    @Test
    @DisplayName("yield signals are stackless unsuppressible and copy both frame arrays")
    void signalRepresentation() {
        final QueryTask task = new QueryTask(null, Cancellation.NONE, 0);
        final QueryDef<Integer, Integer> query = QueryDef.of("q", (context, key) -> key);
        final Slot slot = new Slot(query, 1);
        final ExecutionFrame first = new ExecutionFrame(
                QueryEvaluator.create(), task, slot, query, 1, 0);
        final ExecutionFrame second = new ExecutionFrame(
                QueryEvaluator.create(), task, new Slot(query, 2), query, 2, 1);
        final Running running = new Running(task, first);
        final ExecutionFrame[] chain = {first};
        final ExecutionFrame[] detector = {second};
        final YieldSignal signal = new YieldSignal(slot, running, chain, detector);
        chain[0] = second;
        detector[0] = first;
        signal.addSuppressed(new IllegalStateException("ignored"));

        assertAll(
                () -> assertThat(signal.getStackTrace()).isEmpty(),
                () -> assertThat(signal.getSuppressed()).isEmpty(),
                () -> assertThat(signal.getCause()).isNull(),
                () -> assertThat(signal.slot).isSameAs(slot),
                () -> assertThat(signal.running).isSameAs(running),
                () -> assertThat(signal.chain).containsExactly(first),
                () -> assertThat(signal.detector).containsExactly(second),
                () -> assertThat((Object) signal).isNotInstanceOf(CancelledException.class),
                () -> assertThat((Object) signal).isNotInstanceOf(QueryException.class));
    }
}
