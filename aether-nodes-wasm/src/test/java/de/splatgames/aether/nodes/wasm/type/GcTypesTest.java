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

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies experimental GC packed, storage, field and composite value types.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class GcTypesTest {

    @Test
    @DisplayName("packed storage widths expose exact bytes and text")
    void exposesPackedTypes() {
        assertAll(
                () -> assertThat(PackedType.I8.byteCode()).isEqualTo(0x78),
                () -> assertThat(PackedType.I16.byteCode()).isEqualTo(0x77),
                () -> assertThat(PackedType.I8.toString()).isEqualTo("i8"),
                () -> assertThat(PackedType.I16.toString()).isEqualTo("i16"));
    }

    @Test
    @DisplayName("storage values render and hash their contained types")
    void exposesStorageTypes() {
        final StorageType.Value value = new StorageType.Value(NumType.I32);
        final StorageType.Packed packed = new StorageType.Packed(PackedType.I8);

        assertAll(
                () -> assertThat(value.toString()).isEqualTo("i32"),
                () -> assertThat(value.hashCode()).isEqualTo(16),
                () -> assertThat(packed.toString()).isEqualTo("i8"),
                () -> assertThat(packed.hashCode()).isEqualTo(80),
                () -> assertThat(packed).isEqualTo(new StorageType.Packed(PackedType.I8)));
    }

    @Test
    @DisplayName("storage values reject the stack-only bottom marker")
    void rejectsBottomStorage() {
        assertThatIllegalArgumentException()
                .isThrownBy(() -> new StorageType.Value(ValType.Bottom.INSTANCE))
                .withMessage("storage value is the stack-only bottom type");
    }

    @Test
    @DisplayName("field types render mutability and pin deterministic hashes")
    void exposesFieldTypes() {
        final FieldType constant = new FieldType(new StorageType.Value(NumType.I32), Mutability.CONST);
        final FieldType variable = new FieldType(new StorageType.Packed(PackedType.I8), Mutability.VAR);

        assertAll(
                () -> assertThat(constant.toString()).isEqualTo("i32"),
                () -> assertThat(constant.hashCode()).isEqualTo(496),
                () -> assertThat(variable.toString()).isEqualTo("(mut i8)"),
                () -> assertThat(variable.hashCode()).isEqualTo(2_481));
    }

    @Test
    @DisplayName("structure types copy fields and render empty and populated bodies")
    void exposesStructTypes() {
        final FieldType constant = new FieldType(new StorageType.Value(NumType.I32), Mutability.CONST);
        final FieldType variable = new FieldType(new StorageType.Packed(PackedType.I8), Mutability.VAR);
        final List<FieldType> source = new ArrayList<>(List.of(constant, variable));
        final StructType structure = new StructType(source);
        source.clear();

        assertAll(
                () -> assertThat(new StructType(List.of()).toString()).isEqualTo("(struct)"),
                () -> assertThat(structure.fields()).containsExactly(constant, variable),
                () -> assertThat(structure.toString())
                        .isEqualTo("(struct (field i32) (field (mut i8)))"),
                () -> assertThat(structure.hashCode()).isEqualTo(18_818),
                () -> assertThat(structure).isEqualTo(new StructType(List.of(constant, variable))),
                () -> assertThatThrownBy(() -> structure.fields().clear())
                        .isInstanceOf(UnsupportedOperationException.class));
    }

    @Test
    @DisplayName("array types render their field and pin deterministic hashes")
    void exposesArrayTypes() {
        final ArrayType array = new ArrayType(
                new FieldType(new StorageType.Packed(PackedType.I16), Mutability.VAR));

        assertAll(
                () -> assertThat(array.toString()).isEqualTo("(array (mut i16))"),
                () -> assertThat(array.hashCode()).isEqualTo(77_879),
                () -> assertThat(array).isEqualTo(new ArrayType(array.element())));
    }

    @Test
    @DisplayName("GC values distribute hashes across their structural shapes")
    void distributesHashesAcrossStructuralShapes() {
        final List<StorageType.Value> valueStorage = List.of(
                new StorageType.Value(NumType.I32),
                new StorageType.Value(NumType.I64),
                new StorageType.Value(NumType.F32),
                new StorageType.Value(NumType.F64),
                new StorageType.Value(VecType.V128),
                new StorageType.Value(RefType.FUNCREF));
        final List<StorageType.Packed> packedStorage = List.of(
                new StorageType.Packed(PackedType.I8),
                new StorageType.Packed(PackedType.I16));
        final List<StorageType> storage = new ArrayList<>();
        storage.addAll(valueStorage);
        storage.addAll(packedStorage);
        final List<FieldType> fields = new ArrayList<>();
        for (final StorageType entry : storage) {
            for (final Mutability mutability : Mutability.values()) {
                fields.add(new FieldType(entry, mutability));
            }
        }
        final List<ArrayType> arrays = new ArrayList<>();
        for (final FieldType field : fields) {
            arrays.add(new ArrayType(field));
        }
        final List<StructType> structures = new ArrayList<>();
        final FieldType repeated = new FieldType(new StorageType.Value(NumType.I32), Mutability.CONST);
        for (int count = 0; count < 100; count++) {
            final List<FieldType> repeatedFields = new ArrayList<>();
            for (int index = 0; index < count; index++) {
                repeatedFields.add(repeated);
            }
            structures.add(new StructType(repeatedFields));
        }

        assertAll(
                () -> assertDistinctHashes(valueStorage),
                () -> assertDistinctHashes(packedStorage),
                () -> assertDistinctHashes(fields),
                () -> assertDistinctHashes(arrays),
                () -> assertDistinctHashes(structures));
    }

    @Test
    @DisplayName("the composite hierarchy is exhaustively matchable")
    void exhaustivelyMatchesCompositeTypes() {
        assertAll(
                () -> assertThat(compositeName(FuncType.empty())).isEqualTo("func"),
                () -> assertThat(compositeName(new StructType(List.of()))).isEqualTo("struct"),
                () -> assertThat(compositeName(new ArrayType(
                        new FieldType(new StorageType.Packed(PackedType.I8), Mutability.CONST))))
                        .isEqualTo("array"));
    }

    @Test
    @DisplayName("GC value records reject null components")
    @SuppressWarnings("NullAway")
    void rejectsNulls() {
        assertAll(
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> new StorageType.Value(null))
                        .withMessage("type"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> new StorageType.Packed(null))
                        .withMessage("type"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> new FieldType(null, Mutability.CONST))
                        .withMessage("storage"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> new FieldType(new StorageType.Packed(PackedType.I8), null))
                        .withMessage("mutability"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> new StructType(null)),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> new StructType(java.util.Arrays.asList((FieldType) null))),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> new ArrayType(null))
                        .withMessage("element"));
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

    /**
     * Exhaustively names each frozen composite family without a default branch.
     *
     * @param type the composite type
     * @return the family name
     */
    @NotNull
    private static String compositeName(@NotNull final CompositeType type) {
        return switch (type) {
            case FuncType _ -> "func";
            case StructType _ -> "struct";
            case ArrayType _ -> "array";
        };
    }
}
