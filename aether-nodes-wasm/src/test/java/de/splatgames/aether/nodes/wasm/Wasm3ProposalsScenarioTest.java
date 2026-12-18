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

import de.splatgames.aether.nodes.wasm.code.MemArg;
import de.splatgames.aether.nodes.wasm.code.MemoryOp;
import de.splatgames.aether.nodes.wasm.feature.WasmFeatures;
import de.splatgames.aether.nodes.wasm.handle.DataHandle;
import de.splatgames.aether.nodes.wasm.handle.FuncHandle;
import de.splatgames.aether.nodes.wasm.handle.GlobalHandle;
import de.splatgames.aether.nodes.wasm.handle.MemoryHandle;
import de.splatgames.aether.nodes.wasm.handle.TableHandle;
import de.splatgames.aether.nodes.wasm.handle.TypeHandle;
import de.splatgames.aether.nodes.wasm.type.AddressType;
import de.splatgames.aether.nodes.wasm.type.FuncType;
import de.splatgames.aether.nodes.wasm.type.GlobalType;
import de.splatgames.aether.nodes.wasm.type.Limits;
import de.splatgames.aether.nodes.wasm.type.MemoryType;
import de.splatgames.aether.nodes.wasm.type.Mutability;
import de.splatgames.aether.nodes.wasm.type.NumType;
import de.splatgames.aether.nodes.wasm.type.RefType;
import de.splatgames.aether.nodes.wasm.type.TableType;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.HexFormat;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatNoException;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Exercises multi-memory, memory64, 64-bit tables and extended constants end to end.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class Wasm3ProposalsScenarioTest {

    /**
     * One-page 32-bit memory used by multi-memory scenarios.
     */
    @NotNull
    private static final MemoryType MEMORY32 = new MemoryType(Limits.of(1));

    @Test
    @DisplayName("copies a scalar value between two memories")
    void copiesBetweenMemories() {
        final WasmModuleBuilder module = WasmModuleBuilder.create();
        final MemoryHandle destination = module.memory("destination", MEMORY32);
        final MemoryHandle source = module.memory("source", MEMORY32);
        final FuncHandle copy = module.function(
                "copy", FuncType.of(List.of(), List.of(NumType.I32)), code -> code
                        .i32Const(0).i32Const(7)
                        .memory(MemoryOp.I32_STORE, source, new MemArg(2, 0))
                        .i32Const(0).i32Const(0).i32Const(4)
                        .memoryCopy(destination, source)
                        .i32Const(0)
                        .memory(MemoryOp.I32_LOAD, destination, new MemArg(2, 0)));
        module.exportFunction("copy", copy);

        final byte[] bytes = module.build().bytes();

        assertAll(
                () -> assertThat(ChicoryOracle.validationError(bytes)).isNull(),
                () -> assertThat(ChicoryOracle.run(bytes, "copy")).containsExactly(7L));
    }

    @Test
    @DisplayName("writes an active data segment into the second memory")
    void writesActiveDataIntoSecondMemory() {
        final WasmModuleBuilder module = WasmModuleBuilder.create();
        module.memory("first", MEMORY32);
        final MemoryHandle second = module.memory("second", MEMORY32);
        module.activeData(
                second,
                offset -> offset.i32Const(0),
                new byte[]{7, 0, 0, 0});
        final FuncHandle load = module.function(
                "load", FuncType.of(List.of(), List.of(NumType.I32)),
                code -> code.i32Const(0)
                        .memory(MemoryOp.I32_LOAD, second, new MemArg(2, 0)));
        module.exportFunction("load", load);

        final byte[] bytes = module.build().bytes();

        assertAll(
                () -> assertThat(hex(bytes)).contains("020141000b0407000000"),
                () -> assertThat(ChicoryOracle.validationError(bytes)).isNull(),
                () -> assertThat(ChicoryOracle.run(bytes, "load")).containsExactly(7L));
    }

    @Test
    @DisplayName("initializes the second memory from passive data")
    void initialisesSecondMemory() {
        final WasmModuleBuilder module = WasmModuleBuilder.create();
        module.memory("first", MEMORY32);
        final MemoryHandle second = module.memory("second", MEMORY32);
        final DataHandle data = module.passiveData(new byte[]{7, 0, 0, 0});
        final FuncHandle initialize = module.function(
                "initialize", FuncType.of(List.of(), List.of(NumType.I32)), code -> code
                        .i32Const(0).i32Const(0).i32Const(4).memoryInit(second, data)
                        .i32Const(0).memory(MemoryOp.I32_LOAD, second, new MemArg(2, 0)));
        module.exportFunction("initialize", initialize);

        final byte[] bytes = module.build().bytes();

        assertAll(
                () -> assertThat(hex(bytes)).contains("fc080001"),
                () -> assertThat(ChicoryOracle.validationError(bytes)).isNull(),
                () -> assertThat(ChicoryOracle.run(bytes, "initialize")).containsExactly(7L));
    }

    @Test
    @DisplayName("requires multi-memory before declaring a second memory")
    void gatesSecondMemory() {
        final WasmModuleBuilder module = WasmModuleBuilder.create(WasmFeatures.wasm2());
        module.memory("first", MEMORY32);

        assertThatThrownBy(() -> module.memory("second", MEMORY32))
                .isInstanceOf(WasmBuildException.class)
                .hasMessageContaining(
                        "a second memory requires the MULTI_MEMORY feature, which is not enabled");
    }

    @Test
    @DisplayName("accepts the maximum unsigned memory64 instruction offset")
    void acceptsMaximumMemory64Offset() {
        final WasmModuleBuilder module = WasmModuleBuilder.create();
        final MemoryHandle memory = module.memory(
                "wide", new MemoryType(Limits.of(AddressType.I64, 0)));
        module.function("load", FuncType.empty(), code -> code.i64Const(0)
                .memory(MemoryOp.I32_LOAD, memory, new MemArg(2, -1L))
                .drop());

        final byte[] bytes = module.build().bytes();

        assertAll(
                () -> assertThat(hex(bytes)).contains("2802ffffffffffffffffff01"),
                () -> assertThat(ChicoryOracle.validationError(bytes)).isNull());
    }

    @Test
    @DisplayName("types active data offsets from a memory64 target")
    void typesMemory64DataOffsets() {
        final WasmModuleBuilder wrong = WasmModuleBuilder.create();
        final MemoryHandle wrongMemory = wrong.memory(
                "wide", new MemoryType(Limits.of(AddressType.I64, 1)));
        assertThatThrownBy(() -> wrong.activeData(
                        wrongMemory, offset -> offset.i32Const(8), new byte[]{1}))
                .isInstanceOf(WasmBuildException.class)
                .hasMessageContaining("must produce exactly one value of type i64");

        final WasmModuleBuilder valid = WasmModuleBuilder.create();
        final MemoryHandle memory = valid.memory(
                "wide", new MemoryType(Limits.of(AddressType.I64, 1)));
        valid.activeData(memory, offset -> offset.i64Const(8), new byte[]{1});
        final byte[] bytes = valid.build().bytes();

        assertAll(
                () -> assertThat(hex(bytes)).contains("42080b0101"),
                () -> assertThat(ChicoryOracle.validationError(bytes)).isNull());
    }

    @Test
    @DisplayName("enforces the 48-bit memory64 page bound inclusively")
    void boundsMemory64Pages() {
        final long maximum = 281_474_976_710_656L;
        final WasmModuleBuilder accepted = WasmModuleBuilder.create();
        accepted.memory("wide", new MemoryType(Limits.of(AddressType.I64, maximum)));

        assertAll(
                () -> assertThatNoException().isThrownBy(accepted::build),
                () -> assertThatThrownBy(() -> WasmModuleBuilder.create().memory(
                                "tooWide",
                                new MemoryType(Limits.of(AddressType.I64, maximum + 1))))
                        .isInstanceOf(WasmBuildException.class)
                        .hasMessageContaining(
                                "above the maximum 281474976710656 pages for a 64-bit memory"));
    }

    @Test
    @DisplayName("uses an i64 destination with i32 source and count for memory64 initialization")
    void initialisesMemory64() {
        final WasmModuleBuilder module = WasmModuleBuilder.create();
        final MemoryHandle memory = module.memory(
                "wide", new MemoryType(Limits.of(AddressType.I64, 1)));
        final DataHandle data = module.passiveData(new byte[]{7});
        module.function("initialize", FuncType.empty(), code -> code
                .i64Const(0).i32Const(0).i32Const(1).memoryInit(memory, data));

        final byte[] bytes = module.build().bytes();

        assertAll(
                () -> assertThat(hex(bytes)).contains("420041004101fc080000"),
                () -> assertThat(ChicoryOracle.validationError(bytes)).isNull());
    }

    @Test
    @DisplayName("types imported 32-bit and defined 64-bit memories independently")
    void typesMixedMemories() {
        final WasmModuleBuilder module = WasmModuleBuilder.create();
        module.importMemory("env", "narrow", MEMORY32);
        final MemoryHandle wide = module.memory(
                "wide", new MemoryType(Limits.of(AddressType.I64, 1)));
        module.function(
                "size", FuncType.of(List.of(), List.of(NumType.I64)),
                code -> code.memorySize(wide));

        final byte[] bytes = module.build().bytes();

        assertAll(
                () -> assertThat(hex(bytes)).contains("3f01"),
                () -> assertThat(ChicoryOracle.validationError(bytes)).isNull());
    }

    @Test
    @DisplayName("uses i64 offsets and indices for a 64-bit table")
    void uses64BitTables() {
        final WasmModuleBuilder module = WasmModuleBuilder.create();
        final FuncType type = FuncType.empty();
        final TypeHandle typeHandle = module.functionType(type);
        final FuncHandle target = module.function("target", type, code -> {
        });
        final TableHandle table = module.table(
                "wide", new TableType(RefType.FUNCREF, Limits.of(AddressType.I64, 2)));
        module.activeElements(table, offset -> offset.i64Const(1), List.of(target));
        module.function("calls", type, code -> code
                .tableSize(table).drop()
                .i64Const(1).callIndirect(table, typeHandle)
                .i64Const(1).returnCallIndirect(table, typeHandle));

        final byte[] bytes = module.build().bytes();

        assertAll(
                () -> assertThat(hex(bytes)).contains("fc1000"),
                () -> assertThat(hex(bytes)).contains("4201110000"),
                () -> assertThat(hex(bytes)).contains("4201130000"),
                () -> assertThat(ChicoryOracle.validationError(bytes)).isNull());
    }

    @Test
    @DisplayName("evaluates extended integer constant expressions")
    void evaluatesExtendedConstants() {
        final WasmModuleBuilder module = WasmModuleBuilder.create();
        final GlobalHandle base = module.global(
                "base",
                new GlobalType(NumType.I32, Mutability.CONST),
                init -> init.i32Const(20));
        final GlobalHandle answer = module.global(
                "answer",
                new GlobalType(NumType.I32, Mutability.CONST),
                init -> init.globalGet(base).i32Const(2).i32Const(11).i32Mul().i32Add());
        module.global(
                "wide",
                new GlobalType(NumType.I64, Mutability.CONST),
                init -> init.i64Const(6).i64Const(7).i64Mul());
        final FuncHandle read = module.function(
                "read", FuncType.of(List.of(), List.of(NumType.I32)),
                code -> code.globalGet(answer));
        module.exportFunction("read", read);

        final byte[] bytes = module.build().bytes();

        assertAll(
                () -> assertThat(hex(bytes)).contains("420642077e0b"),
                () -> assertThat(ChicoryOracle.validationError(bytes)).isNull(),
                () -> assertThat(ChicoryOracle.run(bytes, "read")).containsExactly(42L));
    }

    @Test
    @DisplayName("gates extended constants by feature profile")
    void gatesExtendedConstantsByProfile() {
        final WasmModuleBuilder wasm2 = WasmModuleBuilder.create(WasmFeatures.wasm2());
        assertThatThrownBy(() -> wasm2.global(
                        "sum",
                        new GlobalType(NumType.I32, Mutability.CONST),
                        init -> init.i32Const(1).i32Const(2).i32Add()))
                .isInstanceOf(WasmBuildException.class)
                .hasMessageContaining(
                        "i32.add in the initializer of global $sum requires the EXTENDED_CONST feature");

        final WasmModuleBuilder lime = WasmModuleBuilder.create(WasmFeatures.lime1());
        lime.global(
                "sum",
                new GlobalType(NumType.I32, Mutability.CONST),
                init -> init.i32Const(1).i32Const(2).i32Add());
        final byte[] bytes = lime.build().bytes();

        assertAll(
                () -> assertThat(hex(bytes)).contains("410141026a0b"),
                () -> assertThat(ChicoryOracle.validationError(bytes)).isNull());
    }

    /**
     * Renders bytes as lower-case hexadecimal text.
     *
     * @param bytes bytes to render
     * @return hexadecimal text
     */
    @NotNull
    private static String hex(@NotNull final byte @NotNull [] bytes) {
        return HexFormat.of().formatHex(bytes);
    }
}
