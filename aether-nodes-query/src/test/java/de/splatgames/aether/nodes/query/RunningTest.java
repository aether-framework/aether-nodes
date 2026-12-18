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
import de.splatgames.aether.nodes.pipeline.query.QueryCycle;
import de.splatgames.aether.nodes.pipeline.query.QueryDef;
import de.splatgames.aether.nodes.pipeline.query.engine.CycleSignal;
import de.splatgames.aether.nodes.pipeline.query.engine.FallbackHold;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies claim identity, immutable indexes and cycle-hold construction.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class RunningTest {

    @Test
    @DisplayName("plain claim publishes owner, index and no hold before entry binding")
    void createsUnboundPlainClaim() {
        final QueryTask task = task(null, 0, 0);
        final Running running = new Running(task, null, 2);

        assertAll(
                () -> assertThat(running.owner()).isSameAs(task),
                () -> assertThat(running.previous).isNull(),
                () -> assertThat(running.index).isEqualTo(2),
                () -> assertThat(running.entryIndex()).isEqualTo(2),
                () -> assertThat(running.entry).isNull(),
                () -> assertThat(running.hold()).isNull(),
                () -> assertThat(running.toString()).isEqualTo("Running[query=unbound, index=2]"));
    }

    @Test
    @DisplayName("claim rejects a negative immutable index")
    void rejectsNegativeIndex() {
        final QueryTask task = task(null, 0, 0);

        assertThatIllegalArgumentException().isThrownBy(() -> new Running(task, null, -1))
                .withMessage("claim index must not be negative: -1");
    }

    @Test
    @DisplayName("hold claim validates exact owner entry and retains slot previous memo")
    void validatesHoldClaim() {
        final QueryTask task = task(null, 0, 0);
        final QuerySlot slot = new QuerySlot(QueryDef.of("q", (context, key) -> key), "k", 0L);
        final Running active = new Running(task, null, 0);
        final ExecutionFrame frame = new ExecutionFrame(runtime(), slot, task, 0, active, null, false);
        active.entry = frame;
        final QueryCycle cycle = QueryCycle.of(List.of(frame.description()));
        final FallbackHold hold = new FallbackHold(new CycleSignal(frame, cycle), Memo.EMPTY_DEPS, 0);
        final Memo previous = new Memo(1, 1L, 0, false, Memo.EMPTY_DEPS, null, null);
        final Running running = new Running(task, previous, 0, frame, hold);

        assertAll(
                () -> assertThat(running.owner()).isSameAs(task),
                () -> assertThat(running.previous).isSameAs(previous),
                () -> assertThat(running.entry).isSameAs(frame),
                () -> assertThat(running.hold()).isSameAs(hold),
                () -> assertThat(running.toString()).isEqualTo(
                        "Running[query=q, index=0, hold=FallbackHold[position=0]]"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> new Running(task, null, 0, frame, null))
                        .withMessage("hold"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> new Running(task, null, 0, null, hold))
                        .withMessage("entry"),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> new Running(task, null, -1, frame, hold))
                        .withMessage("claim index must not be negative: -1"));

        final QueryTask other = task(null, 0, 0);
        assertAll(
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> new Running(other, null, 0, frame, hold))
                        .withMessage("a hold claim must reference its owner's entry"),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> new Running(task, null, 1, frame, hold))
                        .withMessage("a hold claim must reference its owner's entry"));
    }

    /**
     * Creates one empty task with canonical cancellation.
     *
     * @param parent the parent task, or {@code null}
     * @param baseDepth the inherited provider depth
     * @param basePosition the inherited entry count
     * @return the fresh task
     */
    @NotNull
    private static QueryTask task(@Nullable final QueryTask parent, final int baseDepth, final int basePosition) {
        return new QueryTask(parent, Cancellation.none(), 1L, new long[]{1L, 1L, 1L},
                baseDepth, basePosition);
    }

    /**
     * Creates a minimal runtime for inactive frame construction.
     *
     * @return the fresh runtime
     */
    @NotNull
    private static QueryRuntime runtime() {
        return new QueryRuntime(DiagnosticPolicy.DEFAULT, 1_000, List.of(), null,
                10_000_000L, 64, null, new QueryDef<?, ?>[0], new int[0], 0,
                new java.util.IdentityHashMap<>());
    }
}
