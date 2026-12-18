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

package de.splatgames.aether.nodes.ir.dataflow;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Random;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIndexOutOfBoundsException;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies duplicate suppression and min-heap ordering in the block worklist.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class BlockWorklistTest {

    @Test
    @DisplayName("pop returns distinct priorities in ascending order")
    void popsAscendingWithoutDuplicates() {
        final BlockWorklist worklist = new BlockWorklist(8);
        worklist.push(7);
        worklist.push(2);
        worklist.push(5);
        worklist.push(2);
        worklist.push(0);

        assertAll(
                () -> assertThat(worklist.pop()).isZero(),
                () -> assertThat(worklist.pop()).isEqualTo(2),
                () -> assertThat(worklist.pop()).isEqualTo(5),
                () -> assertThat(worklist.pop()).isEqualTo(7),
                () -> assertThat(worklist.pop()).isEqualTo(-1),
                () -> assertThat(worklist.isEmpty()).isTrue());
    }

    @Test
    @DisplayName("a popped priority can be queued again")
    void poppedPriorityCanBeRequeued() {
        final BlockWorklist worklist = new BlockWorklist(2);
        worklist.push(1);
        final int first = worklist.pop();
        worklist.push(1);

        assertAll(
                () -> assertThat(first).isOne(),
                () -> assertThat(worklist.pop()).isOne());
    }

    @Test
    @DisplayName("out-of-range priorities are rejected")
    void rejectsInvalidPriorities() {
        final BlockWorklist worklist = new BlockWorklist(2);

        assertAll(
                () -> assertThatIndexOutOfBoundsException().isThrownBy(() -> worklist.push(-1)),
                () -> assertThatIndexOutOfBoundsException().isThrownBy(() -> worklist.push(2)));
    }

    @Test
    @DisplayName("ten thousand shuffled priorities pop in sorted order")
    void ordersLargeShuffledInput() {
        final int count = 10_000;
        final ArrayList<Integer> priorities = new ArrayList<>(count);
        for (int priority = 0; priority < count; priority++) {
            priorities.add(priority);
        }
        Collections.shuffle(priorities, new Random(0xA37E12L));
        final BlockWorklist worklist = new BlockWorklist(count);
        for (final int priority : priorities) {
            worklist.push(priority);
        }
        final ArrayList<Integer> actual = new ArrayList<>(count);
        while (!worklist.isEmpty()) {
            actual.add(worklist.pop());
        }

        assertThat(actual).containsExactlyElementsOf(List.copyOf(
                java.util.stream.IntStream.range(0, count).boxed().toList()));
    }
}
