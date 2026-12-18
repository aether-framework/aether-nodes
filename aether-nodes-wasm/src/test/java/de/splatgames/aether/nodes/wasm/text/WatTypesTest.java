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

package de.splatgames.aether.nodes.wasm.text;

import de.splatgames.aether.nodes.wasm.handle.TypeHandle;
import de.splatgames.aether.nodes.wasm.feature.WasmFeatures;
import de.splatgames.aether.nodes.wasm.WasmModuleBuilder;
import de.splatgames.aether.nodes.wasm.decode.module.DecodedModule;
import de.splatgames.aether.nodes.wasm.decode.WasmReader;
import de.splatgames.aether.nodes.wasm.testing.UncheckedModuleWriter;
import de.splatgames.aether.nodes.wasm.type.AbsHeapType;
import de.splatgames.aether.nodes.wasm.type.AddressType;
import de.splatgames.aether.nodes.wasm.type.ArrayType;
import de.splatgames.aether.nodes.wasm.type.FieldType;
import de.splatgames.aether.nodes.wasm.type.FuncType;
import de.splatgames.aether.nodes.wasm.type.HeapType;
import de.splatgames.aether.nodes.wasm.type.Limits;
import de.splatgames.aether.nodes.wasm.type.Mutability;
import de.splatgames.aether.nodes.wasm.type.NumType;
import de.splatgames.aether.nodes.wasm.type.PackedType;
import de.splatgames.aether.nodes.wasm.type.RefType;
import de.splatgames.aether.nodes.wasm.type.StorageType;
import de.splatgames.aether.nodes.wasm.type.StructType;
import de.splatgames.aether.nodes.wasm.type.VecType;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies finite WebAssembly type text rendering.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class WatTypesTest {

    @Test
    @DisplayName("renders every numeric and vector value type")
    void rendersPrimitiveValues() {
        final DecodedModule module = emptyModule();
        final String[] identifiers = new String[0];

        assertAll(
                () -> assertThat(WatTypes.value(NumType.I32, module, identifiers)).isEqualTo("i32"),
                () -> assertThat(WatTypes.value(NumType.I64, module, identifiers)).isEqualTo("i64"),
                () -> assertThat(WatTypes.value(NumType.F32, module, identifiers)).isEqualTo("f32"),
                () -> assertThat(WatTypes.value(NumType.F64, module, identifiers)).isEqualTo("f64"),
                () -> assertThat(WatTypes.value(VecType.V128, module, identifiers)).isEqualTo("v128"));
    }

    @Test
    @DisplayName("renders every nullable abstract shorthand and explicit reference form")
    void rendersReferences() {
        final DecodedModule module = emptyModule();
        final String[] identifiers = new String[0];
        final List<AbsHeapType> types = List.of(
                AbsHeapType.FUNC, AbsHeapType.EXTERN, AbsHeapType.ANY, AbsHeapType.EQ,
                AbsHeapType.I31, AbsHeapType.STRUCT, AbsHeapType.ARRAY, AbsHeapType.NONE,
                AbsHeapType.NOFUNC, AbsHeapType.NOEXTERN, AbsHeapType.EXN, AbsHeapType.NOEXN);
        final List<String> expected = List.of(
                "funcref", "externref", "anyref", "eqref", "i31ref", "structref",
                "arrayref", "nullref", "nullfuncref", "nullexternref", "exnref", "nullexnref");

        for (int index = 0; index < types.size(); index++) {
            assertThat(WatTypes.reference(new RefType(true, types.get(index)), module, identifiers))
                    .isEqualTo(expected.get(index));
        }
        assertAll(
                () -> assertThat(WatTypes.reference(
                        new RefType(false, AbsHeapType.FUNC), module, identifiers))
                        .isEqualTo("(ref func)"),
                () -> assertThat(WatTypes.reference(
                        new RefType(false, AbsHeapType.ANY), module, identifiers))
                        .isEqualTo("(ref any)"));
    }

    @Test
    @DisplayName("renders indexed references numerically or through an identifier")
    void rendersIndexedReferences() {
        final WasmModuleBuilder builder = WasmModuleBuilder.create();
        builder.recGroup(group -> {
            final TypeHandle handle = group.reserve("n");
            group.define(handle, true, List.of(), new StructType(List.of()));
        });
        final DecodedModule module = decode(builder);
        final HeapType.Indexed indexed = new HeapType.Indexed(module.types().getFirst().handle());

        assertAll(
                () -> assertThat(WatTypes.reference(
                        new RefType(true, indexed), module, new String[1]))
                        .isEqualTo("(ref null 0)"),
                () -> assertThat(WatTypes.reference(
                        new RefType(false, indexed), module, new String[]{"$n"}))
                        .isEqualTo("(ref $n)"),
                () -> assertThat(WatTypes.typeReference(4_294_967_295L, new String[0]))
                        .isEqualTo("4294967295"));
    }

    @Test
    @DisplayName("renders function, structure and array composites")
    void rendersComposites() {
        final DecodedModule module = emptyModule();
        final String[] identifiers = new String[0];
        final StructType structure = new StructType(List.of(
                new FieldType(new StorageType.Value(NumType.I32), Mutability.CONST),
                new FieldType(new StorageType.Packed(PackedType.I8), Mutability.VAR)));
        final ArrayType array = new ArrayType(
                new FieldType(new StorageType.Packed(PackedType.I16), Mutability.VAR));

        assertAll(
                () -> assertThat(WatTypes.function(
                        FuncType.of(List.of(NumType.I32, NumType.I64), List.of(NumType.F32)),
                        module,
                        identifiers)).isEqualTo("(func (param i32 i64) (result f32))"),
                () -> assertThat(WatTypes.function(FuncType.empty(), module, identifiers))
                        .isEqualTo("(func)"),
                () -> assertThat(WatTypes.composite(structure, module, identifiers))
                        .isEqualTo("(struct (field i32) (field (mut i8)))"),
                () -> assertThat(WatTypes.composite(array, module, identifiers))
                        .isEqualTo("(array (mut i16))"));
    }

    @Test
    @DisplayName("renders subtype wrappers and supertypes")
    void rendersSubtypes() {
        final WasmModuleBuilder builder = WasmModuleBuilder.create();
        builder.recGroup(group -> {
            final TypeHandle base = group.reserve("base");
            final TypeHandle child = group.reserve("child");
            group.define(base, false, List.of(), new StructType(List.of()));
            group.define(child, true, List.of(base), new StructType(List.of()));
        });
        final DecodedModule module = decode(builder);
        final String[] identifiers = {"$base", "$child"};

        assertAll(
                () -> assertThat(WatTypes.defined(module.types().get(0), module, identifiers))
                        .isEqualTo("(sub (struct))"),
                () -> assertThat(WatTypes.defined(module.types().get(1), module, identifiers))
                        .isEqualTo("(sub final $base (struct))"));
    }

    @Test
    @DisplayName("renders unsigned limits with optional maximum and address width")
    void rendersLimits() {
        assertAll(
                () -> assertThat(WatTypes.limits(Limits.of(1))).isEqualTo("1"),
                () -> assertThat(WatTypes.limits(Limits.of(1, 2))).isEqualTo("1 2"),
                () -> assertThat(WatTypes.limits(Limits.of(AddressType.I64, 0, -1L)))
                        .isEqualTo("i64 0 18446744073709551615"));
    }

    /**
     * Decodes an empty module for type methods that require an owner.
     *
     * @return empty decoded module
     */
    @NotNull
    private static DecodedModule emptyModule() {
        final byte[] bytes = UncheckedModuleWriter.create().toBytes();
        return WasmReader.read(bytes, WasmFeatures.wasm3()).moduleOrThrow();
    }

    /**
     * Builds and decodes a module.
     *
     * @param builder source builder
     * @return decoded module
     */
    @NotNull
    private static DecodedModule decode(@NotNull final WasmModuleBuilder builder) {
        return WasmReader.read(builder.build().bytes(), WasmFeatures.wasm3()).moduleOrThrow();
    }
}
