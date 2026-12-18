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

package de.splatgames.aether.nodes.wasm.binary;

import de.splatgames.aether.nodes.source.Span;
import de.splatgames.aether.nodes.wasm.type.IterationOnlyList;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.HashSet;
import java.util.List;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies function-layout validation, offsets and value behavior.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class FunctionLayoutTest {

    @Test
    @DisplayName("copies marks by iteration and converts all offset bases")
    void copiesAndConvertsOffsets() {
        final OffsetMark first = new OffsetMark(1, Span.of(0, 1, 2));
        final OffsetMark second = new OffsetMark(3, Span.of(0, 2, 4));
        final FunctionLayout layout = new FunctionLayout(
                1, "run", 31, 35, new IterationOnlyList<>(List.of(first, second)));

        assertAll(
                () -> assertThat(layout.functionIndex()).isEqualTo(1),
                () -> assertThat(layout.debugName()).isEqualTo("run"),
                () -> assertThat(layout.bodyStart()).isEqualTo(31),
                () -> assertThat(layout.bodyEnd()).isEqualTo(35),
                () -> assertThat(layout.marks()).containsExactly(first, second),
                () -> assertThat(layout.moduleOffset(second)).isEqualTo(34),
                () -> assertThat(layout.codeSectionOffset(second, 29)).isEqualTo(5),
                () -> assertThat(layout).hasToString("FunctionLayout[function 1 $run, body 31..35, marks=2]"),
                () -> assertThatThrownBy(() -> layout.marks().add(first))
                        .isInstanceOf(UnsupportedOperationException.class));
    }

    @Test
    @DisplayName("rejects invalid indices and body ranges")
    void rejectsInvalidRanges() {
        assertAll(
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> new FunctionLayout(-1, "f", 0, 0, List.of()))
                        .withMessage("function index must not be negative: -1"),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> new FunctionLayout(0, "f", -1, 0, List.of()))
                        .withMessage("body start must not be negative: -1"),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> new FunctionLayout(0, "f", 7, 6, List.of()))
                        .withMessage("body end 6 is before body start 7"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> new FunctionLayout(0, null, 0, 0, List.of()))
                        .withMessage("debugName"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> new FunctionLayout(0, "f", 0, 0, null)));
    }

    @Test
    @DisplayName("rejects marks outside the body or in decreasing order")
    void rejectsInvalidMarks() {
        final OffsetMark five = new OffsetMark(5, Span.of(0, 0, 1));
        final OffsetMark seven = new OffsetMark(7, Span.of(0, 1, 2));

        assertAll(
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> new FunctionLayout(0, "f", 10, 14, List.of(five)))
                        .withMessage("mark at body offset 5 lies outside the body of 4 bytes"),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> new FunctionLayout(0, "f", 10, 20, List.of(seven, five)))
                        .withMessage("marks must be ordered by body offset: 5 after 7"));
    }

    @Test
    @DisplayName("rejects an invalid code-section payload base")
    void rejectsInvalidCodeBase() {
        final FunctionLayout layout = new FunctionLayout(0, "f", 31, 35, List.of());
        final OffsetMark mark = new OffsetMark(0, Span.of(0, 0, 0));

        assertAll(
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> layout.codeSectionOffset(mark, -1))
                        .withMessage("code section payload start must not be negative: -1"),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> layout.codeSectionOffset(mark, 32))
                        .withMessage("code section payload start 32 is after body start 31"),
                () -> assertThatNullPointerException().isThrownBy(() -> layout.moduleOffset(null)));
    }

    @Test
    @DisplayName("compares layouts by value and distributes function-index hashes")
    void comparesAndDistributesHashes() {
        final FunctionLayout first = new FunctionLayout(4, "f", 10, 11, List.of());
        final FunctionLayout second = new FunctionLayout(4, "f", 10, 11, List.of());
        final Set<Integer> hashes = new HashSet<>();
        for (int index = 0; index < 1_000; index++) {
            hashes.add(new FunctionLayout(index, "f", 10, 11, List.of()).hashCode());
        }

        assertAll(
                () -> assertThat(first).isEqualTo(second),
                () -> assertThat(first).hasSameHashCodeAs(second),
                () -> assertThat(hashes).hasSize(1_000));
    }
}
