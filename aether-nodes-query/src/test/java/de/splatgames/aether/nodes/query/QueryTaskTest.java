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
import de.splatgames.aether.nodes.pipeline.query.QueryCycle;
import de.splatgames.aether.nodes.pipeline.query.QueryCycleException;
import de.splatgames.aether.nodes.pipeline.query.QueryDef;
import de.splatgames.aether.nodes.pipeline.query.QueryFrame;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies task-local stacks, chain-wide positions and isolated cycle replay maps.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class QueryTaskTest {

    @Test
    @DisplayName("constructor validates inherited depth and position")
    void validatesBaseCoordinates() {
        assertAll(
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> task(null, -1, 0))
                        .withMessage("baseDepth must not be negative: -1"),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> task(null, 0, -1))
                        .withMessage("basePosition must not be negative: -1"));
    }

    @Test
    @DisplayName("local seam access and chain-wide frames use inherited positions")
    void exposesLocalAndChainWideEntries() {
        final Cancellation cancellation = Cancellation.none();
        final QueryTask root = new QueryTask(
                null, cancellation, 1L, new long[]{1L, 1L, 1L}, 0, 0);
        final VerifyEntry rootZero = push(root, "rootZero", "a");
        final VerifyEntry rootOne = push(root, "rootOne", "b");
        final QueryTask child = new QueryTask(
                root, cancellation, 1L, root.versions, 0, 2);
        final VerifyEntry childZero = push(child, "childZero", "c");

        assertAll(
                () -> assertThat(child.cancellation()).isSameAs(cancellation),
                () -> assertThat(root.size()).isEqualTo(2),
                () -> assertThat(root.entry(0)).isSameAs(rootZero),
                () -> assertThat(root.entry(1)).isSameAs(rootOne),
                () -> assertThat(child.size()).isEqualTo(1),
                () -> assertThat(child.entry(0)).isSameAs(childZero),
                () -> assertThat(child.entries()).containsExactly(rootZero, rootOne, childZero),
                () -> assertThat(rootZero.position()).isZero(),
                () -> assertThat(rootOne.position()).isEqualTo(1),
                () -> assertThat(childZero.position()).isEqualTo(2),
                () -> assertThat(child.frames()).hasSize(3)
                        .extracting(QueryFrame::description)
                        .containsExactly("rootZero(a)", "rootOne(b)", "childZero(c)"));
    }

    @Test
    @DisplayName("children read ancestor replay state and ordered merges preserve earlier failures")
    void isolatesAndMergesReplayMaps() {
        final QueryTask root = task(null, 0, 0);
        final QuerySlot firstSlot = slot("first", "a");
        final QuerySlot secondSlot = slot("second", "b");
        final QueryCycleException firstFailure = failure(firstSlot);
        final QueryCycleException secondFailure = failure(secondSlot);
        root.recordCycleFailure(firstSlot, firstFailure);
        final QueryTask emptyParent = task(root, 0, 0);

        final QueryTask firstChild = task(emptyParent, 0, 0);
        final QueryTask secondChild = task(emptyParent, 0, 0);
        firstChild.recordCycleFailure(firstSlot, secondFailure);
        firstChild.recordCycleFailure(secondSlot, firstFailure);
        secondChild.recordCycleFailure(secondSlot, secondFailure);

        assertAll(
                () -> assertThat(firstChild.cycleFailure(firstSlot)).isSameAs(secondFailure),
                () -> assertThat(secondChild.cycleFailure(firstSlot)).isSameAs(firstFailure),
                () -> assertThat(root.cycleFailure(secondSlot)).isNull());

        root.mergeCycleFailures(firstChild);
        root.mergeCycleFailures(secondChild);
        assertAll(
                () -> assertThat(root.cycleFailure(firstSlot)).isSameAs(firstFailure),
                () -> assertThat(root.cycleFailure(secondSlot)).isSameAs(firstFailure));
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
     * Pushes one verification entry onto a task-local stack.
     *
     * @param task the target task
     * @param name the query name
     * @param key the structural key
     * @return the pushed entry
     */
    @NotNull
    private static VerifyEntry push(@NotNull final QueryTask task, @NotNull final String name,
                                    @NotNull final String key) {
        final QuerySlot slot = slot(name, key);
        final Memo memo = new Memo(1, 1L, 0, false, Memo.EMPTY_DEPS, null, null);
        memo.markVerified(1L);
        final Running claim = new Running(task, memo, task.size());
        final VerifyEntry entry = new VerifyEntry(slot, task, task.size(), claim, memo);
        claim.entry = entry;
        task.push(entry);
        return entry;
    }

    /**
     * Creates one query slot with a stable textual description.
     *
     * @param name the query name
     * @param key the slot key
     * @return the fresh slot
     */
    @NotNull
    private static QuerySlot slot(@NotNull final String name, @NotNull final String key) {
        final QueryDef<String, Integer> query = QueryDef.of(name, (context, ignored) -> 1);
        return new QuerySlot(query, key, 0L);
    }

    /**
     * Creates one stackless cycle exception for replay identity assertions.
     *
     * @param slot the cycle slot
     * @return the fresh failure
     */
    @NotNull
    private static QueryCycleException failure(@NotNull final QuerySlot slot) {
        final QueryFrame frame = new QueryFrame(slot.query(), slot.key, slot.query().name() + "(" + slot.key + ")");
        return QueryCycleException.ofCycle(QueryCycle.of(List.of(frame)), List.of(frame));
    }
}
