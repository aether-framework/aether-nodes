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
import de.splatgames.aether.nodes.wasm.TestHandles;
import de.splatgames.aether.nodes.wasm.WasmBuildException;
import de.splatgames.aether.nodes.wasm.WasmModuleBuilder;
import de.splatgames.aether.nodes.wasm.feature.WasmFeature;
import de.splatgames.aether.nodes.wasm.feature.WasmFeatures;
import de.splatgames.aether.nodes.wasm.handle.FuncHandle;
import de.splatgames.aether.nodes.wasm.handle.GlobalHandle;
import de.splatgames.aether.nodes.wasm.handle.TypeHandle;
import de.splatgames.aether.nodes.wasm.internal.ByteSink;
import de.splatgames.aether.nodes.wasm.internal.module.FakeConstContext;
import de.splatgames.aether.nodes.wasm.internal.module.FakeIndexResolver;
import de.splatgames.aether.nodes.wasm.internal.module.IndexResolver;
import de.splatgames.aether.nodes.wasm.internal.module.TypeRegistry;
import de.splatgames.aether.nodes.wasm.type.AbsHeapType;
import de.splatgames.aether.nodes.wasm.type.ArrayType;
import de.splatgames.aether.nodes.wasm.type.FieldType;
import de.splatgames.aether.nodes.wasm.type.FuncType;
import de.splatgames.aether.nodes.wasm.type.GlobalType;
import de.splatgames.aether.nodes.wasm.type.HeapType;
import de.splatgames.aether.nodes.wasm.type.Limits;
import de.splatgames.aether.nodes.wasm.type.Mutability;
import de.splatgames.aether.nodes.wasm.type.NumType;
import de.splatgames.aether.nodes.wasm.type.RefType;
import de.splatgames.aether.nodes.wasm.type.StorageType;
import de.splatgames.aether.nodes.wasm.type.StructType;
import de.splatgames.aether.nodes.wasm.type.TableType;
import de.splatgames.aether.nodes.wasm.type.ValType;
import de.splatgames.aether.nodes.wasm.type.VecType;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.util.HexFormat;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.catchThrowableOfType;
import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertTimeoutPreemptively;

