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

package de.splatgames.aether.nodes.wasm.decode;

import de.splatgames.aether.nodes.wasm.WasmBuildException;
import de.splatgames.aether.nodes.wasm.WasmCodes;
import de.splatgames.aether.nodes.wasm.WasmModuleBuilder;
import de.splatgames.aether.nodes.wasm.decode.module.DecodedModule;
import de.splatgames.aether.nodes.wasm.decode.module.DecodedType;
import de.splatgames.aether.nodes.wasm.feature.WasmFeatures;
import de.splatgames.aether.nodes.wasm.handle.TypeHandle;
import de.splatgames.aether.nodes.wasm.type.ArrayType;
import de.splatgames.aether.nodes.wasm.type.FieldType;
import de.splatgames.aether.nodes.wasm.type.FuncType;
import de.splatgames.aether.nodes.wasm.type.HeapType;
import de.splatgames.aether.nodes.wasm.type.Mutability;
import de.splatgames.aether.nodes.wasm.type.NumType;
import de.splatgames.aether.nodes.wasm.type.PackedType;
import de.splatgames.aether.nodes.wasm.type.RefType;
import de.splatgames.aether.nodes.wasm.type.StorageType;
import de.splatgames.aether.nodes.wasm.type.StructType;
import de.splatgames.aether.nodes.wasm.type.VecType;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;

