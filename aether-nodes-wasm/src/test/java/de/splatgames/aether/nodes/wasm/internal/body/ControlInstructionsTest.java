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
import de.splatgames.aether.nodes.wasm.code.BlockCodeBuilder;
import de.splatgames.aether.nodes.wasm.code.BlockType;
import de.splatgames.aether.nodes.wasm.code.CodeBuilder;
import de.splatgames.aether.nodes.wasm.code.Label;
import de.splatgames.aether.nodes.wasm.code.Local;
import de.splatgames.aether.nodes.wasm.code.NumericOp;
import de.splatgames.aether.nodes.wasm.feature.WasmFeatures;
import de.splatgames.aether.nodes.wasm.handle.FuncHandle;
import de.splatgames.aether.nodes.wasm.handle.TypeHandle;
import de.splatgames.aether.nodes.wasm.internal.module.FakeBodyContext;
import de.splatgames.aether.nodes.wasm.type.AbsHeapType;
import de.splatgames.aether.nodes.wasm.type.FuncType;
import de.splatgames.aether.nodes.wasm.type.NumType;
import de.splatgames.aether.nodes.wasm.type.RefType;
import de.splatgames.aether.nodes.wasm.type.StructType;
import de.splatgames.aether.nodes.wasm.type.ValType;
import de.splatgames.aether.nodes.wasm.type.VecType;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HexFormat;
import java.util.List;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.catchThrowableOfType;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies structured-control bytes, labels, callback lifecycle and poisoning.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class ControlInstructionsTest {

    @Test
    @DisplayName("encodes callback and begin forms with identical delimiters")
    void encodesCallbackAndBeginForms() {
        final BodyEncoder callback = encoder(FuncType.of(List.of(), List.of(NumType.I32)));
        callback.i32Const(1);
        callback.ifThenElse(
                BlockType.of(NumType.I32),
                thenCode -> thenCode.i32Const(2),
                elseCode -> elseCode.i32Const(3));

        final BodyEncoder begin = encoder(FuncType.of(List.of(), List.of(NumType.I32)));
        begin.i32Const(1);
        begin.beginIf(BlockType.of(NumType.I32));
        begin.i32Const(2);
        begin.elseBranch();
        begin.i32Const(3);
        begin.end();

        assertAll(
                () -> assertThat(hex(callback.finish().bytes())).isEqualTo("004101047f41020541030b0b"),
                () -> assertThat(hex(begin.finish().bytes())).isEqualTo("004101047f41020541030b0b"));
    }

    @Test
    @DisplayName("validates and executes a scalar callback-form control module")
    void executesControlModule() {
        final WasmModuleBuilder module = WasmModuleBuilder.create();
        final FuncHandle function = module.function(
                "choose",
                FuncType.of(List.of(), List.of(NumType.I32)),
                code -> code.i32Const(1).ifThenElse(
                        BlockType.of(NumType.I32),
                        thenCode -> thenCode.i32Const(7),
                        elseCode -> elseCode.i32Const(9)));
        module.exportFunction("choose", function);
        final byte[] bytes = module.build().bytes();

        assertAll(
                () -> assertThat(ChicoryOracle.validationError(bytes)).isNull(),
                () -> assertThat(ChicoryOracle.run(bytes, "choose")).containsExactly(7L));
    }

    @Test
    @DisplayName("uses typed loop parameters for branches and results for fall-through")
    void checksTypedLoopLabelTypes() {
        final WasmModuleBuilder module = WasmModuleBuilder.create();
        final TypeHandle loopType = module.functionType(
                FuncType.of(List.of(NumType.I32), List.of(NumType.I64)));
        final FuncHandle function = module.function(
                "loop",
                FuncType.of(List.of(NumType.I32), List.of(NumType.I64)),
                code -> code.localGet(code.param(0)).loop(BlockType.of(loopType), loop -> loop
                        .i32Const(0)
                        .brIf(loop.breakLabel())
                        .numeric(NumericOp.I64_EXTEND_I32_S)));
        module.exportFunction("loop", function);

        final byte[] bytes = module.build().bytes();

        assertAll(
                () -> assertThat(ChicoryOracle.validationError(bytes)).isNull(),
                () -> assertThat(ChicoryOracle.run(bytes, "loop", 5L)).containsExactly(5L));
    }

    @Test
    @DisplayName("restores typed conditional parameters before the else callback")
    void restoresTypedConditionalParametersForElseCallback() {
        final WasmModuleBuilder module = WasmModuleBuilder.create();
        final TypeHandle conditionalType = module.functionType(
                FuncType.of(List.of(NumType.I32), List.of(NumType.I64)));
        final FuncHandle function = module.function(
                "conditional",
                FuncType.of(List.of(NumType.I32, NumType.I32), List.of(NumType.I64)),
                code -> code.localGet(code.param(1)).localGet(code.param(0)).ifThenElse(
                        BlockType.of(conditionalType),
                        thenCode -> thenCode.drop().i64Const(2),
                        elseCode -> elseCode.drop().i64Const(3)));
        module.exportFunction("conditional", function);

        final byte[] bytes = module.build().bytes();

        assertAll(
                () -> assertThat(ChicoryOracle.validationError(bytes)).isNull(),
                () -> assertThat(ChicoryOracle.run(bytes, "conditional", 1L, 7L)).containsExactly(2L),
                () -> assertThat(ChicoryOracle.run(bytes, "conditional", 0L, 7L)).containsExactly(3L));
    }

    @Test
    @DisplayName("resets non-defaultable locals before an else callback")
    void resetsLocalInitializationForElseCallback() {
        final WasmModuleBuilder module = WasmModuleBuilder.create();
        final FuncHandle referenced = module.function("ref", FuncType.empty(), code -> {
        });
        final RefType nonNullFunction = new RefType(false, AbsHeapType.FUNC);

        assertThatThrownBy(() -> module.function(
                        "local",
                        FuncType.of(List.of(NumType.I32), List.of()),
                        code -> {
                            final Local local = code.newLocal(nonNullFunction, "local");
                            code.localGet(code.param(0)).ifThenElse(
                                    BlockType.empty(),
                                    thenCode -> thenCode.refFunc(referenced).localSet(local),
                                    elseCode -> elseCode.localGet(local));
                        }))
                .isInstanceOf(WasmBuildException.class)
                .hasMessageContaining("local.get of the uninitialized non-defaultable local 1");
    }

    @Test
    @DisplayName("poisons a one-armed conditional whose parameters cannot supply its results")
    void poisonsInvalidOneArmedConditional() {
        final BodyEncoder encoder = encoder(FuncType.of(List.of(), List.of(NumType.I32)));
        encoder.i32Const(1);

        final WasmBuildException failure = catchThrowableOfType(
                WasmBuildException.class,
                () -> encoder.ifThenElse(
                        BlockType.of(NumType.I32),
                        thenCode -> thenCode.i32Const(2),
                        null));

        assertAll(
                () -> assertThat(failure.getMessage()).contains(
                        "the if at offset 2 has no else branch, so its parameters must match its results",
                        "instruction end"),
                () -> assertThatThrownBy(encoder::nop)
                        .isInstanceOf(IllegalStateException.class)
                        .hasMessage("the code builder of function $f is unusable because the structured instruction"
                                + " at offset 2 failed"));
    }

    @Test
    @DisplayName("keeps explicit end and else operations within their own frame forms")
    void rejectsMixedFrameFormsAtomically() {
        final BodyEncoder encoder = encoder(FuncType.empty());
        encoder.block(BlockType.empty(), block -> {
            assertThatThrownBy(block::end)
                    .isInstanceOf(WasmBuildException.class)
                    .hasMessageContaining("ends when its callback returns");
            block.nop();
        });
        encoder.i32Const(1);
        encoder.ifThenElse(BlockType.empty(), branch -> {
            assertThatThrownBy(branch::elseBranch)
                    .isInstanceOf(WasmBuildException.class)
                    .hasMessageContaining("cannot add an else branch to ifThenElse");
        }, null);

        final BodyEncoder begin = encoder(FuncType.empty());
        begin.beginBlock(BlockType.empty());
        assertThatThrownBy(begin::elseBranch)
                .isInstanceOf(WasmBuildException.class)
                .hasMessageContaining("else requires an if without else");
        begin.end();
        assertThatThrownBy(begin::elseBranch)
                .isInstanceOf(WasmBuildException.class)
                .hasMessageContaining("elseBranch() has no open if");

        assertAll(
                () -> assertThat(hex(encoder.finish().bytes())).isEqualTo("000240010b410104400b0b"),
                () -> assertThat(hex(begin.finish().bytes())).isEqualTo("0002400b0b"));
    }

    @Test
    @DisplayName("rejects a second else delimiter without changing the open else frame")
    void rejectsSecondElse() {
        final BodyEncoder encoder = encoder(FuncType.empty());
        encoder.i32Const(1);
        encoder.beginIf(BlockType.empty());
        encoder.elseBranch();

        assertThatThrownBy(encoder::elseBranch)
                .isInstanceOf(WasmBuildException.class)
                .hasMessageContaining("else requires an if without else");
        encoder.end();

        assertThat(hex(encoder.finish().bytes())).isEqualTo("0041010440050b0b");
    }

    @Test
    @DisplayName("poisons a callback that returns with a begin-form frame open")
    void poisonsCallbackWithOpenFrame() {
        final BodyEncoder encoder = encoder(FuncType.empty());

        final WasmBuildException failure = catchThrowableOfType(
                WasmBuildException.class,
                () -> encoder.block(
                        BlockType.empty(),
                        block -> block.beginLoop(BlockType.empty())));

        assertAll(
                () -> assertThat(failure.getMessage()).contains(
                        "the block at offset 0 ended its callback with 1 structured instruction still open"),
                () -> assertThatThrownBy(encoder::nop)
                        .isInstanceOf(IllegalStateException.class)
                        .hasMessageContaining("structured instruction at offset 0 failed"));
    }

    @Test
    @DisplayName("reports a begin-form frame left open when the body returns")
    void rejectsOpenFrameAtFinish() {
        final BodyEncoder encoder = encoder(FuncType.empty());
        encoder.beginLoop(BlockType.empty());

        assertThatThrownBy(encoder::finish)
                .isInstanceOf(WasmBuildException.class)
                .hasMessageContaining("returned with 1 structured instruction still open");
    }

    @Test
    @DisplayName("propagates the exact callback exception and leaves the body poisoned")
    void propagatesCallbackFailure() {
        final BodyEncoder encoder = encoder(FuncType.empty());
        final IllegalStateException boom = new IllegalStateException("boom");

        final Throwable caught = org.assertj.core.api.Assertions.catchThrowable(
                () -> encoder.block(BlockType.empty(), block -> {
                    throw boom;
                }));

        assertAll(
                () -> assertThat(caught).isSameAs(boom),
                () -> assertThatThrownBy(encoder::nop)
                        .isInstanceOf(IllegalStateException.class)
                        .hasMessageContaining("structured instruction at offset 0 failed"));
    }

    @Test
    @DisplayName("reports a caught nested callback failure as an unusable body")
    void reportsCaughtNestedCallbackFailureAsPoisoned() {
        final BodyEncoder encoder = encoder(FuncType.empty());

        assertThatThrownBy(() -> encoder.block(BlockType.empty(), outer -> {
            try {
                outer.block(BlockType.empty(), inner -> {
                    throw new IllegalStateException("boom");
                });
            } catch (final IllegalStateException ignored) {
                assertThat(ignored).hasMessage("boom");
            }
        }))
                .isInstanceOf(IllegalStateException.class)
                .hasMessage("the code builder of function $f is unusable because the structured instruction at offset 2"
                        + " failed");
    }

    @Test
    @DisplayName("closes callback labels and rejects foreign and caller-created labels")
    void enforcesLabelOwnershipAndLifetime() {
        final BodyEncoder encoder = encoder(FuncType.empty());
        final AtomicReference<Label> closed = new AtomicReference<>();
        final AtomicReference<BlockCodeBuilder> closedView = new AtomicReference<>();
        encoder.block(BlockType.empty(), block -> {
            closed.set(block.breakLabel());
            closedView.set(block);
        });
        final BodyEncoder other = encoder(FuncType.empty());
        final Label foreign = ((BlockCodeBuilder) other.builder()).breakLabel();

        assertAll(
                () -> assertThatThrownBy(() -> encoder.br(closed.get()))
                        .isInstanceOf(WasmBuildException.class)
                        .hasMessageContaining("targets a label that is not open"),
                () -> assertThatThrownBy(() -> encoder.br(foreign))
                        .isInstanceOf(WasmBuildException.class)
                        .hasMessageContaining("targets a label that is not open"),
                () -> assertThatThrownBy(() -> encoder.br(new Label()))
                        .isInstanceOf(WasmBuildException.class)
                        .hasMessageContaining("targets a label that is not open"),
                () -> assertThatThrownBy(() -> closedView.get().breakLabel())
                        .isInstanceOf(IllegalStateException.class)
                        .hasMessageContaining("is closed"));
    }

    @Test
    @DisplayName("reports only values above the innermost structured frame in stack snapshots")
    void reportsInnermostFrameStack() {
        final BodyEncoder encoder = encoder(FuncType.empty());
        final CodeBuilder outer = encoder.builder();
        final AtomicReference<List<ValType>> innerStack = new AtomicReference<>();
        final AtomicReference<List<ValType>> outerStack = new AtomicReference<>();
        outer.i32Const(1).i32Const(2).block(BlockType.empty(), block -> {
            innerStack.set(block.stack());
            outerStack.set(outer.stack());
        });
        final List<ValType> outerAfterBlock = outer.stack();
        outer.drop().drop();

        assertAll(
                () -> assertThat(innerStack.get()).isEmpty(),
                () -> assertThat(outerStack.get()).isEmpty(),
                () -> assertThat(outerAfterBlock).containsExactly(NumType.I32, NumType.I32),
                () -> assertThat(hex(encoder.finish().bytes())).isEqualTo("004101410202400b1a1a0b"));
    }

    @Test
    @DisplayName("allows an outer view to append while an inner callback is active")
    void allowsOuterViewInsideInnerCallback() {
        final BodyEncoder encoder = encoder(FuncType.empty());
        final CodeBuilder outer = encoder.builder();
        outer.block(BlockType.empty(), block -> block.loop(
                BlockType.empty(),
                loop -> outer.nop()));

        assertThat(hex(encoder.finish().bytes())).isEqualTo("0002400340010b0b0b");
    }

    @Test
    @DisplayName("encodes an empty branch table and branches to the function label")
    void encodesBranchTargets() {
        final BodyEncoder table = encoder(FuncType.empty());
        table.block(BlockType.empty(), block -> block.i32Const(0).brTable(List.of(), block.breakLabel()));

        final BodyEncoder function = encoder(FuncType.of(List.of(), List.of(NumType.I32)));
        final BlockCodeBuilder top = (BlockCodeBuilder) function.builder();
        top.i32Const(7).br(top.breakLabel());

        assertAll(
                () -> assertThat(hex(table.finish().bytes())).isEqualTo("00024041000e00000b0b"),
                () -> assertThat(hex(function.finish().bytes())).isEqualTo("0041070c000b"));
    }

    @Test
    @DisplayName("checks branch-table arity and copies caller target lists")
    void checksBranchTableArityAndCopiesTargets() {
        final BodyEncoder arityMismatch = encoder(FuncType.empty());
        arityMismatch.block(BlockType.of(NumType.I32), outer -> {
            outer.block(BlockType.empty(), inner -> {
                assertThatThrownBy(() -> inner.brTable(List.of(inner.breakLabel()), outer.breakLabel()))
                        .isInstanceOf(WasmBuildException.class)
                        .hasMessageContaining("br_table target 0 carries 0 values, but the default target carries 1");
            });
            outer.i32Const(1);
        });
        arityMismatch.drop();

        final BodyEncoder copied = encoder(FuncType.empty());
        copied.block(BlockType.empty(), block -> {
            final List<Label> targets = new ArrayList<>();
            targets.add(block.breakLabel());
            block.i32Const(0).brTable(targets, block.breakLabel());
            targets.clear();
        });

        assertAll(
                () -> assertThat(hex(arityMismatch.finish().bytes())).isEqualTo("00027f02400b41010b1a0b"),
                () -> assertThat(hex(copied.finish().bytes())).isEqualTo("00024041000e0100000b0b"));
    }

    @Test
    @DisplayName("names a null branch-table element and does not consume the condition")
    void rejectsNullBranchTableElement() {
        final BodyEncoder encoder = encoder(FuncType.empty());
        final Label function = ((BlockCodeBuilder) encoder.builder()).breakLabel();
        final List<Label> targets = new ArrayList<>();
        targets.add(null);

        assertThatThrownBy(() -> encoder.brTable(targets, function))
                .isInstanceOf(NullPointerException.class)
                .hasMessage("targets[0]");
        assertThat(encoder.bodyOffset()).isZero();
    }

    @Test
    @DisplayName("names the innermost callback form when rejecting an else branch")
    void namesCallbackFormInElseBranchFailure() {
        final BodyEncoder encoder = encoder(FuncType.empty());
        encoder.block(BlockType.empty(), block -> assertThatThrownBy(block::elseBranch)
                .isInstanceOf(WasmBuildException.class)
                .hasMessageContaining("cannot add an else branch to block"));

        assertThat(hex(encoder.finish().bytes())).isEqualTo("0002400b0b");
    }

    @Test
    @DisplayName("gates block value types before opening a frame")
    void gatesBlockTypes() {
        final BodyEncoder wasm1 = new BodyEncoder(
                new FakeBodyContext(WasmFeatures.wasm1()),
                0,
                "f",
                FuncType.empty());

        assertThatThrownBy(() -> wasm1.beginBlock(BlockType.of(VecType.V128)))
                .isInstanceOf(WasmBuildException.class)
                .hasMessageContaining("the block type of block requires the SIMD feature");
        assertThat(wasm1.bodyOffset()).isZero();
    }

    @Test
    @DisplayName("rejects a non-function composite as a typed block type")
    void rejectsNonFunctionTypedBlockType() {
        final FakeBodyContext context = new FakeBodyContext(WasmFeatures.wasm3());
        final TypeHandle structure = new TypeHandle(211, 1, "structure");
        context.setTestComposite(structure, new StructType(List.of()));
        final BodyEncoder encoder = new BodyEncoder(context, 0, "f", FuncType.empty());

        assertAll(
                () -> assertThatThrownBy(() -> encoder.beginBlock(BlockType.of(structure)))
                        .isInstanceOf(WasmBuildException.class)
                        .hasMessageContaining(
                                "needs a function type as its block type, but type $structure is a struct type"),
                () -> assertThat(encoder.bodyOffset()).isZero());
    }

    @Test
    @DisplayName("propagates a function callback failure and records the failed body")
    void propagatesModuleCallbackFailure() {
        final WasmModuleBuilder module = WasmModuleBuilder.create();
        final IllegalStateException boom = new IllegalStateException("boom");

        final Throwable caught = org.assertj.core.api.Assertions.catchThrowable(
                () -> module.function("failed", FuncType.empty(), code -> {
                    throw boom;
                }));

        assertAll(
                () -> assertThat(caught).isSameAs(boom),
                () -> assertThatThrownBy(module::build)
                        .isInstanceOf(WasmBuildException.class)
                        .hasMessage("function $failed has no body: encoding its body failed"));
    }

    @Test
    @DisplayName("encodes type-index block types with signed LEB boundary values")
    void encodesTypeIndexBlockTypes() {
        final WasmModuleBuilder sixtyThree = WasmModuleBuilder.create();
        for (int count = 1; count <= 63; count++) {
            sixtyThree.functionType(FuncType.of(Collections.nCopies(count, NumType.I32), List.of()));
        }
        final TypeHandle type63 = sixtyThree.functionType(FuncType.empty());
        sixtyThree.function("f", FuncType.empty(), code -> code.block(BlockType.of(type63), block -> {
        }));
        final byte[] sixtyThreeBytes = sixtyThree.build().bytes();

        final WasmModuleBuilder sixtyFour = WasmModuleBuilder.create();
        for (int count = 1; count <= 64; count++) {
            sixtyFour.functionType(FuncType.of(Collections.nCopies(count, NumType.I32), List.of()));
        }
        final TypeHandle type64 = sixtyFour.functionType(FuncType.empty());
        sixtyFour.function("f", FuncType.empty(), code -> code.block(BlockType.of(type64), block -> {
        }));
        final byte[] sixtyFourBytes = sixtyFour.build().bytes();

        assertAll(
                () -> assertThat(hex(sixtyThreeBytes)).contains("00023f0b0b"),
                () -> assertThat(ChicoryOracle.validationError(sixtyThreeBytes)).isNull(),
                () -> assertThat(hex(sixtyFourBytes)).contains("0002c0000b0b"),
                () -> assertThat(ChicoryOracle.validationError(sixtyFourBytes)).isNull());
    }

    @Test
    @DisplayName("rejects type-index block types before emitting an instruction")
    void gatesAndOwnsTypeIndexBlockTypes() {
        final WasmModuleBuilder wasm1 = WasmModuleBuilder.create(WasmFeatures.wasm1());
        final TypeHandle wasm1Type = wasm1.functionType(FuncType.empty());
        assertThatThrownBy(() -> wasm1.function(
                        "f",
                        FuncType.empty(),
                        code -> code.block(BlockType.of(wasm1Type), block -> {
                        })))
                .isInstanceOf(WasmBuildException.class)
                .hasMessageContaining("block with a type-index block type requires the MULTI_VALUE feature");

        final WasmModuleBuilder owner = WasmModuleBuilder.create();
        final TypeHandle foreignType = owner.functionType(FuncType.empty());
        final WasmModuleBuilder other = WasmModuleBuilder.create();
        assertThatThrownBy(() -> other.function(
                        "f",
                        FuncType.empty(),
                        code -> code.block(BlockType.of(foreignType), block -> {
                        })))
                .isInstanceOf(WasmBuildException.class)
                .hasMessageContaining("belongs to another WasmModuleBuilder");
    }

    @Test
    @DisplayName("checks a one-armed conditional with a typed block result")
    void rejectsOneArmedTypedConditional() {
        final WasmModuleBuilder module = WasmModuleBuilder.create();
        final TypeHandle result = module.functionType(FuncType.of(List.of(), List.of(NumType.I32)));

        assertThatThrownBy(() -> module.function(
                        "f",
                        FuncType.empty(),
                        code -> code.i32Const(1).ifThenElse(
                                BlockType.of(result),
                                thenCode -> thenCode.i32Const(2),
                                null)))
                .isInstanceOf(WasmBuildException.class)
                .hasMessageContaining("has no else branch, so its parameters must match its results");
    }

    @Test
    @DisplayName("handles fifty thousand begin-form blocks without recursion")
    void handlesDeepBeginFormNesting() {
        final BodyEncoder encoder = encoder(FuncType.empty());
        for (int depth = 0; depth < 50_000; depth++) {
            encoder.beginBlock(BlockType.empty());
        }
        for (int depth = 0; depth < 50_000; depth++) {
            encoder.end();
        }

        final EncodedBody body = encoder.finish();

        assertAll(
                () -> assertThat(body.size()).isEqualTo(150_002),
                () -> assertThat(body.bytes()[0]).isZero(),
                () -> assertThat(body.bytes()[body.size() - 1]).isEqualTo((byte) 0x0B));
    }

    @Test
    @DisplayName("validates one thousand nested callback-form blocks")
    void validatesDeepCallbackFormNesting() {
        final WasmModuleBuilder module = WasmModuleBuilder.create();
        module.function("nested", FuncType.empty(), code -> nest(code, 1_000));

        final byte[] bytes = module.build().bytes();

        assertThat(ChicoryOracle.validationError(bytes)).isNull();
    }

    private static void nest(@NotNull final CodeBuilder code, final int remaining) {
        if (remaining == 0) {
            return;
        }
        code.block(BlockType.empty(), nested -> nest(nested, remaining - 1));
    }

    /**
     * Creates an encoder with the full feature profile.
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