/**
 * Verifies constant-expression checking, lifecycle and symbolic binary encoding.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class ConstExprEncoderTest {

    @Test
    @DisplayName("preserves scalar and vector bits in literal encodings")
    void encodesLiteralBits() {
        final FakeConstContext context = new FakeConstContext(WasmFeatures.wasm3());

        assertAll(
                () -> assertThat(hex(finish(context, NumType.I32, false,
                        encoder -> encoder.i32Const(Integer.MIN_VALUE)), new FakeIndexResolver(), context.types()))
                        .isEqualTo("4180808080780b"),
                () -> assertThat(hex(finish(context, NumType.I64, false,
                        encoder -> encoder.i64Const(-1L)), new FakeIndexResolver(), context.types()))
                        .isEqualTo("427f0b"),
                () -> assertThat(hex(finish(context, NumType.F32, false,
                        encoder -> encoder.f32ConstBits(0x7F800001)), new FakeIndexResolver(), context.types()))
                        .isEqualTo("430100807f0b"),
                () -> assertThat(hex(finish(context, NumType.F64, false,
                        encoder -> encoder.f64ConstBits(0x0102030405060708L)),
                        new FakeIndexResolver(), context.types()))
                        .isEqualTo("4408070605040302010b"),
                () -> assertThat(hex(finish(context, VecType.V128, false,
                        encoder -> encoder.v128Const(0x0706050403020100L, 0x0F0E0D0C0B0A0908L)),
                        new FakeIndexResolver(), context.types()))
                        .isEqualTo("fd0c000102030405060708090a0b0c0d0e0f0b"));
    }

    @Test
    @DisplayName("encodes all extended integer operations with their one-byte opcodes")
    void encodesExtendedIntegerOperations() {
        final FakeConstContext context = new FakeConstContext(WasmFeatures.wasm3());
        final ConstExpr i32 = finish(context, NumType.I32, false, encoder -> encoder
                .i32Const(7).i32Const(2).i32Add().i32Const(3).i32Sub().i32Const(4).i32Mul());
        final ConstExpr i64 = finish(context, NumType.I64, false, encoder -> encoder
                .i64Const(7).i64Const(2).i64Add().i64Const(3).i64Sub().i64Const(4).i64Mul());

        assertAll(
                () -> assertThat(hex(i32, new FakeIndexResolver(), context.types()))
                        .isEqualTo("410741026a41036b41046c0b"),
                () -> assertThat(hex(i64, new FakeIndexResolver(), context.types()))
                        .isEqualTo("420742027c42037d42047e0b"));
    }

    @Test
    @DisplayName("resolves reference, function and global operands only during encoding")
    void encodesSymbolicOperands() {
        final FakeConstContext context = new FakeConstContext(WasmFeatures.wasm3());
        final FuncHandle function = context.function("target", FuncType.empty());
        final GlobalHandle global = context.global(
                "base", new GlobalType(NumType.I32, Mutability.CONST), true);
        final TypeHandle functionType = context.functionTypeHandle(function);
        final FakeIndexResolver resolver = new FakeIndexResolver().put(function, 130).put(global, 129);

        final ConstExpr nullReference = finish(context, RefType.FUNCREF, false,
                encoder -> encoder.refNull(AbsHeapType.FUNC));
        final ConstExpr functionReference = finish(context, RefType.FUNCREF, false,
                encoder -> encoder.refFunc(function));
        final ConstExpr globalRead = finish(context, NumType.I32, false,
                encoder -> encoder.globalGet(global));

        assertAll(
                () -> assertThat(hex(nullReference, resolver, context.types())).isEqualTo("d0700b"),
                () -> assertThat(hex(functionReference, resolver, context.types())).isEqualTo("d282010b"),
                () -> assertThat(hex(globalRead, resolver, context.types())).isEqualTo("2381010b"),
                () -> assertThat(functionReference.referencedFunctions()).containsExactly(function),
                () -> assertThat(functionReference.type())
                        .isEqualTo(new RefType(false, new HeapType.Indexed(functionType))));
    }

    @Test
    @DisplayName("keeps duplicate function references in operation order")
    void recordsFunctionReferencesInOrder() {
        final FakeConstContext context = new FakeConstContext(WasmFeatures.wasm3());
        final FuncHandle first = context.function("first", FuncType.empty());
        final FuncHandle second = context.function("second", FuncType.empty());
        final ConstExprEncoder encoder = encoder(context, RefType.FUNCREF, false);
        encoder.refFunc(first).refFunc(second).refFunc(first);
        final WasmBuildException failure = catchThrowableOfType(WasmBuildException.class, encoder::finish);

        assertAll(
                () -> assertThat(failure.getMessage())
                        .isEqualTo("test expression must produce exactly one value of type funcref"
                                + " (instruction end, expected [funcref], actual "
                                + "[(ref $(func)) (ref $(func)) (ref $(func))])"),
                () -> assertThat(failure.actualStack()).hasSize(3));
    }

    @Test
    @DisplayName("accepts defined immutable globals only in eligible contexts with GC")
    void checksDefinedGlobalVisibility() {
        final FakeConstContext wasm3 = new FakeConstContext(WasmFeatures.wasm3());
        final GlobalHandle defined = wasm3.global(
                "defined", new GlobalType(NumType.I32, Mutability.CONST), false);
        final ConstExpr expression = finish(wasm3, NumType.I32, true, encoder -> encoder.globalGet(defined));
        final FakeIndexResolver resolver = new FakeIndexResolver().put(defined, 130);

        final FakeConstContext wasm2 = new FakeConstContext(WasmFeatures.wasm2());
        final GlobalHandle wasm2Defined = wasm2.global(
                "defined", new GlobalType(NumType.I32, Mutability.CONST), false);

        assertAll(
                () -> assertThat(hex(expression, resolver, wasm3.types())).isEqualTo("2382010b"),
                () -> assertThatThrownBy(() -> encoder(wasm3, NumType.I32, false).globalGet(defined))
                        .isInstanceOf(WasmBuildException.class)
                        .hasMessage("test expression may read only imported globals, but global $defined"
                                + " is defined in the module"),
                () -> assertThatThrownBy(() -> encoder(wasm2, NumType.I32, true).globalGet(wasm2Defined))
                        .isInstanceOf(WasmBuildException.class)
                        .hasMessageContaining("requires the GC feature"));
    }

    @Test
    @DisplayName("accepts imported immutable globals and rejects mutable globals")
    void checksImportedAndMutableGlobals() {
        final FakeConstContext context = new FakeConstContext(WasmFeatures.wasm2());
        final GlobalHandle imported = context.global(
                "imported", new GlobalType(NumType.I64, Mutability.CONST), true);
        final GlobalHandle mutable = context.global(
                "mutable", new GlobalType(NumType.I32, Mutability.VAR), true);

        final ConstExpr expression = finish(context, NumType.I64, false, encoder -> encoder.globalGet(imported));

        assertAll(
                () -> assertThat(expression.type()).isEqualTo(NumType.I64),
                () -> assertThatThrownBy(() -> encoder(context, NumType.I32, false).globalGet(mutable))
                        .isInstanceOf(WasmBuildException.class)
                        .hasMessage("global.get of the mutable global $mutable is not constant"));
    }

    @Test
    @DisplayName("reports final-stack failures with literal expected and actual stacks")
    void checksFinalStack() {
        final FakeConstContext context = new FakeConstContext(WasmFeatures.wasm3());

        final WasmBuildException empty = finishFailure(context, NumType.I32, encoder -> {
        });
        final WasmBuildException twoValues = finishFailure(
                context, NumType.I32, encoder -> encoder.i32Const(1).i32Const(2));
        final WasmBuildException wrongType = finishFailure(
                context, NumType.I32, encoder -> encoder.i64Const(1));

        assertAll(
                () -> assertThat(empty.getMessage()).isEqualTo(
                        "test expression must produce exactly one value of type i32"
                                + " (instruction end, expected [i32], actual [])"),
                () -> assertThat(twoValues.actualStack()).containsExactly(NumType.I32, NumType.I32),
                () -> assertThat(wrongType.expectedStack()).containsExactly(NumType.I32),
                () -> assertThat(wrongType.actualStack()).containsExactly(NumType.I64));
    }

    @Test
    @DisplayName("renders literal operand stacks when an operation has wrong operands")
    void checksOperationOperands() {
        final FakeConstContext context = new FakeConstContext(WasmFeatures.wasm3());
        final ConstExprEncoder encoder = encoder(context, NumType.I32, false);
        encoder.i64Const(1).i32Const(2);

        final WasmBuildException failure = catchThrowableOfType(WasmBuildException.class, encoder::i32Add);

        assertAll(
                () -> assertThat(failure.getMessage()).isEqualTo(
                        "i32.add expects [i32 i32] but test expression has [i64 i32] on the stack"
                                + " (instruction i32.add, expected [i32 i32], actual [i64 i32])"),
                () -> assertThat(failure.instruction()).isEqualTo("i32.add"),
                () -> assertThat(failure.expectedStack()).containsExactly(NumType.I32, NumType.I32),
                () -> assertThat(failure.actualStack()).containsExactly(NumType.I64, NumType.I32));
    }

    @Test
    @DisplayName("bounds rendered operand stacks while retaining their complete structured context")
    void boundsOperandFailureRendering() {
        final FakeConstContext context = new FakeConstContext(WasmFeatures.wasm3());
        final ConstExprEncoder encoder = encoder(context, NumType.I32, false);
        for (int index = 0; index < 1_000; index++) {
            encoder.i64Const(index);
        }
        encoder.i32Const(1);

        final WasmBuildException failure = catchThrowableOfType(WasmBuildException.class, encoder::i32Add);

        assertAll(
                () -> assertThat(failure.getMessage()).contains(
                        "i32.add expects [i32 i32] but test expression has [... i64 i64"),
                () -> assertThat(failure.getMessage()).doesNotContain("i64,"),
                () -> assertThat(failure.getMessage()).hasSizeLessThan(300),
                () -> assertThat(failure.actualStack()).hasSize(1_001));
    }

    @Test
    @DisplayName("accepts matching function subtypes and rejects unrelated indexed references")
    void checksFunctionReferenceResults() {
        final FakeConstContext context = new FakeConstContext(WasmFeatures.wasm3());
        final FuncHandle first = context.function("first", FuncType.empty());
        final FuncHandle second = context.function(
                "second", FuncType.of(List.of(NumType.I32), List.of()));
        final RefType firstType = new RefType(true, new HeapType.Indexed(context.functionTypeHandle(first)));
        final RefType secondType = new RefType(true, new HeapType.Indexed(context.functionTypeHandle(second)));

        final ConstExpr accepted = finish(context, RefType.FUNCREF, false, encoder -> encoder.refFunc(first));
        final WasmBuildException rejected = finishFailure(
                context, secondType, encoder -> encoder.refFunc(first));

        assertAll(
                () -> assertThat(accepted.type()).isEqualTo(new RefType(false, firstType.heapType())),
                () -> assertThat(rejected.actualStack()).containsExactly(new RefType(false, firstType.heapType())));
    }

    @Test
    @DisplayName("rejects foreign indexed heap types and unknown symbolic handles")
    void rejectsForeignHandles() {
        final FakeConstContext context = new FakeConstContext(WasmFeatures.wasm3());
        final TypeHandle foreignType = TestHandles.type(999, 1, "foreign");
        final FuncHandle foreignFunction = new FuncHandle(999, 2, "foreign", FuncType.empty());

        assertAll(
                () -> assertThatThrownBy(() -> encoder(context, RefType.FUNCREF, false)
                        .refNull(new HeapType.Indexed(foreignType)))
                        .isInstanceOf(WasmBuildException.class)
                        .hasMessageContaining("belongs to another WasmModuleBuilder"),
                () -> assertThatThrownBy(() -> encoder(context, RefType.FUNCREF, false).refFunc(foreignFunction))
                        .isInstanceOf(WasmBuildException.class)
                        .hasMessage("unknown or foreign func $foreign"));
    }

    @Test
    @DisplayName("carries nullability through GC reference conversions and encodes their subopcodes")
    void convertsReferenceDomains() {
        final FakeConstContext context = new FakeConstContext(WasmFeatures.wasm3());
        final ConstExpr nullableAny = finish(context, RefType.ANYREF, false,
                encoder -> encoder.refNull(AbsHeapType.EXTERN).anyConvertExtern());
        final GlobalHandle nonNullExternal = context.global(
                "external", new GlobalType(new RefType(false, AbsHeapType.EXTERN), Mutability.CONST), true);
        final ConstExpr nonNullAny = finish(context, new RefType(false, AbsHeapType.ANY), false,
                encoder -> encoder.globalGet(nonNullExternal).anyConvertExtern());
        final ConstExpr nullableExtern = finish(context, RefType.EXTERNREF, false,
                encoder -> encoder.refNull(AbsHeapType.ANY).externConvertAny());
        final ConstExpr i31 = finish(context, new RefType(false, AbsHeapType.I31), false,
                encoder -> encoder.i32Const(7).refI31());

        assertAll(
                () -> assertThat(nullableAny.type()).isEqualTo(RefType.ANYREF),
                () -> assertThat(nonNullAny.type()).isEqualTo(new RefType(false, AbsHeapType.ANY)),
                () -> assertThat(nullableExtern.type()).isEqualTo(RefType.EXTERNREF),
                () -> assertThat(hex(nullableAny, new FakeIndexResolver(), context.types()))
                        .isEqualTo("d06ffb1a0b"),
                () -> assertThat(hex(nullableExtern, new FakeIndexResolver(), context.types()))
                        .isEqualTo("d06efb1b0b"),
                () -> assertThat(hex(i31, new FakeIndexResolver(), context.types()))
                        .isEqualTo("4107fb1c0b"));
    }

    @Test
    @DisplayName("encodes every aggregate constant operation with its symbolic type index")
    void encodesAggregateOperations() {
        final FakeConstContext context = new FakeConstContext(WasmFeatures.wasm3());
        final TypeHandle structure = context.composite(
                "structure",
                new StructType(List.of(valueField(NumType.I32, Mutability.CONST))));
        final TypeHandle array = context.composite(
                "array",
                new ArrayType(valueField(NumType.I32, Mutability.CONST)));
        final RefType structureReference = new RefType(false, new HeapType.Indexed(structure));
        final RefType arrayReference = new RefType(false, new HeapType.Indexed(array));
        final ConstExpr structNew = finish(
                context, structureReference, false, expression -> expression.i32Const(3).structNew(structure));
        final ConstExpr structDefault = finish(
                context, structureReference, false, expression -> expression.structNewDefault(structure));
        final ConstExpr arrayNew = finish(
                context, arrayReference, false,
                expression -> expression.i32Const(7).i32Const(2).arrayNew(array));
        final ConstExpr arrayDefault = finish(
                context, arrayReference, false, expression -> expression.i32Const(2).arrayNewDefault(array));
        final ConstExpr arrayFixed = finish(
                context, arrayReference, false,
                expression -> expression.i32Const(7).i32Const(8).arrayNewFixed(array, 2));
        final FakeIndexResolver resolver = new FakeIndexResolver();

        assertAll(
                () -> assertThat(hex(structNew, resolver, context.types())).isEqualTo("4103fb00000b"),
                () -> assertThat(hex(structDefault, resolver, context.types())).isEqualTo("fb01000b"),
                () -> assertThat(hex(arrayNew, resolver, context.types())).isEqualTo("41074102fb06010b"),
                () -> assertThat(hex(arrayDefault, resolver, context.types())).isEqualTo("4102fb07010b"),
                () -> assertThat(hex(arrayFixed, resolver, context.types())).isEqualTo("41074108fb0801020b"),
                () -> assertThat(arrayFixed.maxArrayNewFixed()).isEqualTo(2));
    }

    @Test
    @DisplayName("checks aggregate defaults and huge fixed-array underflow without large allocation")
    void checksAggregateDefaultsAndRepeatedOperands() {
        final FakeConstContext context = new FakeConstContext(WasmFeatures.wasm3());
        final TypeHandle structure = context.composite(
                "structure",
                new StructType(List.of(valueField(
                        new RefType(false, AbsHeapType.ANY), Mutability.CONST))));
        final TypeHandle array = context.composite(
                "array",
                new ArrayType(valueField(new RefType(false, AbsHeapType.ANY), Mutability.CONST)));
        final TypeHandle values = context.composite(
                "values",
                new ArrayType(valueField(NumType.I32, Mutability.CONST)));
        final ConstExprEncoder repeated = encoder(
                context, new RefType(false, new HeapType.Indexed(values)), false);
        final WasmBuildException underflow = catchThrowableOfType(
                WasmBuildException.class,
                () -> repeated.arrayNewFixed(values, Integer.MAX_VALUE));

        assertAll(
                () -> assertThatThrownBy(() -> encoder(
                                context,
                                new RefType(false, new HeapType.Indexed(structure)),
                                false).structNewDefault(structure))
                        .isInstanceOf(WasmBuildException.class)
                        .hasMessage("struct.new_default requires defaultable fields, but field 0 of type $structure"
                                + " has the type (ref any) in test expression"),
                () -> assertThatThrownBy(() -> encoder(
                                context,
                                new RefType(false, new HeapType.Indexed(array)),
                                false).arrayNewDefault(array))
                        .isInstanceOf(WasmBuildException.class)
                        .hasMessage("array.new_default requires a defaultable element, but the element of type $array"
                                + " has the type (ref any) in test expression"),
                () -> assertThat(underflow.expectedStack()).hasSize(16).containsOnly(NumType.I32),
                () -> assertThat(underflow.actualStack()).isEmpty());
    }

    @Test
    @DisplayName("uses aggregate constants in a wrapped global and a non-null typed table")
    void validatesAggregateConstantsInDeclarations() {
        final WasmModuleBuilder module = WasmModuleBuilder.create();
        final TypeHandle structure = module.recGroup(group -> {
            final TypeHandle handle = group.reserve("structure");
            group.define(handle, true, List.of(), new StructType(List.of()));
        }).getFirst();
        final RefType structureReference = new RefType(false, new HeapType.Indexed(structure));
        module.global(
                "wrapped",
                new GlobalType(new RefType(false, AbsHeapType.EXTERN), Mutability.CONST),
                expression -> expression.structNew(structure).externConvertAny());
        module.table(
                "objects",
                new TableType(structureReference, Limits.of(1)),
                expression -> expression.structNew(structure));

        assertThat(ChicoryOracle.validationError(module.build().bytes())).isNull();
    }

    @Test
    @DisplayName("rejects invalid GC operands and aggregate operations on function types")
    void rejectsInvalidGcOperations() {
        final FakeConstContext context = new FakeConstContext(WasmFeatures.wasm3());
        final FuncHandle function = context.function("signature", FuncType.empty());
        final TypeHandle type = context.functionTypeHandle(function);
        final ConstExprEncoder i31 = encoder(context, new RefType(false, AbsHeapType.I31), false);
        i31.i64Const(1);

        assertAll(
                () -> assertThatThrownBy(i31::refI31)
                        .isInstanceOf(WasmBuildException.class)
                        .hasMessageContaining("ref.i31 expects [i32]"),
                () -> assertThatThrownBy(() -> encoder(context, RefType.ANYREF, false).structNew(type))
                        .isInstanceOf(WasmBuildException.class)
                        .hasMessage("struct.new requires a struct type, but type $(func) is a function type"),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> encoder(context, RefType.ARRAYREF, false).arrayNewFixed(type, -1))
                        .withMessage("count must be non-negative, but was -1"));
    }

    @Test
    @DisplayName("gates every extended-constant and GC member")
    void gatesExtendedAndGcOperations() {
        final WasmFeatures noExtended = WasmFeatures.wasm3().without(WasmFeature.EXTENDED_CONST);
        final FakeConstContext extendedContext = new FakeConstContext(noExtended);
        final List<InstructionCall> extended = List.of(
                encoder -> encoder.i32Add(), encoder -> encoder.i32Sub(), encoder -> encoder.i32Mul(),
                encoder -> encoder.i64Add(), encoder -> encoder.i64Sub(), encoder -> encoder.i64Mul());

        final WasmFeatures noGc = WasmFeatures.wasm3().without(WasmFeature.GC);
        final FakeConstContext gcContext = new FakeConstContext(noGc);
        final FuncHandle function = gcContext.function("signature", FuncType.empty());
        final TypeHandle type = gcContext.functionTypeHandle(function);
        final List<InstructionCall> gc = List.of(
                encoder -> encoder.structNew(type), encoder -> encoder.structNewDefault(type),
                encoder -> encoder.arrayNew(type), encoder -> encoder.arrayNewDefault(type),
                encoder -> encoder.arrayNewFixed(type, 0), encoder -> encoder.refI31(),
                encoder -> encoder.anyConvertExtern(), encoder -> encoder.externConvertAny());

        assertAll(
                () -> assertThat(extended).allSatisfy(call -> assertThatThrownBy(
                        () -> call.apply(encoder(extendedContext, NumType.I32, false)))
                        .isInstanceOf(WasmBuildException.class)
                        .hasMessageContaining("requires the EXTENDED_CONST feature")),
                () -> assertThat(gc).allSatisfy(call -> assertThatThrownBy(
                        () -> call.apply(encoder(gcContext, NumType.I32, false)))
                        .isInstanceOf(WasmBuildException.class)
                        .hasMessageContaining("requires the GC feature")));
    }

    @Test
    @DisplayName("gates vector and reference operations independently")
    void gatesVectorAndReferenceOperations() {
        final FakeConstContext noSimd = new FakeConstContext(
                WasmFeatures.wasm3().without(WasmFeature.SIMD));
        final FakeConstContext noReferences = new FakeConstContext(
                WasmFeatures.wasm3().without(WasmFeature.REFERENCE_TYPES));
        final FuncHandle function = noReferences.function("f", FuncType.empty());

        assertAll(
                () -> assertThatThrownBy(() -> encoder(noSimd, VecType.V128, false).v128Const(0, 0))
                        .isInstanceOf(WasmBuildException.class)
                        .hasMessageContaining("requires the SIMD feature"),
                () -> assertThatThrownBy(() -> encoder(noReferences, RefType.FUNCREF, false)
                        .refNull(AbsHeapType.FUNC))
                        .isInstanceOf(WasmBuildException.class)
                        .hasMessageContaining("requires the REFERENCE_TYPES feature"),
                () -> assertThatThrownBy(() -> encoder(noReferences, RefType.FUNCREF, false).refFunc(function))
                        .isInstanceOf(WasmBuildException.class)
                        .hasMessageContaining("requires the REFERENCE_TYPES feature"));
    }

    @Test
    @DisplayName("closes after finish, failed finish and explicit close")
    void enforcesLifecycle() {
        final FakeConstContext context = new FakeConstContext(WasmFeatures.wasm3());
        final ConstExprEncoder finished = encoder(context, NumType.I32, false);
        finished.i32Const(1);
        finished.finish();
        final ConstExprEncoder failed = encoder(context, NumType.I32, false);
        assertThatThrownBy(failed::finish).isInstanceOf(WasmBuildException.class);
        final ConstExprEncoder closed = encoder(context, NumType.I32, false);
        closed.close();
        closed.close();

        assertAll(
                () -> assertThatThrownBy(() -> finished.i32Const(2))
                        .isInstanceOf(IllegalStateException.class)
                        .hasMessage("the constant expression builder of test expression is closed"),
                () -> assertThatThrownBy(failed::finish)
                        .isInstanceOf(IllegalStateException.class)
                        .hasMessage("the constant expression builder of test expression is closed"),
                () -> assertThatThrownBy(() -> closed.i32Const(2))
                        .isInstanceOf(IllegalStateException.class)
                        .hasMessage("the constant expression builder of test expression is closed"));
    }

    @Test
    @DisplayName("rejects open encoder use from another thread with a bounded join")
    void enforcesOwnerThread() {
        assertTimeoutPreemptively(Duration.ofSeconds(60), () -> {
            final FakeConstContext context = new FakeConstContext(WasmFeatures.wasm3());
            final ConstExprEncoder encoder = encoder(context, NumType.I32, false);
            final CountDownLatch start = new CountDownLatch(1);
            final AtomicReference<Throwable> result = new AtomicReference<>();
            final Thread worker = new Thread(() -> {
                try {
                    if (!start.await(2, java.util.concurrent.TimeUnit.SECONDS)) {
                        result.set(new AssertionError("start latch did not open"));
                        return;
                    }
                    encoder.i32Const(1);
                } catch (final Throwable failure) {
                    result.set(failure);
                }
            }, "const-worker");
            worker.start();
            start.countDown();
            worker.join(60_000);

            assertAll(
                    () -> assertThat(worker.isAlive()).isFalse(),
                    () -> assertThat(result.get()).isInstanceOf(WasmBuildException.class)
                            .hasMessageContaining("confined to thread")
                            .hasMessageContaining("called from thread const-worker"));
        });
    }

    /**
     * Creates a value-backed aggregate field.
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
     * Creates a test encoder with a fixed subject.
     *
     * @param context module context
     * @param expected expected final type
     * @param definedGlobalsVisible defined-global visibility
     * @return the new encoder
     */
    @NotNull
    private static ConstExprEncoder encoder(@NotNull final FakeConstContext context,
            @NotNull final ValType expected,
            final boolean definedGlobalsVisible) {
        return new ConstExprEncoder(context, "test expression", expected, definedGlobalsVisible);
    }

    /**
     * Runs and finishes one expression.
     *
     * @param context module context
     * @param expected expected final type
     * @param definedGlobalsVisible defined-global visibility
     * @param call expression calls
     * @return the checked expression
     */
    @NotNull
    private static ConstExpr finish(@NotNull final FakeConstContext context,
            @NotNull final ValType expected,
            final boolean definedGlobalsVisible,
            @NotNull final InstructionCall call) {
        final ConstExprEncoder encoder = encoder(context, expected, definedGlobalsVisible);
        call.apply(encoder);
        return encoder.finish();
    }

    /**
     * Runs an expression and returns its expected finish failure.
     *
     * @param context module context
     * @param expected expected final type
     * @param call expression calls
     * @return the structured failure
     */
    @NotNull
    private static WasmBuildException finishFailure(@NotNull final FakeConstContext context,
            @NotNull final ValType expected,
            @NotNull final InstructionCall call) {
        final ConstExprEncoder encoder = encoder(context, expected, false);
        call.apply(encoder);
        return catchThrowableOfType(WasmBuildException.class, encoder::finish);
    }

    /**
     * Encodes one checked expression as lower-case hexadecimal bytes.
     *
     * @param expression checked symbolic expression
     * @param resolver final index resolver
     * @param types type registry
     * @return lower-case hexadecimal bytes
     */
    @NotNull
    private static String hex(@NotNull final ConstExpr expression,
            @NotNull final IndexResolver resolver,
            @NotNull final TypeRegistry types) {
        final ByteSink sink = new ByteSink();
        expression.encode(sink, resolver, types);
        return HexFormat.of().formatHex(sink.toByteArray());
    }

    /**
     * Applies one or more expression-builder calls.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @FunctionalInterface
    private interface InstructionCall {

        /**
         * Applies calls to an encoder.
         *
         * @param encoder target encoder
         */
        void apply(@NotNull final ConstExprEncoder encoder);
    }
}
