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

package de.splatgames.aether.nodes.wasm.code;

import de.splatgames.aether.nodes.wasm.type.AbsHeapType;
import de.splatgames.aether.nodes.wasm.type.NumType;
import de.splatgames.aether.nodes.wasm.type.RefType;
import de.splatgames.aether.nodes.wasm.type.ValType;
import de.splatgames.aether.nodes.wasm.type.VecType;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.HashSet;
import java.util.List;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies the closed block-type value model and deterministic hashing.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class BlockTypeTest {

    @Test
    @DisplayName("reuses the empty block type and renders every resolved form")
    void createsEmptyAndSingleTypes() {
        final BlockType first = BlockType.empty();
        final BlockType second = BlockType.empty();
        final BlockType single = BlockType.of(NumType.I32);

        assertAll(
                () -> assertThat(first).isSameAs(second),
                () -> assertThat(first).hasToString("(empty)"),
                () -> assertThat(single).isEqualTo(new BlockType.Single(NumType.I32)),
                () -> assertThat(single).hasToString("(result i32)"));
    }

    @Test
    @DisplayName("rejects null and bottom block result types")
    void rejectsInvalidTypes() {
        assertAll(
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> new BlockType.Single(null))
                        .withMessage("type"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> new BlockType.Typed(null))
                        .withMessage("type"),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> BlockType.of(ValType.Bottom.INSTANCE))
                        .withMessage("bot is not a valid block result type"));
    }

    @Test
    @DisplayName("hashes representative single-result types without enum identity")
    void hashesSingleResultTypesDeterministically() {
        final List<ValType> types = List.of(
                NumType.I32,
                NumType.I64,
                NumType.F32,
                NumType.F64,
                VecType.V128,
                RefType.FUNCREF,
                RefType.EXTERNREF,
                new RefType(false, AbsHeapType.FUNC));
        final Set<Integer> hashes = new HashSet<>();
        for (final ValType type : types) {
            hashes.add(BlockType.of(type).hashCode());
        }

        assertAll(
                () -> assertThat(BlockType.of(NumType.I32).hashCode()).isEqualTo(0x10),
                () -> assertThat(hashes).hasSize(types.size()),
                () -> assertThat(BlockType.of(RefType.FUNCREF).hashCode())
                        .isEqualTo(BlockType.of(new RefType(true, AbsHeapType.FUNC)).hashCode()));
    }
}
