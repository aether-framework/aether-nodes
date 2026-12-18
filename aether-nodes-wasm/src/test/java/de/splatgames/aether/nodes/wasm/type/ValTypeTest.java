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

package de.splatgames.aether.nodes.wasm.type;

import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies defaultability and exhaustive matching across the frozen value-type hierarchy.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class ValTypeTest {

    @Test
    @DisplayName("numeric and vector values are defaultable")
    void marksNumericAndVectorTypesDefaultable() {
        assertAll(
                () -> assertThat(NumType.I32.isDefaultable()).isTrue(),
                () -> assertThat(NumType.I64.isDefaultable()).isTrue(),
                () -> assertThat(NumType.F32.isDefaultable()).isTrue(),
                () -> assertThat(NumType.F64.isDefaultable()).isTrue(),
                () -> assertThat(VecType.V128.isDefaultable()).isTrue());
    }

    @Test
    @DisplayName("only nullable references are defaultable")
    void derivesReferenceDefaultabilityFromNullability() {
        assertAll(
                () -> assertThat(RefType.FUNCREF.isDefaultable()).isTrue(),
                () -> assertThat(new RefType(false, AbsHeapType.FUNC).isDefaultable()).isFalse());
    }

    @Test
    @DisplayName("bottom is stack-only, non-defaultable and textually bounded")
    void describesBottom() {
        assertAll(
                () -> assertThat(ValType.Bottom.INSTANCE.isDefaultable()).isFalse(),
                () -> assertThat(ValType.Bottom.INSTANCE.toString()).isEqualTo("bot"));
    }

    @Test
    @DisplayName("the sealed value hierarchy is exhaustively matchable")
    void isExhaustivelyMatchable() {
        assertAll(
                () -> assertThat(family(NumType.I32)).isEqualTo("number"),
                () -> assertThat(family(VecType.V128)).isEqualTo("vector"),
                () -> assertThat(family(RefType.FUNCREF)).isEqualTo("reference"),
                () -> assertThat(family(ValType.Bottom.INSTANCE)).isEqualTo("bottom"));
    }

    /**
     * Exhaustively names each frozen value-type family without a default branch.
     *
     * @param type the value type
     * @return the family name
     */
    @NotNull
    private static String family(@NotNull final ValType type) {
        return switch (type) {
            case NumType _ -> "number";
            case VecType _ -> "vector";
            case RefType _ -> "reference";
            case ValType.Bottom _ -> "bottom";
        };
    }
}
