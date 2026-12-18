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

package de.splatgames.aether.nodes.wasm;

import de.splatgames.aether.nodes.wasm.code.Local;
import de.splatgames.aether.nodes.wasm.handle.FuncHandle;
import de.splatgames.aether.nodes.wasm.handle.TypeHandle;
import de.splatgames.aether.nodes.wasm.type.ArrayType;
import de.splatgames.aether.nodes.wasm.type.CompositeType;
import de.splatgames.aether.nodes.wasm.type.FieldType;
import de.splatgames.aether.nodes.wasm.type.FuncType;
import de.splatgames.aether.nodes.wasm.type.HeapType;
import de.splatgames.aether.nodes.wasm.type.Mutability;
import de.splatgames.aether.nodes.wasm.type.NumType;
import de.splatgames.aether.nodes.wasm.type.PackedType;
import de.splatgames.aether.nodes.wasm.type.RefType;
import de.splatgames.aether.nodes.wasm.type.StorageType;
import de.splatgames.aether.nodes.wasm.type.StructType;
import de.splatgames.aether.nodes.wasm.type.ValType;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Executes representative structure, array, i31 and recursive-vtable programs with Chicory.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class GcExecutionTest {

    @Test
    @DisplayName("increments a mutable structure field from 41 to 42")
    void incrementsStructureField() {
        final WasmModuleBuilder module = WasmModuleBuilder.create();
        final TypeHandle counter = define(
                module,
                "counter",
                new StructType(List.of(valueField(NumType.I32, Mutability.VAR))));
        final RefType counterReference = new RefType(false, new HeapType.Indexed(counter));
        final FuncHandle increment = module.function(
                "increment",
                FuncType.of(List.of(), List.of(NumType.I32)),
                code -> {
                    final Local local = code.newLocal(counterReference, "counter");
                    code.i32Const(41).structNew(counter).localSet(local);
                    code.localGet(local);
                    code.localGet(local).structGet(counter, 0).i32Const(1).i32Add();
                    code.structSet(counter, 0);
                    code.localGet(local).structGet(counter, 0);
                });
        module.exportFunction("increment", increment);

        assertThat(ChicoryOracle.run(module.build().bytes(), "increment")).containsExactly(42L);
    }

    @Test
    @DisplayName("truncates a mutable packed array assignment before signed access")
    void truncatesPackedArrayElement() {
        final WasmModuleBuilder module = WasmModuleBuilder.create();
        final TypeHandle bytes = define(
                module,
                "bytes",
                new ArrayType(packedField(PackedType.I8, Mutability.VAR)));
        final RefType arrayReference = new RefType(false, new HeapType.Indexed(bytes));
        final FuncHandle update = module.function(
                "update",
                FuncType.of(List.of(), List.of(NumType.I32)),
                code -> {
                    final Local local = code.newLocal(arrayReference, "bytes");
                    code.i32Const(1).arrayNewDefault(bytes).localSet(local);
                    code.localGet(local).i32Const(0).i32Const(263).arraySet(bytes);
                    code.localGet(local).i32Const(0).arrayGet(bytes, true);
                });
        module.exportFunction("update", update);

        assertThat(ChicoryOracle.run(module.build().bytes(), "update")).containsExactly(7L);
    }

    @Test
    @DisplayName("extracts signed and unsigned payloads from the same i31 reference")
    void extractsI31Payloads() {
        final WasmModuleBuilder module = WasmModuleBuilder.create();
        final FuncHandle extract = module.function(
                "extract",
                FuncType.of(List.of(), List.of(NumType.I32, NumType.I32)),
                code -> code.i32Const(-5)
                        .refI31()
                        .i31Get(true)
                        .i32Const(-5)
                        .refI31()
                        .i31Get(false));
        module.exportFunction("extract", extract);

        assertThat(ChicoryOracle.run(module.build().bytes(), "extract"))
                .containsExactly(-5L, 2_147_483_643L);
    }

    @Test
    @DisplayName("dispatches through a mutually recursive object vtable")
    void dispatchesThroughRecursiveVtable() {
        final WasmModuleBuilder module = WasmModuleBuilder.create();
        final List<TypeHandle> types = module.recGroup(group -> {
            final TypeHandle object = group.reserve("object");
            final TypeHandle vtable = group.reserve("vtable");
            final TypeHandle method = group.reserve("method");
            group.define(object, false, List.of(), new StructType(List.of(valueField(
                    new RefType(false, new HeapType.Indexed(vtable)), Mutability.CONST))));
            group.define(vtable, false, List.of(), new StructType(List.of(valueField(
                    new RefType(false, new HeapType.Indexed(method)), Mutability.CONST))));
            group.define(method, true, List.of(), FuncType.of(
                    List.of(new RefType(false, new HeapType.Indexed(object))),
                    List.of(NumType.I32)));
        });
        final TypeHandle object = types.get(0);
        final TypeHandle vtable = types.get(1);
        final TypeHandle method = types.get(2);
        final FuncHandle implementation = module.function(
                "implementation",
                method,
                code -> code.localGet(code.param(0)).drop().i32Const(7));
        final RefType objectReference = new RefType(false, new HeapType.Indexed(object));
        final FuncHandle dispatch = module.function(
                "dispatch",
                FuncType.of(List.of(), List.of(NumType.I32)),
                code -> {
                    final Local receiver = code.newLocal(objectReference, "receiver");
                    code.refFunc(implementation).structNew(vtable).structNew(object).localSet(receiver);
                    code.localGet(receiver);
                    code.localGet(receiver).structGet(object, 0).structGet(vtable, 0);
                    code.callRef(method);
                });
        module.exportFunction("dispatch", dispatch);

        assertThat(ChicoryOracle.run(module.build().bytes(), "dispatch")).containsExactly(7L);
    }

    /**
     * Defines one final singleton composite.
     *
     * @param module destination module
     * @param name diagnostic type name
     * @param composite structure or array definition
     * @return committed type handle
     */
    @NotNull
    private static TypeHandle define(@NotNull final WasmModuleBuilder module,
            @NotNull final String name,
            @NotNull final CompositeType composite) {
        return module.recGroup(group -> {
            final TypeHandle handle = group.reserve(name);
            group.define(handle, true, List.of(), composite);
        }).getFirst();
    }

    /**
     * Creates value storage for an aggregate field.
     *
     * @param type unpacked value type
     * @param mutability field mutability
     * @return aggregate field
     */
    @NotNull
    private static FieldType valueField(@NotNull final ValType type,
            @NotNull final Mutability mutability) {
        return new FieldType(new StorageType.Value(type), mutability);
    }

    /**
     * Creates packed storage for an aggregate field.
     *
     * @param type packed integer width
     * @param mutability field mutability
     * @return aggregate field
     */
    @NotNull
    private static FieldType packedField(@NotNull final PackedType type,
            @NotNull final Mutability mutability) {
        return new FieldType(new StorageType.Packed(type), mutability);
    }
}
