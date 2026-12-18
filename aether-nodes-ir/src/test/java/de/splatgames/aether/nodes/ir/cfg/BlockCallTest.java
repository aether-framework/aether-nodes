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

package de.splatgames.aether.nodes.ir.cfg;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies immutable block-call value contracts.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class BlockCallTest {

    @Test
    @DisplayName("null targets, lists and arguments are rejected")
    void rejectsNulls() {
        final ArrayList<ValueId> withNull = new ArrayList<>();
        withNull.add(null);
        assertAll(
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> new BlockCall(null, List.of()))
                        .withMessage("target"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> new BlockCall(new BlockId(0), null))
                        .withMessage("arguments"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> new BlockCall(new BlockId(0), withNull)));
    }

    @Test
    @DisplayName("the argument list is defensively copied and unmodifiable")
    void copiesArguments() {
        final ArrayList<ValueId> source = new ArrayList<>(List.of(new ValueId(1)));
        final BlockCall call = new BlockCall(new BlockId(2), source);
        source.add(new ValueId(3));

        assertAll(
                () -> assertThat(call.arguments()).containsExactly(new ValueId(1)),
                () -> assertThatThrownBy(() -> call.arguments().add(new ValueId(4)))
                        .isInstanceOf(UnsupportedOperationException.class),
                () -> assertThat(call).isEqualTo(new BlockCall(new BlockId(2), List.of(new ValueId(1)))));
    }

    @Test
    @DisplayName("targets and argument rows both contribute to hash distribution")
    void hashesDifferingComponentsApart() {
        final Set<Integer> argumentsDiffer = new HashSet<>();
        final Set<Integer> targetsDiffer = new HashSet<>();
        for (int index = 0; index < 256; index++) {
            argumentsDiffer.add(new BlockCall(new BlockId(0), List.of(new ValueId(index))).hashCode());
            targetsDiffer.add(new BlockCall(new BlockId(index), List.of()).hashCode());
        }

        assertAll(
                () -> assertThat(argumentsDiffer).hasSize(256),
                () -> assertThat(targetsDiffer).hasSize(256));
    }

}
