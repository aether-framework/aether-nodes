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

import de.splatgames.aether.nodes.wasm.code.BlockType;
import de.splatgames.aether.nodes.wasm.code.NumericOp;
import de.splatgames.aether.nodes.wasm.feature.WasmFeature;
import de.splatgames.aether.nodes.wasm.feature.WasmFeatures;
import de.splatgames.aether.nodes.wasm.handle.FuncHandle;
import de.splatgames.aether.nodes.wasm.handle.TableHandle;
import de.splatgames.aether.nodes.wasm.handle.TypeHandle;
import de.splatgames.aether.nodes.wasm.type.AbsHeapType;
import de.splatgames.aether.nodes.wasm.type.AddressType;
import de.splatgames.aether.nodes.wasm.type.FuncType;
import de.splatgames.aether.nodes.wasm.type.Limits;
import de.splatgames.aether.nodes.wasm.type.NumType;
import de.splatgames.aether.nodes.wasm.type.RefType;
import de.splatgames.aether.nodes.wasm.type.TableType;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.HexFormat;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies tail-call encoding, typing, feature gates and frame reuse.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class TailCallInstructionsTest {

    @Test
    @DisplayName("encodes and executes a direct tail call")
    void encodesReturnCall() {
        final WasmModuleBuilder module = WasmModuleBuilder.create();
        final FuncHandle target = module.function(
                "target", FuncType.of(List.of(), List.of(NumType.I32)), code -> code.i32Const(7));
        final FuncHandle caller = module.function(
                "caller", FuncType.of(List.of(), List.of(NumType.I32)), code -> code.returnCall(target));
        module.exportFunction("caller", caller);

        final byte[] bytes = module.build().bytes();

        assertAll(
                () -> assertThat(hex(bytes)).contains("0012000b"),
                () -> assertThat(ChicoryOracle.validationError(bytes)).isNull(),
                () -> assertThat(ChicoryOracle.run(bytes, "caller")).containsExactly(7L));
    }

    @Test
    @DisplayName("reuses frames for one million recursive tail calls")
    void executesDeepTailRecursion() {
        final WasmModuleBuilder module = WasmModuleBuilder.create();
        final FuncType type = FuncType.of(List.of(NumType.I64, NumType.I64), List.of(NumType.I64));
        final DeferredFunction sum = module.deferredFunction("sum", type);
        module.exportFunction("sum", sum.handle());
        sum.encode(code -> code.localGet(code.param(0)).numeric(NumericOp.I64_EQZ)
                .ifThenElse(BlockType.of(NumType.I64),
                        done -> done.localGet(done.param(1)),
                        next -> next.localGet(next.param(0)).i64Const(1).i64Sub()
                                .localGet(next.param(1)).localGet(next.param(0)).i64Add()
                                .returnCall(sum.handle())));

        final byte[] bytes = module.build().bytes();

        assertAll(
                () -> assertThat(ChicoryOracle.validationError(bytes)).isNull(),
                () -> assertThat(ChicoryOracle.run(bytes, "sum", 1_000_000L, 0L))
                        .containsExactly(500_000_500_000L));
    }

    @Test
    @DisplayName("checks direct, indirect and reference tail-call results against the calling function")
    void checksReturnCallResults() {
        assertAll(
                () -> assertReturnCallFailure(
                        FuncType.of(List.of(), List.of(NumType.I32, NumType.I32)),
                        code -> code.i32Const(1).i32Const(2),
                        FuncType.of(List.of(), List.of(NumType.I32)),
                        "expected [i32]", "actual [i32 i32]"),
                () -> assertReturnCallFailure(
                        FuncType.of(List.of(), List.of(NumType.I64)),
                        code -> code.i64Const(1),
                        FuncType.of(List.of(), List.of(NumType.I32)),
                        "expected [i32]", "actual [i64]"),
                () -> assertReturnCallFailure(
                        FuncType.of(List.of(), List.of(RefType.FUNCREF)),
                        code -> code.refNull(AbsHeapType.FUNC),
                        FuncType.of(List.of(), List.of(new RefType(false, AbsHeapType.FUNC))),
                        "needs callee results that match", "actual [funcref]"));

        final WasmModuleBuilder indirect = WasmModuleBuilder.create();
        final TypeHandle indirectType = indirect.functionType(FuncType.of(List.of(), List.of(NumType.I64)));
        final TableHandle indirectTable = indirect.table("table", new TableType(RefType.FUNCREF, Limits.of(1)));
        assertThatThrownBy(() -> indirect.function(
                        "caller",
                        FuncType.of(List.of(), List.of(NumType.I32)),
                        code -> code.i32Const(0).returnCallIndirect(indirectTable, indirectType)))
                .isInstanceOf(WasmBuildException.class)
                .hasMessageContaining(
                        "return_call_indirect needs callee results that match the results of the calling function",
                        "expected [i32]",
                        "actual [i64]");

        final WasmModuleBuilder reference = WasmModuleBuilder.create();
        final TypeHandle referenceType = reference.functionType(FuncType.of(List.of(), List.of(NumType.I64)));
        assertThatThrownBy(() -> reference.function(
                        "caller",
                        FuncType.of(List.of(), List.of(NumType.I32)),
                        code -> code.refNull(new de.splatgames.aether.nodes.wasm.type.HeapType.Indexed(referenceType))
                                .returnCallRef(referenceType)))
                .isInstanceOf(WasmBuildException.class)
                .hasMessageContaining(
                        "return_call_ref needs callee results that match the results of the calling function",
                        "expected [i32]",
                        "actual [i64]");

        final WasmModuleBuilder subtype = WasmModuleBuilder.create();
        final FuncHandle value = subtype.function("value", FuncType.empty(), code -> {
        });
        final TypeHandle valueType = subtype.functionType(FuncType.empty());
        final RefType precise = new RefType(
                false, new de.splatgames.aether.nodes.wasm.type.HeapType.Indexed(valueType));
        final FuncHandle target = subtype.function(
                "target", FuncType.of(List.of(), List.of(precise)), code -> code.refFunc(value));
        subtype.function(
                "caller", FuncType.of(List.of(), List.of(RefType.FUNCREF)), code -> code.returnCall(target));

        assertThat(ChicoryOracle.validationError(subtype.build().bytes())).isNull();
    }

    @Test
    @DisplayName("encodes indirect tail calls with type before table and the table address width")
    void encodesReturnCallIndirect() {
        final WasmModuleBuilder module = WasmModuleBuilder.create();
        final FuncType resultType = FuncType.of(List.of(), List.of(NumType.I32));
        final TypeHandle type = module.functionType(resultType);
        module.table("unused", new TableType(RefType.FUNCREF, Limits.of(1)));
        final TableHandle table = module.table("calls", new TableType(RefType.FUNCREF, Limits.of(1)));
        final FuncHandle target = module.function("target", resultType, code -> code.i32Const(11));
        module.activeElements(table, init -> init.i32Const(0), List.of(target));
        final FuncHandle caller = module.function(
                "caller", resultType, code -> code.i32Const(0).returnCallIndirect(table, type));
        module.exportFunction("caller", caller);
        final byte[] bytes = module.build().bytes();

        final WasmModuleBuilder wide = WasmModuleBuilder.create();
        final TypeHandle wideType = wide.functionType(FuncType.empty());
        final TableHandle wideTable = wide.table(
                "wide", new TableType(RefType.FUNCREF, Limits.of(AddressType.I64, 1)));
        wide.function("caller", FuncType.empty(), code -> code.i64Const(0).returnCallIndirect(wideTable, wideType));
        final byte[] wideBytes = wide.build().bytes();

        assertAll(
                () -> assertThat(hex(bytes)).contains("0041001300010b"),
                () -> assertThat(ChicoryOracle.validationError(bytes)).isNull(),
                () -> assertThat(ChicoryOracle.run(bytes, "caller")).containsExactly(11L),
                () -> assertThat(hex(wideBytes)).contains("0042001300000b"),
                () -> assertThat(ChicoryOracle.validationError(wideBytes)).isNull());
    }

    @Test
    @DisplayName("rejects an indirect tail call through a non-function table")
    void rejectsNonFunctionTable() {
        final WasmModuleBuilder module = WasmModuleBuilder.create();
        final TypeHandle type = module.functionType(FuncType.empty());
        final TableHandle table = module.table(
                "externals", new TableType(RefType.EXTERNREF, Limits.of(1)));

        assertThatThrownBy(() -> module.function(
                        "caller", FuncType.empty(), code -> code.i32Const(0).returnCallIndirect(table, type)))
                .isInstanceOf(WasmBuildException.class)
                .hasMessageContaining(
                        "return_call_indirect needs a table of function references",
                        "table $externals has the element type externref");
    }

    @Test
    @DisplayName("gates tail calls and checks return_call_ref features in canonical order")
    void gatesTailCalls() {
        final WasmModuleBuilder direct = WasmModuleBuilder.create(WasmFeatures.wasm2());
        final FuncHandle target = direct.function("target", FuncType.empty(), code -> {
        });
        assertThatThrownBy(() -> direct.function(
                        "caller", FuncType.empty(), code -> code.returnCall(target)))
                .isInstanceOf(WasmBuildException.class)
                .hasMessageContaining("return_call requires the TAIL_CALL feature");

        final WasmModuleBuilder missingReferences = WasmModuleBuilder.create(
                WasmFeatures.wasm2().with(WasmFeature.TAIL_CALL));
        final TypeHandle firstType = missingReferences.functionType(FuncType.empty());
        assertThatThrownBy(() -> missingReferences.function(
                        "caller", FuncType.empty(), code -> code.returnCallRef(firstType)))
                .isInstanceOf(WasmBuildException.class)
                .hasMessageContaining("return_call_ref requires the FUNCTION_REFERENCES feature");

        final WasmModuleBuilder missingTail = WasmModuleBuilder.create(
                WasmFeatures.wasm2().with(WasmFeature.FUNCTION_REFERENCES));
        final TypeHandle secondType = missingTail.functionType(FuncType.empty());
        assertThatThrownBy(() -> missingTail.function(
                        "caller", FuncType.empty(), code -> code.returnCallRef(secondType)))
                .isInstanceOf(WasmBuildException.class)
                .hasMessageContaining("return_call_ref requires the TAIL_CALL feature");
    }

    @Test
    @DisplayName("encodes and executes a typed reference tail call")
    void encodesAndExecutesReturnCallRef() {
        final WasmModuleBuilder module = WasmModuleBuilder.create();
        final FuncType type = FuncType.of(List.of(NumType.I32), List.of(NumType.I32));
        final TypeHandle typeHandle = module.functionType(type);
        final FuncHandle doubled = module.function(
                "double", type,
                code -> code.localGet(code.param(0)).localGet(code.param(0)).i32Add());
        final FuncHandle caller = module.function(
                "caller", type,
                code -> code.localGet(code.param(0)).refFunc(doubled).returnCallRef(typeHandle));
        module.exportFunction("caller", caller);

        final byte[] bytes = module.build().bytes();

        assertAll(
                () -> assertThat(hex(bytes)).contains("2000d20015000b"),
                () -> assertThat(ChicoryOracle.validationError(bytes)).isNull(),
                () -> assertThat(ChicoryOracle.run(bytes, "caller", 21L)).containsExactly(42L));
    }

    /**
     * Asserts one direct tail-call result incompatibility.
     *
     * @param calleeType declared callee type
     * @param calleeBody body that produces the declared results
     * @param callerType declared caller type
     * @param expectedMessage first required message fragment
     * @param actualMessage second required message fragment
     */
    private static void assertReturnCallFailure(@NotNull final FuncType calleeType,
            @NotNull final java.util.function.Consumer<de.splatgames.aether.nodes.wasm.code.CodeBuilder> calleeBody,
            @NotNull final FuncType callerType,
            @NotNull final String expectedMessage,
            @NotNull final String actualMessage) {
        final WasmModuleBuilder module = WasmModuleBuilder.create();
        final FuncHandle callee = module.function("callee", calleeType, calleeBody);
        assertThatThrownBy(() -> module.function(
                        "caller", callerType, code -> code.returnCall(callee)))
                .isInstanceOf(WasmBuildException.class)
                .hasMessageContaining(
                        "return_call needs callee results that match the results of the calling function",
                        expectedMessage,
                        actualMessage);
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
