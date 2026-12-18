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

import de.splatgames.aether.nodes.wasm.code.BlockCodeBuilder;
import de.splatgames.aether.nodes.wasm.code.BlockType;
import de.splatgames.aether.nodes.wasm.code.Catch;
import de.splatgames.aether.nodes.wasm.code.CodeBuilder;
import de.splatgames.aether.nodes.wasm.code.Label;
import de.splatgames.aether.nodes.wasm.feature.WasmFeatures;
import de.splatgames.aether.nodes.wasm.handle.FuncHandle;
import de.splatgames.aether.nodes.wasm.handle.TagHandle;
import de.splatgames.aether.nodes.wasm.handle.TypeHandle;
import de.splatgames.aether.nodes.wasm.type.AbsHeapType;
import de.splatgames.aether.nodes.wasm.type.FuncType;
import de.splatgames.aether.nodes.wasm.type.NumType;
import de.splatgames.aether.nodes.wasm.type.RefType;
import de.splatgames.aether.nodes.wasm.type.ValType;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.HexFormat;
import java.util.List;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies WebAssembly 3.0 exception instructions and {@code try_table} control.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class ExceptionInstructionsTest {

    @Test
    @DisplayName("encodes and executes a tagged catch")
    void encodesAndExecutesCatch() {
        final WasmModuleBuilder module = WasmModuleBuilder.create();
        final TagHandle failure = module.tag(
                "failure", FuncType.of(List.of(NumType.I32), List.of()));
        final FuncHandle check = module.function(
                "check",
                FuncType.of(List.of(NumType.I32), List.of(NumType.I32)),
                code -> code.block(BlockType.of(NumType.I32), caught -> caught
                        .tryTable(
                                BlockType.empty(),
                                List.of(new Catch.Tag(failure, caught.breakLabel())),
                                body -> body.localGet(body.param(0)).throwTag(failure))
                        .i32Const(0)));
        module.exportFunction("check", check);

        final byte[] bytes = module.build().bytes();

        assertAll(
                () -> assertThat(hex(bytes)).contains(
                        "00027f1f4001000000200008000b41000b0b"),
                () -> assertThat(ChicoryOracle.validationError(bytes)).isNull(),
                () -> assertThat(ChicoryOracle.run(bytes, "check", 7L)).containsExactly(7L));
    }

    @Test
    @DisplayName("rethrows a catch_all_ref exception into an outer tagged catch")
    void rethrowsWithThrowRef() {
        final WasmModuleBuilder module = WasmModuleBuilder.create();
        final TagHandle failure = module.tag(
                "failure", FuncType.of(List.of(NumType.I32), List.of()));
        final FuncHandle function = module.function(
                "rethrow",
                FuncType.of(List.of(NumType.I32), List.of(NumType.I32)),
                code -> code.block(BlockType.of(NumType.I32), outer -> outer
                        .tryTable(
                                BlockType.empty(),
                                List.of(new Catch.Tag(failure, outer.breakLabel())),
                                protectedCode -> protectedCode
                                        .block(BlockType.of(RefType.EXNREF), caught -> caught
                                                .tryTable(
                                                        BlockType.empty(),
                                                        List.of(new Catch.AllRef(caught.breakLabel())),
                                                        body -> body.localGet(body.param(0))
                                                                .throwTag(failure))
                                                .refNull(AbsHeapType.EXN))
                                        .throwRef())
                        .i32Const(0)));
        module.exportFunction("rethrow", function);

        final byte[] bytes = module.build().bytes();

        assertAll(
                () -> assertThat(hex(bytes)).contains("02691f40010300"),
                () -> assertThat(hex(bytes)).contains("d0690b0a"),
                () -> assertThat(ChicoryOracle.validationError(bytes)).isNull(),
                () -> assertThat(ChicoryOracle.run(bytes, "rethrow", 9L)).containsExactly(9L));
    }

    @Test
    @DisplayName("resolves catch depths outside the new try_table frame")
    void resolvesCatchDepthOutsideTryTable() {
        final WasmModuleBuilder functionTarget = WasmModuleBuilder.create();
        functionTarget.function("function", FuncType.empty(), code -> code.tryTable(
                BlockType.empty(),
                List.of(new Catch.All(functionLabel(code))),
                CodeBuilder::nop));
        final byte[] functionBytes = functionTarget.build().bytes();

        final WasmModuleBuilder enclosingBlock = WasmModuleBuilder.create();
        enclosingBlock.function(
                "block", FuncType.empty(), code -> code.block(BlockType.empty(), outer -> outer
                        .tryTable(
                                BlockType.of(NumType.I32),
                                List.of(new Catch.All(outer.breakLabel())),
                                body -> body.i32Const(1))
                        .drop()));
        final byte[] blockBytes = enclosingBlock.build().bytes();

        assertAll(
                () -> assertThat(hex(functionBytes)).contains("001f40010200010b0b"),
                () -> assertThat(hex(blockBytes)).contains("0002401f7f01020041010b1a0b0b"),
                () -> assertThat(ChicoryOracle.validationError(functionBytes)).isNull(),
                () -> assertThat(ChicoryOracle.validationError(blockBytes)).isNull());
    }

    @Test
    @DisplayName("allows a nested try_table catch to target an enclosing try_table label")
    void allowsNestedCatchToTargetEnclosingTryTable() {
        final WasmModuleBuilder module = WasmModuleBuilder.create();
        module.function(
                "nested", FuncType.empty(), code -> code.tryTable(
                        BlockType.empty(),
                        List.of(),
                        outer -> outer.tryTable(
                                BlockType.empty(),
                                List.of(new Catch.All(outer.breakLabel())),
                                CodeBuilder::nop)));

        final byte[] bytes = module.build().bytes();

        assertAll(
                () -> assertThat(hex(bytes)).contains("001f40001f40010200010b0b"),
                () -> assertThat(ChicoryOracle.validationError(bytes)).isNull());
    }

    @Test
    @DisplayName("encodes a typed try_table and makes its parameters available to the body")
    void encodesTypedTryTable() {
        final WasmModuleBuilder module = WasmModuleBuilder.create();
        final FuncType type = FuncType.of(List.of(NumType.I32), List.of(NumType.I32));
        final TypeHandle typeHandle = module.functionType(type);
        module.function(
                "typed", type, code -> code.block(BlockType.empty(), outer -> outer
                        .localGet(outer.param(0))
                        .tryTable(
                                BlockType.of(typeHandle),
                                List.of(new Catch.All(outer.breakLabel())),
                                body -> {
                                })
                        .drop())
                        .i32Const(0));

        final byte[] bytes = module.build().bytes();

        assertAll(
                () -> assertThat(hex(bytes)).contains("1f00010200"),
                () -> assertThat(ChicoryOracle.validationError(bytes)).isNull());
    }

    @Test
    @DisplayName("keeps catch clauses and duplicates in encounter order")
    void keepsClauseOrder() {
        final WasmModuleBuilder module = WasmModuleBuilder.create();
        final TagHandle first = module.tag("first", FuncType.empty());
        final TagHandle second = module.tag("second", FuncType.empty());
        module.function(
                "ordered", FuncType.empty(), code -> code.block(BlockType.empty(), outer -> outer
                        .block(BlockType.empty(), inner -> inner.tryTable(
                                BlockType.empty(),
                                List.of(
                                        new Catch.Tag(first, outer.breakLabel()),
                                        new Catch.Tag(second, inner.breakLabel()),
                                        new Catch.All(outer.breakLabel())),
                                CodeBuilder::nop))));
        final byte[] ordered = module.build().bytes();

        final WasmModuleBuilder duplicate = WasmModuleBuilder.create();
        duplicate.function(
                "duplicate", FuncType.empty(), code -> {
                    final Catch clause = new Catch.All(functionLabel(code));
                    code.tryTable(BlockType.empty(), List.of(clause, clause), CodeBuilder::nop);
                });
        final byte[] duplicated = duplicate.build().bytes();

        assertAll(
                () -> assertThat(hex(ordered)).contains("1f40030000010001000201"),
                () -> assertThat(hex(duplicated)).contains("1f400202000200"),
                () -> assertThat(ChicoryOracle.validationError(ordered)).isNull(),
                () -> assertThat(ChicoryOracle.validationError(duplicated)).isNull());
    }

    @Test
    @DisplayName("checks all handler payload shapes and reference subtyping")
    void checksHandlerPayloads() {
        final byte[] nullableCatchRef = catchRefModule(RefType.EXNREF);
        final RefType nonNullException = new RefType(false, AbsHeapType.EXN);
        final byte[] nonNullCatchRef = catchRefModule(nonNullException);
        final byte[] allRef = allRefModule(nonNullException);

        final WasmModuleBuilder subtype = WasmModuleBuilder.create();
        final FuncHandle value = subtype.function("value", FuncType.empty(), code -> {
        });
        final RefType nonNullFunction = new RefType(false, AbsHeapType.FUNC);
        final TagHandle precise = subtype.tag(
                "precise", FuncType.of(List.of(nonNullFunction), List.of()));
        subtype.function(
                "subtype",
                FuncType.of(List.of(), List.of(RefType.FUNCREF)),
                code -> code.block(BlockType.of(RefType.FUNCREF), caught -> caught.tryTable(
                                BlockType.empty(),
                                List.of(new Catch.Tag(precise, caught.breakLabel())),
                                body -> body.refFunc(value).throwTag(precise))
                        .unreachable()));
        final byte[] subtypeBytes = subtype.build().bytes();

        final WasmModuleBuilder mismatch = WasmModuleBuilder.create();
        final TagHandle nullable = mismatch.tag(
                "nullable", FuncType.of(List.of(RefType.FUNCREF), List.of()));
        assertThatThrownBy(() -> mismatch.function(
                        "mismatch",
                        FuncType.of(List.of(), List.of(nonNullFunction)),
                        code -> code.block(BlockType.of(nonNullFunction), caught -> caught.tryTable(
                                BlockType.empty(),
                                List.of(new Catch.Tag(nullable, caught.breakLabel())),
                                body -> body.unreachable()))))
                .isInstanceOf(WasmBuildException.class)
                .hasMessageContaining(
                        "catch clause 0 (catch) does not match its target label",
                        "expected [(ref func)]",
                        "actual [funcref]");

        final WasmModuleBuilder catchAll = WasmModuleBuilder.create();
        assertThatThrownBy(() -> catchAll.function(
                        "catchAll",
                        FuncType.of(List.of(), List.of(NumType.I32)),
                        code -> code.block(BlockType.of(NumType.I32), caught -> caught.tryTable(
                                BlockType.empty(),
                                List.of(new Catch.All(caught.breakLabel())),
                                body -> body.unreachable()))))
                .isInstanceOf(WasmBuildException.class)
                .hasMessageContaining(
                        "catch clause 0 (catch_all) does not match its target label",
                        "expected [i32]",
                        "actual []");

        assertAll(
                () -> assertThat(ChicoryOracle.validationError(nullableCatchRef)).isNull(),
                () -> assertThat(ChicoryOracle.validationError(nonNullCatchRef)).isNull(),
                () -> assertThat(ChicoryOracle.validationError(allRef)).isNull(),
                () -> assertThat(ChicoryOracle.validationError(subtypeBytes)).isNull());
    }

    @Test
    @DisplayName("leaves handler payload failures atomic and rejects all-ref payloads for numeric labels")
    void keepsHandlerPayloadFailuresAtomic() {
        final WasmModuleBuilder atomic = WasmModuleBuilder.create();
        atomic.function(
                "atomic",
                FuncType.of(List.of(), List.of(NumType.I32)),
                code -> code.block(BlockType.of(NumType.I32), outer -> {
                    final int offset = outer.bodyOffset();
                    final List<ValType> stack = outer.stack();
                    assertThatThrownBy(() -> outer.tryTable(
                                    BlockType.empty(),
                                    List.of(new Catch.All(outer.breakLabel())),
                                    CodeBuilder::unreachable))
                            .isInstanceOf(WasmBuildException.class)
                            .hasMessageContaining(
                                    "catch clause 0 (catch_all) does not match its target label",
                                    "expected [i32]",
                                    "actual []");
                    assertAll(
                            () -> assertThat(outer.bodyOffset()).isEqualTo(offset),
                            () -> assertThat(outer.stack()).containsExactlyElementsOf(stack));
                    outer.i32Const(7);
                }));
        final byte[] atomicBytes = atomic.build().bytes();

        final WasmModuleBuilder allRef = WasmModuleBuilder.create();
        assertThatThrownBy(() -> allRef.function(
                        "allRef",
                        FuncType.empty(),
                        code -> code.block(BlockType.of(NumType.I32), caught -> caught.tryTable(
                                BlockType.empty(),
                                List.of(new Catch.AllRef(caught.breakLabel())),
                                CodeBuilder::unreachable))))
                .isInstanceOf(WasmBuildException.class)
                .hasMessageContaining(
                        "catch clause 0 (catch_all_ref) does not match its target label",
                        "expected [i32]",
                        "actual [(ref exn)]");

        assertAll(
                () -> assertThat(hex(atomicBytes)).contains("00027f41070b0b"),
                () -> assertThat(ChicoryOracle.validationError(atomicBytes)).isNull());
    }

    @Test
    @DisplayName("copies a catch list before invoking the protected body callback")
    void copiesClauseList() {
        final WasmModuleBuilder module = WasmModuleBuilder.create();
        final List<Catch> catches = new ArrayList<>();
        module.function(
                "copy", FuncType.empty(), code -> code.block(BlockType.empty(), outer -> {
                    catches.add(new Catch.All(outer.breakLabel()));
                    outer.tryTable(BlockType.empty(), catches, body -> {
                        catches.clear();
                        body.nop();
                    });
                }));

        final byte[] bytes = module.build().bytes();

        assertAll(
                () -> assertThat(catches).isEmpty(),
                () -> assertThat(hex(bytes)).contains("1f40010200010b"),
                () -> assertThat(ChicoryOracle.validationError(bytes)).isNull());
    }

    @Test
    @DisplayName("rejects foreign tags and labels that are no longer open")
    void rejectsForeignTagAndClosedLabel() {
        final WasmModuleBuilder owner = WasmModuleBuilder.create();
        final TagHandle foreign = owner.tag("foreign", FuncType.empty());
        final WasmModuleBuilder module = WasmModuleBuilder.create();
        assertThatThrownBy(() -> module.function(
                        "foreign", FuncType.empty(), code -> code.tryTable(
                                BlockType.empty(),
                                List.of(new Catch.Tag(foreign, functionLabel(code))),
                                CodeBuilder::nop)))
                .isInstanceOf(WasmBuildException.class)
                .hasMessageContaining("tag $foreign belongs to another WasmModuleBuilder");

        final WasmModuleBuilder closed = WasmModuleBuilder.create();
        final AtomicReference<Label> label = new AtomicReference<>();
        assertThatThrownBy(() -> closed.function("closed", FuncType.empty(), code -> {
                    code.block(BlockType.empty(), block -> label.set(block.breakLabel()));
                    code.tryTable(
                            BlockType.empty(),
                            List.of(new Catch.All(label.get())),
                            CodeBuilder::nop);
                }))
                .isInstanceOf(WasmBuildException.class)
                .hasMessageContaining("try_table targets a label that is not open");
    }

    @Test
    @DisplayName("closes a begin-form try_table with an explicit end")
    void beginTryTableClosesWithEnd() {
        final WasmModuleBuilder module = WasmModuleBuilder.create();
        module.function("begin", FuncType.empty(), code -> {
            code.beginTryTable(
                    BlockType.empty(), List.of(new Catch.All(functionLabel(code))));
            code.nop();
            code.end();
        });

        final byte[] bytes = module.build().bytes();

        assertAll(
                () -> assertThat(hex(bytes)).contains("001f40010200010b0b"),
                () -> assertThat(ChicoryOracle.validationError(bytes)).isNull());
    }

    @Test
    @DisplayName("branches to the callback try_table label")
    void branchesToTryTableLabel() {
        final WasmModuleBuilder module = WasmModuleBuilder.create();
        module.function(
                "branch", FuncType.empty(),
                code -> code.tryTable(
                        BlockType.empty(), List.of(), body -> body.br(body.breakLabel())));

        final byte[] bytes = module.build().bytes();

        assertAll(
                () -> assertThat(hex(bytes)).contains("001f40000c000b0b"),
                () -> assertThat(ChicoryOracle.validationError(bytes)).isNull());
    }

    @Test
    @DisplayName("names tryTable in callback else failures and checks begin-form else typing")
    void namesTryTableInElseBranchFailure() {
        final WasmModuleBuilder callback = WasmModuleBuilder.create();
        callback.function("callback", FuncType.empty(), code -> code.tryTable(
                BlockType.empty(), List.of(), body -> {
                    assertThatThrownBy(body::elseBranch)
                            .isInstanceOf(WasmBuildException.class)
                            .hasMessageContaining(
                                    "elseBranch() cannot add an else branch to tryTable")
                            .hasMessageNotContaining("second callback");
                    body.nop();
                }));
        final byte[] callbackBytes = callback.build().bytes();

        final WasmModuleBuilder begin = WasmModuleBuilder.create();
        begin.function("begin", FuncType.empty(), code -> {
            code.beginTryTable(BlockType.empty(), List.of());
            assertThatThrownBy(code::elseBranch)
                    .isInstanceOf(WasmBuildException.class)
                    .hasMessageContaining(
                            "else requires an if without else as the innermost structured instruction");
            code.end();
        });
        final byte[] beginBytes = begin.build().bytes();

        assertAll(
                () -> assertThat(ChicoryOracle.validationError(callbackBytes)).isNull(),
                () -> assertThat(ChicoryOracle.validationError(beginBytes)).isNull());
    }

    @Test
    @DisplayName("validates one thousand nested callback-form try_table instructions")
    void validatesDeepTryTableNesting() {
        final WasmModuleBuilder module = WasmModuleBuilder.create();
        module.function("nested", FuncType.empty(), code -> nestTryTables(code, 1_000));

        final byte[] bytes = module.build().bytes();

        assertThat(ChicoryOracle.validationError(bytes)).isNull();
    }

    @Test
    @DisplayName("makes the current frame polymorphic after a tagged throw")
    void throwMakesFrameUnreachable() {
        final WasmModuleBuilder valid = WasmModuleBuilder.create();
        final TagHandle empty = valid.tag("empty", FuncType.empty());
        valid.function(
                "value",
                FuncType.of(List.of(), List.of(NumType.I32)),
                code -> code.throwTag(empty).i32Const(2));
        final byte[] validBytes = valid.build().bytes();

        final WasmModuleBuilder residue = WasmModuleBuilder.create();
        final TagHandle residueTag = residue.tag("empty", FuncType.empty());
        assertThatThrownBy(() -> residue.function(
                        "residue", FuncType.empty(), code -> code.i32Const(1).i64Const(2)
                                .throwTag(residueTag).i32Add()))
                .isInstanceOf(WasmBuildException.class)
                .hasMessageContaining(
                        "the body of function $residue ends with the wrong operand stack",
                        "expected []",
                        "actual [i32]");

        assertThat(ChicoryOracle.validationError(validBytes)).isNull();
    }

    @Test
    @DisplayName("rejects throw_ref on a function reference")
    void rejectsThrowRefOnFuncref() {
        final WasmModuleBuilder module = WasmModuleBuilder.create();

        assertThatThrownBy(() -> module.function(
                        "wrong", FuncType.empty(),
                        code -> code.refNull(AbsHeapType.FUNC).throwRef()))
                .isInstanceOf(WasmBuildException.class)
                .hasMessageContaining("instruction throw_ref", "expected [(ref null exn)]", "actual [funcref]");
    }

    @Test
    @DisplayName("gates every exception instruction")
    void gatesExceptions() {
        final WasmModuleBuilder table = WasmModuleBuilder.create(WasmFeatures.wasm2());
        assertThatThrownBy(() -> table.function(
                        "table", FuncType.empty(), code -> code.tryTable(
                                BlockType.empty(), List.of(), CodeBuilder::nop)))
                .isInstanceOf(WasmBuildException.class)
                .hasMessageContaining("try_table requires the EXCEPTIONS feature");

        final WasmModuleBuilder tagged = WasmModuleBuilder.create(WasmFeatures.wasm2());
        final TagHandle unresolved = new TagHandle(0, 0, "tag", FuncType.empty());
        assertThatThrownBy(() -> tagged.function(
                        "tagged", FuncType.empty(), code -> code.throwTag(unresolved)))
                .isInstanceOf(WasmBuildException.class)
                .hasMessageContaining("throw requires the EXCEPTIONS feature");

        final WasmModuleBuilder reference = WasmModuleBuilder.create(WasmFeatures.wasm2());
        assertThatThrownBy(() -> reference.function(
                        "reference", FuncType.empty(), CodeBuilder::throwRef))
                .isInstanceOf(WasmBuildException.class)
                .hasMessageContaining("throw_ref requires the EXCEPTIONS feature");

        final WasmModuleBuilder foreign = WasmModuleBuilder.create();
        final TagHandle foreignTag = foreign.tag("foreign", FuncType.empty());
        final WasmModuleBuilder clauses = WasmModuleBuilder.create(WasmFeatures.wasm2());
        assertThatThrownBy(() -> clauses.function(
                        "clauses", FuncType.empty(), code -> code.tryTable(
                                BlockType.empty(),
                                List.of(new Catch.Tag(foreignTag, functionLabel(code))),
                                CodeBuilder::nop)))
                .isInstanceOf(WasmBuildException.class)
                .hasMessageContaining("try_table requires the EXCEPTIONS feature")
                .hasMessageNotContaining("belongs to another WasmModuleBuilder");
    }

    @Test
    @DisplayName("rejects null exception instruction arguments before changing the body")
    @SuppressWarnings("DataFlowIssue")
    void rejectsNullArguments() {
        final WasmModuleBuilder module = WasmModuleBuilder.create();
        module.function("nulls", FuncType.empty(), code -> {
            assertAll(
                    () -> assertThatNullPointerException().isThrownBy(
                                    () -> code.tryTable(null, List.of(), body -> {
                                    }))
                            .withMessage("type"),
                    () -> assertThatNullPointerException().isThrownBy(
                                    () -> code.tryTable(BlockType.empty(), null, body -> {
                                    }))
                            .withMessage("catches"),
                    () -> assertThatNullPointerException().isThrownBy(
                                    () -> code.tryTable(BlockType.empty(), List.of(), null))
                            .withMessage("body"),
                    () -> assertThatNullPointerException().isThrownBy(
                                    () -> code.beginTryTable(null, List.of()))
                            .withMessage("type"),
                    () -> assertThatNullPointerException().isThrownBy(
                                    () -> code.beginTryTable(BlockType.empty(), null))
                            .withMessage("catches"),
                    () -> assertThatNullPointerException().isThrownBy(() -> code.throwTag(null))
                            .withMessage("tag"));
            final List<Catch> catches = new ArrayList<>();
            catches.add(null);
            assertThatNullPointerException().isThrownBy(
                            () -> code.tryTable(BlockType.empty(), catches, body -> {
                            }))
                    .withMessage("catches[0]");
            code.nop();
        });

        assertThat(ChicoryOracle.validationError(module.build().bytes())).isNull();
    }

    /**
     * Builds a module whose {@code catch_ref} targets an exception-reference result.
     *
     * @param exceptionType nullable or non-null exception-reference result
     * @return complete binary module
     */
    private static byte @NotNull [] catchRefModule(@NotNull final RefType exceptionType) {
        final WasmModuleBuilder module = WasmModuleBuilder.create();
        final TagHandle tag = module.tag(
                "value", FuncType.of(List.of(NumType.I32), List.of()));
        final TypeHandle results = module.functionType(
                FuncType.of(List.of(), List.of(NumType.I32, exceptionType)));
        module.function(
                "catchRef",
                FuncType.of(List.of(NumType.I32), List.of(NumType.I32, exceptionType)),
                code -> code.block(BlockType.of(results), caught -> caught.tryTable(
                                BlockType.empty(),
                                List.of(new Catch.TagRef(tag, caught.breakLabel())),
                                body -> body.localGet(body.param(0)).throwTag(tag))
                        .unreachable()));
        return module.build().bytes();
    }

    /**
     * Builds a module whose {@code catch_all_ref} targets an exception-reference result.
     *
     * @param exceptionType nullable or non-null exception-reference result
     * @return complete binary module
     */
    private static byte @NotNull [] allRefModule(@NotNull final RefType exceptionType) {
        final WasmModuleBuilder module = WasmModuleBuilder.create();
        final TypeHandle result = module.functionType(
                FuncType.of(List.of(), List.of(exceptionType)));
        module.function(
                "allRef",
                FuncType.of(List.of(), List.of(exceptionType)),
                code -> code.block(BlockType.of(result), caught -> caught.tryTable(
                                BlockType.empty(),
                                List.of(new Catch.AllRef(caught.breakLabel())),
                                CodeBuilder::unreachable)
                        .unreachable()));
        return module.build().bytes();
    }

    /**
     * Returns the outer function label exposed by a function body view.
     *
     * @param code function body view
     * @return open function label
     */
    @NotNull
    private static Label functionLabel(@NotNull final CodeBuilder code) {
        return ((BlockCodeBuilder) code).breakLabel();
    }

    /**
     * Adds nested {@code try_table} callbacks without allocating helper callbacks per level.
     *
     * @param code current body view
     * @param remaining number of levels left
     */
    private static void nestTryTables(@NotNull final CodeBuilder code, final int remaining) {
        if (remaining == 0) {
            return;
        }
        code.tryTable(
                BlockType.empty(), List.of(), nested -> nestTryTables(nested, remaining - 1));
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
