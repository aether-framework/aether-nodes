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
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies lazy frame stacks, task ancestry and cycle propagation records.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class QueryTaskTest {

    @Test
    @DisplayName("frame snapshots remain outermost-first while a child stack grows beyond eight entries")
    void snapshotsAcrossParentChain() {
        final QueryTask parent = new QueryTask(null, Cancellation.NONE, 0);
        final ExecutionFrame parentFrame = frame(parent, "parent", 0);
        parent.push(parentFrame);
        final QueryTask child = new QueryTask(parent, Cancellation.NONE, parent.depth());
        final List<ExecutionFrame> childFrames = new ArrayList<>();
        for (int index = 0; index < 9; index++) {
            final ExecutionFrame frame = frame(child, "child" + index, index);
            child.push(frame);
            childFrames.add(frame);
        }

        final ExecutionFrame[] snapshot = child.executionFrames();

        assertAll(
                () -> assertThat(child.depth()).isEqualTo(10),
                () -> assertThat(child.size()).isEqualTo(9),
                () -> assertThat(snapshot).hasSize(10),
                () -> assertThat(snapshot[0]).isSameAs(parentFrame),
                () -> assertThat(snapshot[9]).isSameAs(childFrames.getLast()),
                () -> assertThat(child.frames()).extracting(QueryFrame::description)
                        .containsExactly("parent(0)", "child0(0)", "child1(1)", "child2(2)", "child3(3)",
                                "child4(4)", "child5(5)", "child6(6)", "child7(7)", "child8(8)"));

        for (int index = childFrames.size() - 1; index >= 0; index--) {
            child.pop(childFrames.get(index));
        }
        assertThat(child.top()).isNull();
    }

    @Test
    @DisplayName("a fresh task has not observed an external fixpoint head")
    void observedHeadStartsEmpty() {
        final QueryTask task = new QueryTask(null, Cancellation.NONE, 0);

        assertThat(task.observedHead).isNull();
    }

    @Test
    @DisplayName("cycle records retain exact signal owner and head index")
    void recordsCyclePropagation() {
        final QueryTask owner = new QueryTask(null, Cancellation.NONE, 0);
        final QueryTask child = new QueryTask(owner, Cancellation.NONE, 0);
        final QueryCycleException signal = QueryCycleException.ofCycle(
                new QueryCycle(List.of(new QueryFrame(
                        QueryDef.of("q", (context, key) -> key), 1, "q(1)"))),
                List.of(new QueryFrame(QueryDef.of("root", (context, key) -> key), 0, "root(0)")));

        child.recordCycle(signal, owner, 3);

        assertAll(
                () -> assertThat(child.cycleSignal).isSameAs(signal),
                () -> assertThat(child.cycleOwner).isSameAs(owner),
                () -> assertThat(child.cycleHeadIndex).isEqualTo(3));
    }

    @Test
    @DisplayName("tasks reject invalid construction and non-stack-order pops")
    void validatesStackContract() {
        final QueryTask task = new QueryTask(null, Cancellation.NONE, 0);
        final ExecutionFrame first = frame(task, "first", 0);
        final ExecutionFrame second = frame(task, "second", 1);
        task.push(first);
        task.push(second);

        assertAll(
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> new QueryTask(null, Cancellation.NONE, -1))
                        .withMessage("baseDepth must not be negative: -1"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> new QueryTask(null, null, 0))
                        .withMessage("token"),
                () -> assertThatThrownBy(() -> task.pop(first))
                        .isInstanceOf(IllegalStateException.class)
                        .hasMessage("query frames must unwind in stack order"));
    }

    /**
     * Creates one task-local frame with its index encoded in the description.
     *
     * @param task the owning task
     * @param name the query name
     * @param index the task-local index and key
     * @return the inactive frame
     */
    @NotNull
    private static ExecutionFrame frame(@NotNull final QueryTask task, @NotNull final String name, final int index) {
        final QueryDef<Integer, Integer> query = QueryDef.of(name, (context, key) -> key);
        return new ExecutionFrame(QueryEvaluator.create(), task, new Slot(query, index), query, index, index);
    }
}
