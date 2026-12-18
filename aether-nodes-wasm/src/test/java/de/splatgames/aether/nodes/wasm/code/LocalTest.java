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

import de.splatgames.aether.nodes.wasm.type.NumType;
import de.splatgames.aether.nodes.wasm.type.ValType;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies local identity, validation and bounded rendering.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class LocalTest {

    @Test
    @DisplayName("retains the index, type and optional debug name")
    void retainsComponents() {
        final Local named = new Local(2, NumType.I32, "x");
        final Local unnamed = new Local(0, NumType.I64, null);

        assertAll(
                () -> assertThat(named.index()).isEqualTo(2),
                () -> assertThat(named.type()).isSameAs(NumType.I32),
                () -> assertThat(named.debugName()).isEqualTo("x"),
                () -> assertThat(named).hasToString("local 2 i32 $x"),
                () -> assertThat(unnamed).hasToString("local 0 i64"));
    }

    @Test
    @DisplayName("rejects negative indices, bottom types and null types")
    void rejectsInvalidComponents() {
        assertAll(
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> new Local(-1, NumType.I32, null))
                        .withMessage("local index must not be negative: -1"),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> new Local(0, ValType.Bottom.INSTANCE, null))
                        .withMessage("bot is not a declarable value type"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> new Local(0, null, null))
                        .withMessage("type"));
    }

    @Test
    @DisplayName("uses identity equality even when every component matches")
    void usesIdentityEquality() {
        final Local first = new Local(0, NumType.I32, "x");
        final Local second = new Local(0, NumType.I32, "x");

        assertAll(
                () -> assertThat(first).isNotSameAs(second),
                () -> assertThat(first).isNotEqualTo(second));
    }
}
