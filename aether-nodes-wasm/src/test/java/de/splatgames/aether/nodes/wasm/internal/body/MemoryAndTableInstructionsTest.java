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

package de.splatgames.aether.nodes.wasm.internal.body;

import de.splatgames.aether.nodes.wasm.ChicoryOracle;
import de.splatgames.aether.nodes.wasm.WasmBuildException;
import de.splatgames.aether.nodes.wasm.WasmModuleBuilder;
import de.splatgames.aether.nodes.wasm.code.MemArg;
import de.splatgames.aether.nodes.wasm.code.MemoryOp;
import de.splatgames.aether.nodes.wasm.feature.WasmFeatures;
import de.splatgames.aether.nodes.wasm.handle.DataHandle;
import de.splatgames.aether.nodes.wasm.handle.ElemHandle;
import de.splatgames.aether.nodes.wasm.handle.FuncHandle;
import de.splatgames.aether.nodes.wasm.handle.MemoryHandle;
import de.splatgames.aether.nodes.wasm.handle.TableHandle;
import de.splatgames.aether.nodes.wasm.internal.module.FakeBodyContext;
import de.splatgames.aether.nodes.wasm.type.AbsHeapType;
import de.splatgames.aether.nodes.wasm.type.AddressType;
import de.splatgames.aether.nodes.wasm.type.FuncType;
import de.splatgames.aether.nodes.wasm.type.Limits;
import de.splatgames.aether.nodes.wasm.type.MemoryType;
import de.splatgames.aether.nodes.wasm.type.NumType;
import de.splatgames.aether.nodes.wasm.type.RefType;
import de.splatgames.aether.nodes.wasm.type.TableType;
import de.splatgames.aether.nodes.wasm.type.ValType;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.HexFormat;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies scalar memory, table and bulk-memory instruction checking and encoding.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class MemoryAndTableInstructionsTest {

    /**
     * One-page 32-bit memory used by handle-only feature-gate tests.
     */
    @NotNull
    private static final MemoryType MEMORY32 = new MemoryType(Limits.of(1));

    /**
     * Nullable 32-bit function-reference table used by handle-only feature-gate tests.
     */
    @NotNull
    private static final TableType TABLE32 = new TableType(RefType.FUNCREF, Limits.of(1));

    @Test
    @DisplayName("matches Chicory bytes for every scalar memory operation")
    void matchesOracleForEveryMemoryOperation() {
        final WasmModuleBuilder module = WasmModuleBuilder.create();
        final MemoryHandle memory = module.memory("memory", MEMORY32);
        final StringBuilder wat = new StringBuilder("(module (memory 1)");

        for (final MemoryOp operation : MemoryOp.values()) {
            final List<ValType> params = new ArrayList<>();
            params.add(NumType.I32);
            if (!operation.isLoad()) {
                params.add(operation.valueType());
            }
            final List<ValType> results = operation.isLoad()
                    ? List.of(operation.valueType())
                    : List.of();
            final FuncType type = FuncType.of(params, results);
            module.function(operation.watName(), type, code -> {
                for (int index = 0; index < params.size(); index++) {
                    code.localGet(code.param(index));
                }
                code.memory(operation, memory, new MemArg(operation.naturalAlign(), 0));
            });
            appendWatFunction(wat, operation, params, results);
        }
        wat.append(')');

        final byte[] actual = module.build().bytes();
        final byte[] expected = ChicoryOracle.wat(wat.toString());

        assertAll(
                () -> assertThat(actual).containsExactly(expected),
                () -> assertThat(ChicoryOracle.validationError(actual)).isNull());
    }

    @Test
    @DisplayName("checks memory alignment and 32-bit offsets before changing the body")
    void checksMemArgConstraintsAtomically() {
        final WasmModuleBuilder module = WasmModuleBuilder.create();
        final MemoryHandle memory = module.memory("memory", MEMORY32);
        module.function("checks", FuncType.empty(), code -> {
            assertThatThrownBy(() -> code.memory(MemoryOp.I32_LOAD, memory, new MemArg(3, 0)))
                    .isInstanceOf(WasmBuildException.class)
                    .hasMessageContaining("i32.load alignment 2^3 exceeds its natural alignment 2^2");
            assertThatThrownBy(() -> code.memory(
                            MemoryOp.I32_LOAD,
                            memory,
                            new MemArg(2, 4_294_967_296L)))
                    .isInstanceOf(WasmBuildException.class)
                    .hasMessageContaining(
                            "i32.load offset 4294967296 does not fit the 32-bit address space of memory $memory");
            assertAll(
                    () -> assertThat(code.bodyOffset()).isZero(),
                    () -> assertThat(code.stack()).isEmpty());
            code.i32Const(0)
                    .memory(MemoryOp.I32_LOAD, memory, new MemArg(2, 4_294_967_295L))
                    .drop();
        });

        final byte[] bytes = module.build().bytes();

        assertThat(ChicoryOracle.validationError(bytes)).isNull();
    }

    @Test
    @DisplayName("encodes a nonzero memory index in the memory-argument flags")
    void encodesMultiMemoryIndex() {
        final WasmModuleBuilder module = WasmModuleBuilder.create();
        module.memory("first", MEMORY32);
        final MemoryHandle second = module.memory("second", MEMORY32);
        module.function(
                "load",
                FuncType.empty(),
                code -> code.i32Const(0)
                        .memory(MemoryOp.I32_LOAD, second, new MemArg(2, 3))
                        .drop());

        final byte[] bytes = module.build().bytes();

        assertAll(
                () -> assertThat(hex(bytes)).contains("4100284201031a"),
                () -> assertThat(ChicoryOracle.validationError(bytes)).isNull());
    }

    @Test
    @DisplayName("uses i64 addresses and offsets for a memory64 load")
    void validatesMemory64Load() {
        final WasmModuleBuilder module = WasmModuleBuilder.create();
        final MemoryHandle memory = module.memory(
                "wide", new MemoryType(Limits.of(AddressType.I64, 1)));
        module.function(
                "load",
                FuncType.empty(),
                code -> code.i64Const(0)
                        .memory(MemoryOp.I32_LOAD, memory, new MemArg(2, 4_294_967_296L))
                        .drop());

        final byte[] bytes = module.build().bytes();

        assertThat(ChicoryOracle.validationError(bytes)).isNull();
    }

    @Test
    @DisplayName("types memory size, grow, copy and fill from each memory address width")
    void validatesMemory64BulkOperations() {
        final WasmModuleBuilder module = WasmModuleBuilder.create();
        final MemoryHandle narrow = module.memory("narrow", MEMORY32);
        final MemoryHandle wide = module.memory(
                "wide", new MemoryType(Limits.of(AddressType.I64, 1)));
        module.function("bulk", FuncType.empty(), code -> code
                .memorySize(wide).drop()
                .i64Const(0).memoryGrow(wide).drop()
                .i64Const(0).i32Const(0).i32Const(1).memoryCopy(wide, narrow)
                .i64Const(0).i32Const(0).i64Const(1).memoryFill(wide));

        final byte[] bytes = module.build().bytes();

        assertThat(ChicoryOracle.validationError(bytes)).isNull();
    }

    @Test
    @DisplayName("requires the narrower address type as a cross-memory copy count")
    void rejectsWideCrossMemoryCount() {
        final WasmModuleBuilder module = WasmModuleBuilder.create();
        final MemoryHandle narrow = module.memory("narrow", MEMORY32);
        final MemoryHandle wide = module.memory(
                "wide", new MemoryType(Limits.of(AddressType.I64, 1)));

        assertThatThrownBy(() -> module.function(
                        "copy",
                        FuncType.empty(),
                        code -> code.i64Const(0)
                                .i32Const(0)
                                .i64Const(1)
                                .memoryCopy(wide, narrow)))
                .isInstanceOf(WasmBuildException.class)
                .hasMessageContaining(
                        "instruction memory.copy",
                        "expected [i64 i32 i32]",
                        "actual [i64 i32 i64]");
    }

    @Test
    @DisplayName("adds a data-count section for memory.init and data.drop")
    void recordsDataIndexUse() {
        final WasmModuleBuilder module = WasmModuleBuilder.create();
        final MemoryHandle memory = module.memory("memory", MEMORY32);
        final DataHandle data = module.passiveData(new byte[]{1, 2, 3});
        module.function("initialize", FuncType.empty(), code -> code
                .i32Const(0)
                .i32Const(0)
                .i32Const(3)
                .memoryInit(memory, data)
                .dataDrop(data));

        final byte[] bytes = module.build().bytes();

        assertAll(
                () -> assertThat(hex(bytes)).contains("0c0101"),
                () -> assertThat(hex(bytes)).contains("410041004103fc080000fc0900"),
                () -> assertThat(ChicoryOracle.validationError(bytes)).isNull());
    }

    @Test
    @DisplayName("accepts the Lime bulk-memory subset only for copy and fill")
    void appliesBulkMemoryFeatureProfiles() {
        final WasmModuleBuilder lime = WasmModuleBuilder.create(WasmFeatures.lime1());
        final MemoryHandle memory = lime.memory("memory", MEMORY32);
        lime.function("copy", FuncType.empty(), code -> code
                .i32Const(0).i32Const(0).i32Const(0).memoryCopy(memory, memory)
                .i32Const(0).i32Const(0).i32Const(0).memoryFill(memory));
        final byte[] limeBytes = lime.build().bytes();

        final BodyEncoder wasm1 = encoder(WasmFeatures.wasm1());
        final MemoryHandle testMemory = new MemoryHandle(1, 1, "memory", MEMORY32);
        final BodyEncoder limeEncoder = encoder(WasmFeatures.lime1());
        final DataHandle testData = new DataHandle(1, 2, "data");

        assertAll(
                () -> assertThat(ChicoryOracle.validationError(limeBytes)).isNull(),
                () -> assertThatThrownBy(() -> wasm1.memoryCopy(testMemory, testMemory))
                        .isInstanceOf(WasmBuildException.class)
                        .hasMessageContaining(
                                "memory.copy requires the BULK_MEMORY or BULK_MEMORY_OPT feature"),
                () -> assertThatThrownBy(() -> limeEncoder.memoryInit(testMemory, testData))
                        .isInstanceOf(WasmBuildException.class)
                        .hasMessageContaining("memory.init requires the BULK_MEMORY feature"));
    }

    @Test
    @DisplayName("encodes and validates table access and bulk table instructions")
    void validatesTableInstructions() {
        final WasmModuleBuilder module = WasmModuleBuilder.create();
        final FuncHandle target = module.function("target", FuncType.empty(), code -> {
        });
        final TableHandle table = module.table("table", TABLE32);
        final ElemHandle elements = module.passiveElements(
                RefType.FUNCREF,
                List.of(expression -> expression.refFunc(target)));
        module.function("tables", FuncType.empty(), code -> code
                .tableSize(table).drop()
                .refNull(AbsHeapType.FUNC).i32Const(1).tableGrow(table).drop()
                .i32Const(0).tableGet(table).drop()
                .i32Const(0).refNull(AbsHeapType.FUNC).tableSet(table)
                .i32Const(0).refNull(AbsHeapType.FUNC).i32Const(1).tableFill(table)
                .i32Const(0).i32Const(0).i32Const(1).tableInit(table, elements)
                .elemDrop(elements)
                .i32Const(0).i32Const(0).i32Const(0).tableCopy(table, table));

        final byte[] bytes = module.build().bytes();

        assertThat(ChicoryOracle.validationError(bytes)).isNull();
    }

    @Test
    @DisplayName("uses i64 operands and results for a memory64 table")
    void validatesMemory64TableGrowth() {
        final WasmModuleBuilder module = WasmModuleBuilder.create();
        final TableHandle table = module.table(
                "wide",
                new TableType(RefType.FUNCREF, Limits.of(AddressType.I64, 1)));
        module.function("grow", FuncType.empty(), code -> code
                .refNull(AbsHeapType.FUNC)
                .i64Const(1)
                .tableGrow(table)
                .drop());

        final byte[] bytes = module.build().bytes();

        assertThat(ChicoryOracle.validationError(bytes)).isNull();
    }

    @Test
    @DisplayName("rejects incompatible table copy and initialization element types")
    void rejectsIncompatibleTableElements() {
        final WasmModuleBuilder copyModule = WasmModuleBuilder.create();
        final TableHandle externals = copyModule.table(
                "externals", new TableType(RefType.EXTERNREF, Limits.of(1)));
        final TableHandle functions = copyModule.table("functions", TABLE32);

        final WasmModuleBuilder initModule = WasmModuleBuilder.create();
        final TableHandle initExternals = initModule.table(
                "externals", new TableType(RefType.EXTERNREF, Limits.of(1)));
        final ElemHandle functionElements = initModule.passiveElements(RefType.FUNCREF, List.of());

        assertAll(
                () -> assertThatThrownBy(() -> copyModule.function(
                                "copy",
                                FuncType.empty(),
                                code -> code.i32Const(0)
                                        .i32Const(0)
                                        .i32Const(0)
                                        .tableCopy(externals, functions)))
                        .isInstanceOf(WasmBuildException.class)
                        .hasMessageContaining(
                                "table.copy cannot copy table $functions with element type funcref",
                                "into table $externals with element type externref"),
                () -> assertThatThrownBy(() -> initModule.function(
                                "init",
                                FuncType.empty(),
                                code -> code.i32Const(0)
                                        .i32Const(0)
                                        .i32Const(0)
                                        .tableInit(initExternals, functionElements)))
                        .isInstanceOf(WasmBuildException.class)
                        .hasMessageContaining(
                                "table.init cannot copy element segment",
                                "of type funcref into table $externals with element type externref"));
    }

    @Test
    @DisplayName("gates table access and rejects null instruction arguments")
    @SuppressWarnings("DataFlowIssue")
    void gatesTablesAndRejectsNulls() {
        final BodyEncoder wasm1 = encoder(WasmFeatures.wasm1());
        final TableHandle table = new TableHandle(1, 1, "table", TABLE32);
        final BodyEncoder full = encoder(WasmFeatures.wasm3());

        assertAll(
                () -> assertThatThrownBy(() -> wasm1.tableGet(table))
                        .isInstanceOf(WasmBuildException.class)
                        .hasMessageContaining("table.get requires the REFERENCE_TYPES feature"),
                () -> assertThatNullPointerException().isThrownBy(() -> full.tableGet(null))
                        .withMessage("table"),
                () -> assertThatNullPointerException().isThrownBy(() -> full.tableCopy(null, null))
                        .withMessage("destination"),
                () -> assertThatNullPointerException().isThrownBy(() -> full.memory(null, null, null))
                        .withMessage("operation"),
                () -> assertThatNullPointerException().isThrownBy(() -> full.memorySize(null))
                        .withMessage("memory"),
                () -> assertThatNullPointerException().isThrownBy(() -> full.memoryCopy(null, null))
                        .withMessage("destination"),
                () -> assertThatNullPointerException().isThrownBy(() -> full.dataDrop(null))
                        .withMessage("segment"));
    }

    /**
     * Appends one identifier-free WAT function matching a scalar memory operation.
     *
     * @param wat destination module text
     * @param operation operation descriptor
     * @param params function parameter types
     * @param results function result types
     */
    private static void appendWatFunction(@NotNull final StringBuilder wat,
            @NotNull final MemoryOp operation,
            @NotNull final List<ValType> params,
            @NotNull final List<ValType> results) {
        wat.append(" (func");
        for (final ValType param : params) {
            wat.append(" (param ").append(param).append(')');
        }
        for (final ValType result : results) {
            wat.append(" (result ").append(result).append(')');
        }
        for (int index = 0; index < params.size(); index++) {
            wat.append(" local.get ").append(index);
        }
        wat.append(' ').append(operation.watName()).append(')');
    }

    /**
     * Creates an owner-thread-confined encoder with one feature profile.
     *
     * @param features enabled features
     * @return a new empty-signature encoder
     */
    @NotNull
    private static BodyEncoder encoder(@NotNull final WasmFeatures features) {
        return new BodyEncoder(new FakeBodyContext(features), 0, "f", FuncType.empty());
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
