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
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies memory, table and global type contracts that span the shared value records.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class ExternalTypesTest {

    @Test
    @DisplayName("memory types render both address widths and bounded limits")
    void rendersMemoryTypes() {
        assertAll(
                () -> assertThat(new MemoryType(Limits.of(1, 2)).toString())
                        .isEqualTo("(memory i32 1 2)"),
                () -> assertThat(new MemoryType(Limits.of(AddressType.I64, 0)).toString())
                        .isEqualTo("(memory i64 0)"),
                () -> assertThat(new MemoryType(Limits.of(1)).hashCode())
                        .isEqualTo(Limits.of(1).hashCode()));
    }

    @Test
    @DisplayName("table types render limits before their element reference")
    void rendersTableTypes() {
        final RefType indexed = new RefType(false, new HeapType.Indexed(TestHandles.type(1, "t")));

        assertAll(
                () -> assertThat(new TableType(RefType.FUNCREF, Limits.of(1)).toString())
                        .isEqualTo("(table i32 1 funcref)"),
                () -> assertThat(new TableType(indexed, Limits.of(AddressType.I64, 0, 10)).toString())
                        .isEqualTo("(table i64 0 10 (ref $t))"));
    }

    @Test
    @DisplayName("global types render constant and mutable values and pin their hash")
    void rendersGlobalTypes() {
        final GlobalType constant = new GlobalType(NumType.I32, Mutability.CONST);
        final GlobalType variable = new GlobalType(NumType.I32, Mutability.VAR);

        assertAll(
                () -> assertThat(constant.toString()).isEqualTo("i32"),
                () -> assertThat(variable.toString()).isEqualTo("(mut i32)"),
                () -> assertThat(variable.hashCode()).isEqualTo(497),
                () -> assertThat(variable).isEqualTo(new GlobalType(NumType.I32, Mutability.VAR)),
                () -> assertThat(variable).isNotEqualTo(constant));
    }

    @Test
    @DisplayName("external type hashes distribute across limits and value variations")
    void distributesHashesAcrossStructuralShapes() {
        final List<MemoryType> memories = new ArrayList<>();
        final List<TableType> tables = new ArrayList<>();
        for (int limit = 0; limit < 100; limit++) {
            memories.add(new MemoryType(Limits.of(limit)));
            tables.add(new TableType(RefType.FUNCREF, Limits.of(limit)));
        }
        final List<GlobalType> globals = new ArrayList<>();
        final List<ValType> values = List.of(
                NumType.I32,
                NumType.I64,
                NumType.F32,
                NumType.F64,
                VecType.V128,
                RefType.FUNCREF);
        for (final ValType value : values) {
            for (final Mutability mutability : Mutability.values()) {
                globals.add(new GlobalType(value, mutability));
            }
        }

        assertAll(
                () -> assertDistinctHashes(memories),
                () -> assertDistinctHashes(tables),
                () -> assertDistinctHashes(globals));
    }

    @Test
    @DisplayName("global types reject the stack-only bottom marker")
    void rejectsBottomGlobalType() {
        assertThatIllegalArgumentException()
                .isThrownBy(() -> new GlobalType(ValType.Bottom.INSTANCE, Mutability.CONST))
                .withMessage("global type is the stack-only bottom type");
    }

    /**
     * Asserts that a deliberately varied value shape does not share any hash values.
     *
     * @param values the values that must have distinct hashes
     */
    private static void assertDistinctHashes(@NotNull final List<?> values) {
        final Set<Integer> hashes = new HashSet<>();
        for (final Object value : values) {
            hashes.add(value.hashCode());
        }
        assertThat(hashes).hasSize(values.size());
    }

    @Test
    @DisplayName("external type records reject null components")
    @SuppressWarnings("NullAway")
    void rejectsNulls() {
        assertAll(
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> new MemoryType(null))
                        .withMessage("limits"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> new TableType(null, Limits.of(1)))
                        .withMessage("element"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> new TableType(RefType.FUNCREF, null))
                        .withMessage("limits"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> new GlobalType(null, Mutability.CONST))
                        .withMessage("type"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> new GlobalType(NumType.I32, null))
                        .withMessage("mutability"));
    }
}
