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

import de.splatgames.aether.nodes.wasm.TestHandles;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.HashSet;
import java.util.List;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies the literal deterministic hash vocabulary shared by type records.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class TypeHashesTest {

    @Test
    @DisplayName("value-type families have exact literal hashes")
    void hashesValueFamiliesExactly() {
        assertAll(
                () -> assertThat(TypeHashes.valType(NumType.I32)).isEqualTo(0x10),
                () -> assertThat(TypeHashes.valType(NumType.I64)).isEqualTo(0x11),
                () -> assertThat(TypeHashes.valType(NumType.F32)).isEqualTo(0x12),
                () -> assertThat(TypeHashes.valType(NumType.F64)).isEqualTo(0x13),
                () -> assertThat(TypeHashes.valType(VecType.V128)).isEqualTo(0x20),
                () -> assertThat(TypeHashes.valType(ValType.Bottom.INSTANCE)).isEqualTo(0x30),
                () -> assertThat(TypeHashes.valType(RefType.FUNCREF)).isEqualTo(2_109));
    }

    @Test
    @DisplayName("abstract and indexed heap types use exact formulas")
    void hashesHeapTypesExactly() {
        assertAll(
                () -> assertThat(TypeHashes.heapType(AbsHeapType.NOEXN)).isEqualTo(0x40),
                () -> assertThat(TypeHashes.heapType(AbsHeapType.FUNC)).isEqualTo(0x44),
                () -> assertThat(TypeHashes.heapType(AbsHeapType.EXN)).isEqualTo(0x4B),
                () -> assertThat(TypeHashes.heapType(new HeapType.Indexed(TestHandles.type(2, "t"))))
                        .isEqualTo(1_013_904_242));
    }

    @Test
    @DisplayName("ordered value sequences fold from one with multiplier 31")
    void hashesSequencesExactly() {
        assertAll(
                () -> assertThat(TypeHashes.valTypes(List.of())).isEqualTo(1),
                () -> assertThat(TypeHashes.valTypes(List.of(NumType.I32))).isEqualTo(47),
                () -> assertThat(TypeHashes.valTypes(List.of(NumType.I32, NumType.I64))).isEqualTo(1_474));
    }

    @Test
    @DisplayName("value constants and nullable reference shorthands hash apart")
    void distributesTypeConstants() {
        final Set<Integer> hashes = new HashSet<>();
        for (final NumType type : NumType.values()) {
            hashes.add(TypeHashes.valType(type));
        }
        hashes.add(TypeHashes.valType(VecType.V128));
        hashes.add(TypeHashes.valType(ValType.Bottom.INSTANCE));
        hashes.add(TypeHashes.valType(RefType.FUNCREF));
        hashes.add(TypeHashes.valType(RefType.EXTERNREF));
        hashes.add(TypeHashes.valType(RefType.EXNREF));
        hashes.add(TypeHashes.valType(RefType.ANYREF));
        hashes.add(TypeHashes.valType(RefType.EQREF));
        hashes.add(TypeHashes.valType(RefType.I31REF));
        hashes.add(TypeHashes.valType(RefType.STRUCTREF));
        hashes.add(TypeHashes.valType(RefType.ARRAYREF));
        hashes.add(TypeHashes.valType(RefType.NULLREF));
        hashes.add(TypeHashes.valType(RefType.NULLFUNCREF));
        hashes.add(TypeHashes.valType(RefType.NULLEXTERNREF));
        hashes.add(TypeHashes.valType(RefType.NULLEXNREF));

        assertThat(hashes).hasSize(18);
    }
}
