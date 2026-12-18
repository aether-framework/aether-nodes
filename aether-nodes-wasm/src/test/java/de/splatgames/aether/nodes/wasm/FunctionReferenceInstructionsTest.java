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
import de.splatgames.aether.nodes.wasm.code.Label;
import de.splatgames.aether.nodes.wasm.feature.WasmFeatures;
import de.splatgames.aether.nodes.wasm.handle.FuncHandle;
import de.splatgames.aether.nodes.wasm.handle.TypeHandle;
import de.splatgames.aether.nodes.wasm.type.AbsHeapType;
import de.splatgames.aether.nodes.wasm.type.FuncType;
import de.splatgames.aether.nodes.wasm.type.HeapType;
import de.splatgames.aether.nodes.wasm.type.NumType;
import de.splatgames.aether.nodes.wasm.type.RefType;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.HexFormat;
import java.util.List;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies typed function-reference calls, narrowing and conditional branches.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class FunctionReferenceInstructionsTest {

    @Test
    @DisplayName("encodes and executes call_ref with a typed function reference")
    void encodesAndExecutesCallRef() {
        final WasmModuleBuilder module = WasmModuleBuilder.create();
        final FuncType type = FuncType.of(List.of(NumType.I32), List.of(NumType.I32));
        final TypeHandle typeHandle = module.functionType(type);
        final FuncHandle doubled = module.function(
                "double", type,
                code -> code.localGet(code.param(0)).localGet(code.param(0)).i32Add());
        final FuncHandle caller = module.function(
                "caller", type,
                code -> code.localGet(code.param(0)).refFunc(doubled).callRef(typeHandle));
        module.exportFunction("caller", caller);
        final byte[] bytes = module.build().bytes();

        final WasmModuleBuilder nullable = WasmModuleBuilder.create();
        final TypeHandle emptyType = nullable.functionType(FuncType.empty());
        nullable.function(
                "nullable", FuncType.empty(),
                code -> code.refNull(new HeapType.Indexed(emptyType)).callRef(emptyType));
        final byte[] nullableBytes = nullable.build().bytes();

        assertAll(
                () -> assertThat(hex(bytes)).contains("2000d20014000b"),
                () -> assertThat(ChicoryOracle.validationError(bytes)).isNull(),
                () -> assertThat(ChicoryOracle.run(bytes, "caller", 21L)).containsExactly(42L),
                () -> assertThat(ChicoryOracle.validationError(nullableBytes)).isNull());
    }

    @Test
    @DisplayName("rejects funcref where call_ref needs its indexed reference type")
    void rejectsFuncrefForCallRef() {
        final WasmModuleBuilder module = WasmModuleBuilder.create();
        final TypeHandle type = module.functionType(FuncType.empty());

        assertThatThrownBy(() -> module.function(
                        "caller", FuncType.empty(), code -> code.refNull(AbsHeapType.FUNC).callRef(type)))
                .isInstanceOf(WasmBuildException.class)
                .hasMessageContaining("instruction call_ref", "operand type mismatch");
    }

    @Test
    @DisplayName("encodes ref.as_non_null and removes reference nullability")
    void encodesRefAsNonNull() {
        final WasmModuleBuilder module = WasmModuleBuilder.create();
        final RefType nonNullFunction = new RefType(false, AbsHeapType.FUNC);
        module.function(
                "nonnull",
                FuncType.of(List.of(RefType.FUNCREF), List.of(nonNullFunction)),
                code -> code.localGet(code.param(0)).refAsNonNull());

        final byte[] bytes = module.build().bytes();

        assertAll(
                () -> assertThat(hex(bytes)).contains("002000d40b"),
                () -> assertThat(ChicoryOracle.validationError(bytes)).isNull());
    }

    @Test
    @DisplayName("encodes br_on_null and executes both nullability paths")
    void encodesBranchOnNull() {
        final WasmModuleBuilder module = WasmModuleBuilder.create();
        final FuncHandle target = module.function("target", FuncType.empty(), code -> {
        });
        final FuncHandle function = module.function(
                "classify",
                FuncType.of(List.of(NumType.I32), List.of(NumType.I32)),
                code -> code.block(BlockType.of(NumType.I32), exit -> exit
                        .i32Const(1)
                        .localGet(exit.param(0))
                        .ifThenElse(
                                BlockType.of(RefType.FUNCREF),
                                nonNull -> nonNull.refFunc(target),
                                nullable -> nullable.refNull(AbsHeapType.FUNC))
                        .brOnNull(exit.breakLabel())
                        .drop()
                        .drop()
                        .i32Const(2)));
        module.exportFunction("classify", function);

        final byte[] bytes = module.build().bytes();

        assertAll(
                () -> assertThat(hex(bytes)).contains("d500"),
                () -> assertThat(ChicoryOracle.validationError(bytes)).isNull(),
                () -> assertThat(ChicoryOracle.run(bytes, "classify", 0L)).containsExactly(1L),
                () -> assertThat(ChicoryOracle.run(bytes, "classify", 1L)).containsExactly(2L));
    }

    @Test
    @DisplayName("encodes br_on_non_null and rejects incompatible labels and references")
    void encodesBranchOnNonNull() {
        final RefType nonNullFunction = new RefType(false, AbsHeapType.FUNC);
        final WasmModuleBuilder valid = WasmModuleBuilder.create();
        final FuncHandle target = valid.function("target", FuncType.empty(), code -> {
        });
        valid.function(
                "branch",
                FuncType.of(List.of(), List.of(nonNullFunction)),
                code -> code.refFunc(target).brOnNonNull(
                        ((de.splatgames.aether.nodes.wasm.code.BlockCodeBuilder) code).breakLabel())
                        .refFunc(target));
        final byte[] validBytes = valid.build().bytes();

        final WasmModuleBuilder nullable = WasmModuleBuilder.create();
        nullable.function(
                "nullable",
                FuncType.of(List.of(), List.of(RefType.FUNCREF)),
                code -> code.refNull(AbsHeapType.FUNC).brOnNonNull(
                        ((de.splatgames.aether.nodes.wasm.code.BlockCodeBuilder) code).breakLabel())
                        .refNull(AbsHeapType.FUNC));
        final byte[] nullableBytes = nullable.build().bytes();

        final WasmModuleBuilder prefixed = WasmModuleBuilder.create();
        final FuncHandle prefixTarget = prefixed.function("target", FuncType.empty(), code -> {
        });
        final RefType prefixedReference = new RefType(false, AbsHeapType.FUNC);
        prefixed.function(
                "prefixed",
                FuncType.of(List.of(), List.of(NumType.I32, prefixedReference)),
                code -> code.i32Const(7).refNull(AbsHeapType.FUNC).brOnNonNull(
                        ((de.splatgames.aether.nodes.wasm.code.BlockCodeBuilder) code).breakLabel())
                        .refFunc(prefixTarget));
        final byte[] prefixedBytes = prefixed.build().bytes();

        final WasmModuleBuilder empty = WasmModuleBuilder.create();
        assertThatThrownBy(() -> empty.function(
                        "empty", FuncType.empty(), code -> code.refNull(AbsHeapType.FUNC).brOnNonNull(
                                ((de.splatgames.aether.nodes.wasm.code.BlockCodeBuilder) code).breakLabel())))
                .isInstanceOf(WasmBuildException.class)
                .hasMessageContaining("br_on_non_null targets a label that carries no values");

        final WasmModuleBuilder numeric = WasmModuleBuilder.create();
        assertThatThrownBy(() -> numeric.function(
                        "numeric", FuncType.of(List.of(), List.of(NumType.I32)),
                        code -> code.refNull(AbsHeapType.FUNC).brOnNonNull(
                                ((de.splatgames.aether.nodes.wasm.code.BlockCodeBuilder) code).breakLabel())))
                .isInstanceOf(WasmBuildException.class)
                .hasMessageContaining("br_on_non_null targets a label whose last type is not a reference");

        final WasmModuleBuilder mismatch = WasmModuleBuilder.create();
        assertThatThrownBy(() -> mismatch.function(
                        "mismatch", FuncType.of(List.of(), List.of(nonNullFunction)),
                        code -> code.refNull(AbsHeapType.EXTERN).brOnNonNull(
                                ((de.splatgames.aether.nodes.wasm.code.BlockCodeBuilder) code).breakLabel())))
                .isInstanceOf(WasmBuildException.class)
                .hasMessageContaining("instruction br_on_non_null", "operand type mismatch");

        assertAll(
                () -> assertThat(hex(validBytes)).contains("d600"),
                () -> assertThat(ChicoryOracle.validationError(validBytes)).isNull(),
                () -> assertThat(hex(nullableBytes)).contains("d600"),
                () -> assertThat(ChicoryOracle.validationError(nullableBytes)).isNull(),
                () -> assertThat(hex(prefixedBytes)).contains("d600"),
                () -> assertThat(ChicoryOracle.validationError(prefixedBytes)).isNull());
    }

    @Test
    @DisplayName("preserves the specification's reference bottom after unreachable code")
    void followsSpecForReferenceBottom() {
        assertThatThrownBy(() -> function(code -> code.unreachable().refAsNonNull().i32Add()))
                .isInstanceOf(WasmBuildException.class)
                .hasMessageContaining("instruction i32.add", "operand type mismatch");
        assertThatThrownBy(() -> function(code -> code.unreachable().refAsNonNull()
                        .refAsNonNull().i32Const(1).select()))
                .isInstanceOf(WasmBuildException.class)
                .hasMessageContaining("select without a type requires two numeric or two vector operands");

        final byte[] drop = function(code -> code.unreachable().refAsNonNull().drop());
        final byte[] nullTest = function(code -> code.unreachable().refAsNonNull().refIsNull().drop());
        final byte[] typedSelect = function(
                FuncType.of(List.of(), List.of(RefType.FUNCREF)),
                code -> code.unreachable().refAsNonNull().refNull(AbsHeapType.FUNC)
                        .i32Const(1).select(RefType.FUNCREF));

        final RefType nonNullFunction = new RefType(false, AbsHeapType.FUNC);
        final WasmModuleBuilder branch = WasmModuleBuilder.create();
        branch.function(
                "branch",
                FuncType.of(List.of(), List.of(nonNullFunction)),
                code -> code.unreachable().brOnNull(
                        ((de.splatgames.aether.nodes.wasm.code.BlockCodeBuilder) code).breakLabel())
                        .returnValue());
        final byte[] branchBytes = branch.build().bytes();

        final WasmModuleBuilder numericBranch = WasmModuleBuilder.create();
        assertThatThrownBy(() -> numericBranch.function(
                        "numericBranch", FuncType.empty(), code -> code.unreachable().brOnNull(
                                ((de.splatgames.aether.nodes.wasm.code.BlockCodeBuilder) code).breakLabel()).i32Eqz()))
                .isInstanceOf(WasmBuildException.class)
                .hasMessageContaining("instruction i32.eqz", "operand type mismatch");

        assertAll(
                () -> assertThat(ChicoryOracle.validationError(drop)).isNull(),
                () -> assertThat(ChicoryOracle.validationError(nullTest)).isNull(),
                () -> assertThat(ChicoryOracle.validationError(typedSelect)).isNull(),
                () -> assertThat(ChicoryOracle.validationError(branchBytes)).isNull());
    }

    @Test
    @DisplayName("gates every typed function-reference instruction")
    void gatesFunctionReferences() {
        final WasmModuleBuilder module = WasmModuleBuilder.create(WasmFeatures.wasm2());
        final TypeHandle type = module.functionType(FuncType.empty());

        assertThatThrownBy(() -> module.function(
                        "call", FuncType.empty(), code -> code.callRef(type)))
                .isInstanceOf(WasmBuildException.class)
                .hasMessageContaining("call_ref requires the FUNCTION_REFERENCES feature");

        final WasmModuleBuilder narrowing = WasmModuleBuilder.create(WasmFeatures.wasm2());
        assertThatThrownBy(() -> narrowing.function(
                        "narrow", FuncType.empty(), code -> code.refAsNonNull()))
                .isInstanceOf(WasmBuildException.class)
                .hasMessageContaining("ref.as_non_null requires the FUNCTION_REFERENCES feature");

        final WasmModuleBuilder branch = WasmModuleBuilder.create(WasmFeatures.wasm2());
        assertThatThrownBy(() -> branch.function(
                        "branch", FuncType.empty(), code -> code.brOnNull(new Label())))
                .isInstanceOf(WasmBuildException.class)
                .hasMessageContaining("br_on_null requires the FUNCTION_REFERENCES feature");
    }

    @Test
    @DisplayName("rejects a closed label before emitting br_on_null")
    void rejectsClosedLabel() {
        final WasmModuleBuilder module = WasmModuleBuilder.create();
        final AtomicReference<Label> closed = new AtomicReference<>();

        assertThatThrownBy(() -> module.function(
                        "closed", FuncType.empty(), code -> {
                            code.block(BlockType.empty(), block -> closed.set(block.breakLabel()));
                            code.refNull(AbsHeapType.FUNC).brOnNull(closed.get());
                        }))
                .isInstanceOf(WasmBuildException.class)
                .hasMessageContaining("br_on_null targets a label that is not open");
    }

    /**
     * Builds one empty-result function module.
     *
     * @param body function body
     * @return complete binary module
     */
    private static byte @NotNull [] function(
            @NotNull final java.util.function.Consumer<de.splatgames.aether.nodes.wasm.code.CodeBuilder> body) {
        return function(FuncType.empty(), body);
    }

    /**
     * Builds one function module with a selected signature.
     *
     * @param type function signature
     * @param body function body
     * @return complete binary module
     */
    private static byte @NotNull [] function(@NotNull final FuncType type,
            @NotNull final java.util.function.Consumer<de.splatgames.aether.nodes.wasm.code.CodeBuilder> body) {
        final WasmModuleBuilder module = WasmModuleBuilder.create();
        module.function("f", type, body);
        return module.build().bytes();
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