import static de.splatgames.aether.nodes.wasm.decode.WastBinaryModules.bytes;
import static de.splatgames.aether.nodes.wasm.decode.WastBinaryModules.module;
import static de.splatgames.aether.nodes.wasm.decode.WastBinaryModules.section;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies decoded function, GC, reference and indexed type forms.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class TypeSectionDecodingTest {

    @Test
    @DisplayName("function, structure, array, subtype and recursion-group forms retain literal values")
    void decodesCompositeAndRecursionTypes() {
        final byte[] typePayload = bytes(
                2,
                0x60, 2, 0x7F, 0x7E, 1, 0x7D,
                0x4E, 2,
                0x50, 1, 0, 0x5F, 2, 0x78, 0, 0x7F, 1,
                0x4F, 1, 1, 0x5E, 0x77, 0);
        final DecodedModule decoded = WasmReader.read(
                module(section(1, typePayload)), WasmFeatures.wasm3()).moduleOrThrow();
        final DecodedType function = decoded.types().get(0);
        final DecodedType structure = decoded.types().get(1);
        final DecodedType array = decoded.types().get(2);

        assertAll(
                () -> assertThat(decoded.recGroups()).hasSize(2),
                () -> assertThat(decoded.recGroups().get(0).firstTypeIndex()).isZero(),
                () -> assertThat(decoded.recGroups().get(0).types()).containsExactly(function),
                () -> assertThat(decoded.recGroups().get(1).firstTypeIndex()).isEqualTo(1),
                () -> assertThat(decoded.recGroups().get(1).types()).containsExactly(structure, array),
                () -> assertThat(function.index()).isZero(),
                () -> assertThat(function.isFinal()).isTrue(),
                () -> assertThat(function.supertypes()).isEmpty(),
                () -> assertThat(function.composite()).isEqualTo(
                        FuncType.of(List.of(NumType.I32, NumType.I64), List.of(NumType.F32))),
                () -> assertThat(structure.isFinal()).isFalse(),
                () -> assertThat(structure.supertypes()).containsExactly(function.handle()),
                () -> assertThat(structure.composite()).isEqualTo(new StructType(List.of(
                        new FieldType(new StorageType.Packed(PackedType.I8), Mutability.CONST),
                        new FieldType(new StorageType.Value(NumType.I32), Mutability.VAR)))),
                () -> assertThat(array.isFinal()).isTrue(),
                () -> assertThat(array.supertypes()).containsExactly(structure.handle()),
                () -> assertThat(array.composite()).isEqualTo(new ArrayType(
                        new FieldType(new StorageType.Packed(PackedType.I16), Mutability.CONST))),
                () -> assertThat(decoded.typeIndex(function.handle())).isZero(),
                () -> assertThat(decoded.typeIndex(array.handle())).isEqualTo(2));
    }

    @Test
    @DisplayName("forward and undefined type references share decoder-owned handles")
    void internsForwardAndUndefinedReferences() {
        final byte[] payload = bytes(
                3,
                0x60, 1, 0x63, 1, 0,
                0x60, 0, 0,
                0x60, 1, 0x63, 0xE8, 0x07, 0);
        final DecodedModule decoded = WasmReader.read(
                module(section(1, payload)), WasmFeatures.wasm3()).moduleOrThrow();
        final FuncType first = (FuncType) decoded.types().get(0).composite();
        final FuncType third = (FuncType) decoded.types().get(2).composite();
        final HeapType.Indexed forward = (HeapType.Indexed) ((RefType) first.params().getFirst()).heapType();
        final HeapType.Indexed undefined = (HeapType.Indexed) ((RefType) third.params().getFirst()).heapType();
        final DecodedModule other = WasmReader.read(
                module(section(1, bytes(1, 0x60, 0, 0))), WasmFeatures.wasm3()).moduleOrThrow();
        final TypeHandle builderHandle = WasmModuleBuilder.create().functionType(FuncType.empty());

        assertAll(
                () -> assertThat(forward.type()).isSameAs(decoded.types().get(1).handle()),
                () -> assertThat(decoded.typeIndex(forward.type())).isEqualTo(1),
                () -> assertThat(decoded.typeIndex(undefined.type())).isEqualTo(1_000),
                () -> assertThat(decoded.typeIndex(other.types().getFirst().handle())).isEqualTo(-1),
                () -> assertThat(decoded.typeIndex(builderHandle)).isEqualTo(-1),
                () -> assertThatNullPointerException().isThrownBy(() -> decoded.typeIndex(null))
                        .withMessage("handle"));
    }

    @Test
    @DisplayName("a module builder rejects decoded type ownership")
    void builderRejectsDecodedHandle() {
        final DecodedModule decoded = WasmReader.read(
                module(section(1, bytes(1, 0x60, 0, 0))), WasmFeatures.wasm3()).moduleOrThrow();
        final RefType decodedReference = new RefType(
                true,
                new HeapType.Indexed(decoded.types().getFirst().handle()));
        final WasmModuleBuilder builder = WasmModuleBuilder.create();

        assertThatThrownBy(() -> builder.functionType(FuncType.of(List.of(decodedReference), List.of())))
                .isInstanceOf(WasmBuildException.class)
                .hasMessageContaining("another WasmModuleBuilder");
    }

    @Test
    @DisplayName("encoding-level type features are required at the introducing byte")
    void enforcesTypeFeatureGates() {
        final DecodeResult vector = WasmReader.read(
                module(section(1, bytes(1, 0x60, 1, 0x7B, 0))), WasmFeatures.wasm1());
        final DecodeResult reference = WasmReader.read(
                module(section(1, bytes(1, 0x60, 1, 0x70, 0))), WasmFeatures.wasm1());
        final DecodeResult recursion = WasmReader.read(
                module(section(1, bytes(1, 0x4E, 1, 0x60, 0, 0))), WasmFeatures.wasm2());
        final DecodeResult indexedReference = WasmReader.read(
                module(section(1, bytes(1, 0x60, 1, 0x63, 0, 0))), WasmFeatures.wasm2());

        assertAll(
                () -> assertThat(vector.findError()).extracting(WasmProblem::code)
                        .isEqualTo(WasmCodes.FEATURE_REQUIRED),
                () -> assertThat(vector.findError().message()).contains("value type v128", "SIMD"),
                () -> assertThat(reference.findError()).extracting(WasmProblem::code)
                        .isEqualTo(WasmCodes.FEATURE_REQUIRED),
                () -> assertThat(reference.findError().message()).contains("REFERENCE_TYPES"),
                () -> assertThat(recursion.findError()).extracting(WasmProblem::code)
                        .isEqualTo(WasmCodes.FEATURE_REQUIRED),
                () -> assertThat(recursion.findError().message()).contains("recursion group", "GC"),
                () -> assertThat(indexedReference.findError()).extracting(WasmProblem::code)
                        .isEqualTo(WasmCodes.FEATURE_REQUIRED),
                () -> assertThat(indexedReference.findError().message()).contains("FUNCTION_REFERENCES"));
    }

    @Test
    @DisplayName("malformed composite, packed-value and mutability bytes are decoder errors")
    void rejectsMalformedTypeBytes() {
        final DecodeResult composite = WasmReader.read(
                module(section(1, bytes(1, 0x61))), WasmFeatures.wasm3());
        final DecodeResult packedValue = WasmReader.read(
                module(section(1, bytes(1, 0x60, 1, 0x78, 0))), WasmFeatures.wasm3());
        final DecodeResult mutability = WasmReader.read(
                module(section(1, bytes(1, 0x5F, 1, 0x7F, 2))), WasmFeatures.wasm3());

        assertAll(
                () -> assertThat(composite.findError().message()).contains("malformed composite type 0x61"),
                () -> assertThat(packedValue.findError().message()).contains("malformed value type 0x78"),
                () -> assertThat(mutability.findError().message()).contains("malformed mutability 0x02"));
    }

    @Test
    @DisplayName("all scalar and vector value types decode to their literal shared values")
    void decodesEveryNonReferenceValueType() {
        final DecodedModule decoded = WasmReader.read(
                module(section(1, bytes(1, 0x60, 5, 0x7F, 0x7E, 0x7D, 0x7C, 0x7B, 0))),
                WasmFeatures.wasm3()).moduleOrThrow();
        final FuncType function = (FuncType) decoded.types().getFirst().composite();

        assertThat(function.params()).containsExactly(
                NumType.I32, NumType.I64, NumType.F32, NumType.F64, VecType.V128);
    }
}
