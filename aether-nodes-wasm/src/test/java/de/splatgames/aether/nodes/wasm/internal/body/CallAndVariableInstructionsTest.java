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

import com.dylibso.chicory.runtime.Instance;
import de.splatgames.aether.nodes.wasm.ChicoryOracle;
import de.splatgames.aether.nodes.wasm.DeferredFunction;
import de.splatgames.aether.nodes.wasm.WasmBuildException;
import de.splatgames.aether.nodes.wasm.WasmModuleBuilder;
import de.splatgames.aether.nodes.wasm.code.BlockType;
import de.splatgames.aether.nodes.wasm.code.Local;
import de.splatgames.aether.nodes.wasm.feature.WasmFeatures;
import de.splatgames.aether.nodes.wasm.handle.FuncHandle;
import de.splatgames.aether.nodes.wasm.handle.GlobalHandle;
import de.splatgames.aether.nodes.wasm.handle.TableHandle;
import de.splatgames.aether.nodes.wasm.handle.TypeHandle;
import de.splatgames.aether.nodes.wasm.internal.module.FakeBodyContext;
import de.splatgames.aether.nodes.wasm.type.AbsHeapType;
import de.splatgames.aether.nodes.wasm.type.AddressType;
import de.splatgames.aether.nodes.wasm.type.FuncType;
import de.splatgames.aether.nodes.wasm.type.GlobalType;
import de.splatgames.aether.nodes.wasm.type.HeapType;
import de.splatgames.aether.nodes.wasm.type.Limits;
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
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies call, variable and reference instruction checking and encoding.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class CallAndVariableInstructionsTest {

    @Test
    @DisplayName("encodes, validates and executes a direct call")
    void executesDirectCall() {
        final WasmModuleBuilder module = WasmModuleBuilder.create();
        final FuncType identityType = FuncType.of(List.of(NumType.I32), List.of(NumType.I32));
        final FuncHandle identity = module.function(
                "identity",
                identityType,
                code -> code.localGet(code.param(0)));
        final FuncHandle run = module.function(
                "run",
                FuncType.of(List.of(), List.of(NumType.I32)),
                code -> code.i32Const(9).call(identity));
        module.exportFunction("run", run);

        final byte[] bytes = module.build().bytes();

        assertAll(
                () -> assertThat(ChicoryOracle.validationError(bytes)).isNull(),
                () -> assertThat(ChicoryOracle.run(bytes, "run")).containsExactly(9L),
                () -> assertThat(hex(bytes)).contains("00410910000b"));
    }

    @Test
    @DisplayName("resolves a function declared after its deferred caller")
    void callsLaterDeclaredDeferredFunction() {
        final WasmModuleBuilder module = WasmModuleBuilder.create();
        final DeferredFunction caller = module.deferredFunction(
                "caller", FuncType.of(List.of(), List.of(NumType.I32)));
        final DeferredFunction target = module.deferredFunction(
                "target", FuncType.of(List.of(), List.of(NumType.I32)));
        target.encode(code -> code.i32Const(17));
        caller.encode(code -> code.call(target.handle()));
        module.exportFunction("caller", caller.handle());

        final byte[] bytes = module.build().bytes();

        assertAll(
                () -> assertThat(ChicoryOracle.validationError(bytes)).isNull(),
                () -> assertThat(ChicoryOracle.run(bytes, "caller")).containsExactly(17L),
                () -> assertThat(hex(bytes)).contains("0010010b"));
    }

    @Test
    @DisplayName("rejects direct-call operand and handle mismatches atomically")
    void rejectsInvalidDirectCalls() {
        final WasmModuleBuilder foreign = WasmModuleBuilder.create();
        final FuncHandle foreignFunction = foreign.function("foreign", FuncType.empty(), code -> {
        });
        final WasmModuleBuilder module = WasmModuleBuilder.create();
        final FuncHandle takesI32 = module.function(
                "takesI32",
                FuncType.of(List.of(NumType.I32), List.of()),
                code -> code.localGet(code.param(0)).drop());

        assertAll(
                () -> assertThatThrownBy(() -> module.function(
                                "wrongOperand",
                                FuncType.empty(),
                                code -> code.i64Const(1).call(takesI32)))
                        .isInstanceOf(WasmBuildException.class)
                        .hasMessageContaining("instruction call", "expected [i32]", "actual [i64]"),
                () -> assertThatThrownBy(() -> module.function(
                                "foreignHandle",
                                FuncType.empty(),
                                code -> code.call(foreignFunction)))
                        .isInstanceOf(WasmBuildException.class)
                        .hasMessageContaining("belongs to another WasmModuleBuilder"));
    }

    @Test
    @DisplayName("encodes call_indirect type before table and uses the table address width")
    void encodesIndirectCalls() {
        final WasmModuleBuilder table32Module = WasmModuleBuilder.create();
        table32Module.functionType(FuncType.of(List.of(NumType.I64), List.of()));
        final TypeHandle type32 = table32Module.functionType(FuncType.empty());
        final TableHandle table32 = table32Module.table(
                "table32", new TableType(RefType.FUNCREF, Limits.of(1)));
        table32Module.function(
                "caller32", FuncType.empty(), code -> code.i32Const(0).callIndirect(table32, type32));
        final byte[] table32Bytes = table32Module.build().bytes();

        final WasmModuleBuilder table64Module = WasmModuleBuilder.create();
        final TypeHandle type64 = table64Module.functionType(FuncType.empty());
        final TableHandle table64 = table64Module.table(
                "table64",
                new TableType(RefType.FUNCREF, Limits.of(AddressType.I64, 1)));
        table64Module.function(
                "caller64", FuncType.empty(), code -> code.i64Const(0).callIndirect(table64, type64));
        final byte[] table64Bytes = table64Module.build().bytes();

        assertAll(
                () -> assertThat(hex(table32Bytes)).contains("0041001101000b"),
                () -> assertThat(ChicoryOracle.validationError(table32Bytes)).isNull(),
                () -> assertThat(hex(table64Bytes)).contains("0042001100000b"),
                () -> assertThat(ChicoryOracle.validationError(table64Bytes)).isNull());
    }

    @Test
    @DisplayName("rejects call_indirect through a non-function table")
    void rejectsIndirectCallThroughExternalTable() {
        final WasmModuleBuilder module = WasmModuleBuilder.create();
        final TypeHandle type = module.functionType(FuncType.empty());
        final TableHandle table = module.table(
                "externals", new TableType(RefType.EXTERNREF, Limits.of(1)));

        assertThatThrownBy(() -> module.function(
                        "caller", FuncType.empty(), code -> code.i32Const(0).callIndirect(table, type)))
                .isInstanceOf(WasmBuildException.class)
                .hasMessageContaining(
                        "call_indirect needs a table of function references",
                        "table $externals has the element type externref");
    }

    @Test
    @DisplayName("encodes body-owned local get, tee and set instructions")
    void encodesLocalInstructions() {
        final BodyEncoder encoder = encoder(FuncType.of(List.of(NumType.I32), List.of()));
        final Local parameter = encoder.param(0);
        encoder.localGet(parameter);
        encoder.localTee(parameter);
        encoder.localSet(parameter);

        assertThat(hex(encoder.finish().bytes())).isEqualTo("002000220021000b");
    }

    @Test
    @DisplayName("rejects foreign and caller-created local identities")
    void rejectsUnownedLocals() {
        final BodyEncoder owner = encoder(FuncType.empty());
        final BodyEncoder other = encoder(FuncType.of(List.of(NumType.I32), List.of()));
        final Local foreign = other.param(0);
        final Local selfMade = new Local(0, NumType.I32, null);

        assertAll(
                () -> assertThatThrownBy(() -> owner.localGet(foreign))
                        .isInstanceOf(WasmBuildException.class)
                        .hasMessageContaining(
                                "local.get of local 0 i32 that does not belong to function $f"),
                () -> assertThatThrownBy(() -> owner.localSet(selfMade))
                        .isInstanceOf(WasmBuildException.class)
                        .hasMessageContaining(
                                "local.set of local 0 i32 that does not belong to function $f"),
                () -> assertThat(owner.bodyOffset()).isZero());
    }

    @Test
    @DisplayName("requires non-defaultable locals to be initialized on every reaching path")
    void tracksNonDefaultableLocalInitialization() {
        final WasmModuleBuilder module = WasmModuleBuilder.create();
        final TypeHandle type = module.functionType(FuncType.empty());
        final RefType reference = new RefType(false, new HeapType.Indexed(type));
        final FuncHandle target = module.function("target", FuncType.empty(), code -> {
        });

        assertAll(
                () -> assertThatThrownBy(() -> module.function(
                                "unset",
                                FuncType.empty(),
                                code -> code.localGet(code.newLocal(reference, "value"))))
                        .isInstanceOf(WasmBuildException.class)
                        .hasMessageContaining("local.get of the uninitialized non-defaultable local 0"),
                () -> assertThatThrownBy(() -> module.function(
                                "setInBlock",
                                FuncType.empty(),
                                code -> {
                                    final Local local = code.newLocal(reference, "value");
                                    code.block(
                                            BlockType.empty(),
                                            block -> block.refFunc(target).localSet(local));
                                    code.localGet(local);
                                }))
                        .isInstanceOf(WasmBuildException.class)
                        .hasMessageContaining("local.get of the uninitialized non-defaultable local 0"));
    }

    @Test
    @DisplayName("reads and updates a mutable global and rejects an immutable assignment")
    void accessesGlobals() {
        final WasmModuleBuilder module = WasmModuleBuilder.create();
        final GlobalHandle counter = module.global(
                "counter",
                new GlobalType(NumType.I32, Mutability.VAR),
                init -> init.i32Const(0));
        final GlobalHandle constant = module.global(
                "constant",
                new GlobalType(NumType.I32, Mutability.CONST),
                init -> init.i32Const(0));
        final FuncHandle increment = module.function(
                "increment",
                FuncType.of(List.of(), List.of(NumType.I32)),
                code -> code.globalGet(counter)
                        .i32Const(1)
                        .i32Add()
                        .globalSet(counter)
                        .globalGet(counter));
        module.exportFunction("increment", increment);

        module.function("badSet", FuncType.empty(), code -> {
            code.i32Const(1);
            assertThatThrownBy(() -> code.globalSet(constant))
                    .isInstanceOf(WasmBuildException.class)
                    .hasMessageContaining("global.set of the immutable global $constant");
            code.drop();
        });

        final byte[] bytes = module.build().bytes();
        final Instance instance = ChicoryOracle.instantiate(bytes);

        assertAll(
                () -> assertThat(ChicoryOracle.validationError(bytes)).isNull(),
                () -> assertThat(instance.export("increment").apply()).containsExactly(1L),
                () -> assertThat(instance.export("increment").apply()).containsExactly(2L));
    }

    @Test
    @DisplayName("writes an imported mutable global")
    void writesImportedMutableGlobal() {
        final WasmModuleBuilder module = WasmModuleBuilder.create();
        final GlobalHandle imported = module.importGlobal(
                "env",
                "counter",
                new GlobalType(NumType.I32, Mutability.VAR));
        module.function("set", FuncType.empty(), code -> code.i32Const(1).globalSet(imported));

        final byte[] bytes = module.build().bytes();

        assertThat(ChicoryOracle.validationError(bytes)).isNull();
    }

    @Test
    @DisplayName("emits references and synthesizes a declarative element segment")
    void emitsReferencesAndAutomaticSegment() {
        final WasmModuleBuilder module = WasmModuleBuilder.create();
        final FuncHandle target = module.function("target", FuncType.empty(), code -> {
        });
        module.function(
                "reference",
                FuncType.empty(),
                code -> code.refFunc(target).drop());

        final byte[] bytes = module.build().bytes();

        assertAll(
                () -> assertThat(hex(bytes)).isEqualTo(
                        "0061736d010000000104016000000303020000090501030001000a0a0202000b0500d2001a0b"),
                () -> assertThat(ChicoryOracle.validationError(bytes)).isNull());
    }

    @Test
    @DisplayName("keeps a failed ref.func from adding an element segment")
    void keepsFailedReferenceAtomic() {
        final WasmModuleBuilder module = WasmModuleBuilder.create(WasmFeatures.wasm1());
        final FuncHandle target = module.function("target", FuncType.empty(), code -> {
        });
        module.function("reference", FuncType.empty(), code -> assertThatThrownBy(() -> code.refFunc(target))
                .isInstanceOf(WasmBuildException.class)
                .hasMessageContaining("ref.func requires the REFERENCE_TYPES feature"));

        final byte[] bytes = module.build().bytes();

        assertAll(
                () -> assertThat(hex(bytes)).isEqualTo(
                        "0061736d0100000001040160000003030200000a070202000b02000b"),
                () -> assertThat(ChicoryOracle.validationError(bytes)).isNull());
    }

    @Test
    @DisplayName("encodes ref.null and ref.is_null and checks the reference operand")
    void encodesReferenceNullInstructions() {
        final WasmModuleBuilder module = WasmModuleBuilder.create();
        final FuncHandle isNull = module.function(
                "isNull",
                FuncType.of(List.of(), List.of(NumType.I32)),
                code -> code.refNull(AbsHeapType.FUNC).refIsNull());
        module.exportFunction("isNull", isNull);
        final byte[] bytes = module.build().bytes();
        final BodyEncoder mismatch = encoder(FuncType.empty());
        mismatch.i32Const(1);

        assertAll(
                () -> assertThat(ChicoryOracle.validationError(bytes)).isNull(),
                () -> assertThat(ChicoryOracle.run(bytes, "isNull")).containsExactly(1L),
                () -> assertThat(hex(bytes)).contains("00d070d10b"),
                () -> assertThatThrownBy(mismatch::refIsNull)
                        .isInstanceOf(WasmBuildException.class)
                        .hasMessageContaining("ref.is_null requires a reference operand"),
                () -> assertThat(mismatch.stack()).containsExactly(NumType.I32));
    }

    @Test
    @DisplayName("rejects null arguments before handle and type resolution")
    @SuppressWarnings("DataFlowIssue")
    void rejectsNullArguments() {
        final BodyEncoder encoder = encoder(FuncType.empty());

        assertAll(
                () -> assertThatNullPointerException().isThrownBy(() -> encoder.call(null))
                        .withMessage("function"),
                () -> assertThatNullPointerException().isThrownBy(() -> encoder.callIndirect(null, null))
                        .withMessage("table"),
                () -> assertThatNullPointerException().isThrownBy(() -> encoder.localGet(null))
                        .withMessage("local"),
                () -> assertThatNullPointerException().isThrownBy(() -> encoder.localSet(null))
                        .withMessage("local"),
                () -> assertThatNullPointerException().isThrownBy(() -> encoder.localTee(null))
                        .withMessage("local"),
                () -> assertThatNullPointerException().isThrownBy(() -> encoder.globalGet(null))
                        .withMessage("global"),
                () -> assertThatNullPointerException().isThrownBy(() -> encoder.globalSet(null))
                        .withMessage("global"),
                () -> assertThatNullPointerException().isThrownBy(() -> encoder.refNull(null))
                        .withMessage("type"),
                () -> assertThatNullPointerException().isThrownBy(() -> encoder.refFunc(null))
                        .withMessage("function"));
    }

    /**
     * Creates an encoder with every standardized feature enabled.
     *
     * @param type function signature
     * @return a new owner-thread-confined encoder
     */
    @NotNull
    private static BodyEncoder encoder(@NotNull final FuncType type) {
        return new BodyEncoder(new FakeBodyContext(WasmFeatures.wasm3()), 0, "f", type);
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
