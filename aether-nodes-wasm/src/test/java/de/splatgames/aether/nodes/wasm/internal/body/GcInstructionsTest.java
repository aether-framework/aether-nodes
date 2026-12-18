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

import de.splatgames.aether.nodes.wasm.WasmBuildException;
import de.splatgames.aether.nodes.wasm.WasmModuleBuilder;
import de.splatgames.aether.nodes.wasm.code.BlockType;
import de.splatgames.aether.nodes.wasm.code.CodeBuilder;
import de.splatgames.aether.nodes.wasm.code.Label;
import de.splatgames.aether.nodes.wasm.feature.WasmFeature;
import de.splatgames.aether.nodes.wasm.feature.WasmFeatures;
import de.splatgames.aether.nodes.wasm.handle.DataHandle;
import de.splatgames.aether.nodes.wasm.handle.ElemHandle;
import de.splatgames.aether.nodes.wasm.handle.TypeHandle;
import de.splatgames.aether.nodes.wasm.internal.module.FakeBodyContext;
import de.splatgames.aether.nodes.wasm.type.AbsHeapType;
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
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.Arrays;
import java.util.HexFormat;
import java.util.List;
import java.util.function.Consumer;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies WebAssembly GC instruction bytes, stack rules, feature gates and handle checks.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public class GcInstructionsTest {

    /**
     * Test-only defined type identity encoded as index zero.
     */
    @NotNull
    private static final TypeHandle TYPE = new TypeHandle(701, 0, "t");

    /**
     * Test-only passive data identity encoded as index zero.
     */
    @NotNull
    private static final DataHandle DATA = new DataHandle(701, 1, "data");

    /**
     * Test-only passive element identity encoded as index zero.
     */
    @NotNull
    private static final ElemHandle ELEMENT = new ElemHandle(701, 2, "elements");

    @Test
    @DisplayName("writes every structure and equality instruction opcode")
    void writesStructureInstructionBytes() {
        final StructType structure = structure();

        final BodyEncoder refEq = encoder(structure);
        refEq.refNull(AbsHeapType.EQ);
        refEq.refNull(AbsHeapType.EQ);

        final BodyEncoder structNew = encoder(structure);
        structNew.i32Const(1);
        structNew.i32Const(2);

        final BodyEncoder structGet = encoder(structure);
        structGet.structNewDefault(TYPE);

        final BodyEncoder structGetSigned = encoder(structure);
        structGetSigned.structNewDefault(TYPE);

        final BodyEncoder structGetUnsigned = encoder(structure);
        structGetUnsigned.structNewDefault(TYPE);

        final BodyEncoder structSet = encoder(structure);
        structSet.structNewDefault(TYPE);
        structSet.i32Const(3);

        assertAll(
                () -> assertThat(instruction(refEq, BodyEncoder::refEq, BodyEncoder::drop)).isEqualTo("d3"),
                () -> assertThat(instruction(structNew, body -> body.structNew(TYPE), BodyEncoder::drop))
                        .isEqualTo("fb0000"),
                () -> assertThat(instruction(
                        encoder(structure), body -> body.structNewDefault(TYPE), BodyEncoder::drop))
                        .isEqualTo("fb0100"),
                () -> assertThat(instruction(
                        structGet, body -> body.structGet(TYPE, 0), BodyEncoder::drop))
                        .isEqualTo("fb020000"),
                () -> assertThat(instruction(
                        structGetSigned, body -> body.structGet(TYPE, 1, true), BodyEncoder::drop))
                        .isEqualTo("fb030001"),
                () -> assertThat(instruction(
                        structGetUnsigned, body -> body.structGet(TYPE, 1, false), BodyEncoder::drop))
                        .isEqualTo("fb040001"),
                () -> assertThat(instruction(
                        structSet, body -> body.structSet(TYPE, 1), body -> {
                        })).isEqualTo("fb050001"));
    }

    @Test
    @DisplayName("writes every array construction and access instruction opcode")
    void writesArrayConstructionAndAccessBytes() {
        final ArrayType values = valueArray(Mutability.VAR);
        final ArrayType packed = packedArray(Mutability.VAR);
        final ArrayType references = referenceArray(Mutability.VAR);

        final BodyEncoder arrayNew = encoder(values);
        arrayNew.i32Const(7);
        arrayNew.i32Const(2);

        final BodyEncoder arrayNewDefault = encoder(values);
        arrayNewDefault.i32Const(2);

        final BodyEncoder arrayNewFixed = encoder(values);
        arrayNewFixed.i32Const(7);
        arrayNewFixed.i32Const(8);

        final BodyEncoder arrayNewData = encoder(values);
        arrayNewData.i32Const(0);
        arrayNewData.i32Const(2);

        final BodyEncoder arrayNewElem = encoder(references);
        arrayNewElem.i32Const(0);
        arrayNewElem.i32Const(1);

        final BodyEncoder arrayGet = encoder(values);
        arrayGet.i32Const(1);
        arrayGet.arrayNewDefault(TYPE);
        arrayGet.i32Const(0);

        final BodyEncoder arrayGetSigned = encoder(packed);
        arrayGetSigned.i32Const(1);
        arrayGetSigned.arrayNewDefault(TYPE);
        arrayGetSigned.i32Const(0);

        final BodyEncoder arrayGetUnsigned = encoder(packed);
        arrayGetUnsigned.i32Const(1);
        arrayGetUnsigned.arrayNewDefault(TYPE);
        arrayGetUnsigned.i32Const(0);

        final BodyEncoder arraySet = encoder(values);
        arraySet.i32Const(1);
        arraySet.arrayNewDefault(TYPE);
        arraySet.i32Const(0);
        arraySet.i32Const(9);

        final BodyEncoder arrayLen = encoder(values);
        arrayLen.i32Const(1);
        arrayLen.arrayNewDefault(TYPE);

        assertAll(
                () -> assertThat(instruction(arrayNew, body -> body.arrayNew(TYPE), BodyEncoder::drop))
                        .isEqualTo("fb0600"),
                () -> assertThat(instruction(
                        arrayNewDefault, body -> body.arrayNewDefault(TYPE), BodyEncoder::drop))
                        .isEqualTo("fb0700"),
                () -> assertThat(instruction(
                        arrayNewFixed, body -> body.arrayNewFixed(TYPE, 2), BodyEncoder::drop))
                        .isEqualTo("fb080002"),
                () -> assertThat(instruction(
                        arrayNewData, body -> body.arrayNewData(TYPE, DATA), BodyEncoder::drop))
                        .isEqualTo("fb090000"),
                () -> assertThat(instruction(
                        arrayNewElem, body -> body.arrayNewElem(TYPE, ELEMENT), BodyEncoder::drop))
                        .isEqualTo("fb0a0000"),
                () -> assertThat(instruction(arrayGet, body -> body.arrayGet(TYPE), BodyEncoder::drop))
                        .isEqualTo("fb0b00"),
                () -> assertThat(instruction(
                        arrayGetSigned, body -> body.arrayGet(TYPE, true), BodyEncoder::drop))
                        .isEqualTo("fb0c00"),
                () -> assertThat(instruction(
                        arrayGetUnsigned, body -> body.arrayGet(TYPE, false), BodyEncoder::drop))
                        .isEqualTo("fb0d00"),
                () -> assertThat(instruction(arraySet, body -> body.arraySet(TYPE), body -> {
                })).isEqualTo("fb0e00"),
                () -> assertThat(instruction(arrayLen, BodyEncoder::arrayLen, BodyEncoder::drop))
                        .isEqualTo("fb0f"));
    }

    @Test
    @DisplayName("writes every bulk array instruction opcode")
    void writesBulkArrayInstructionBytes() {
        final ArrayType values = valueArray(Mutability.VAR);
        final ArrayType references = referenceArray(Mutability.VAR);

        final BodyEncoder fill = encoder(values);
        pushValueArray(fill);
        fill.i32Const(0);
        fill.i32Const(7);
        fill.i32Const(1);

        final BodyEncoder copy = encoder(values);
        pushValueArray(copy);
        copy.i32Const(0);
        pushValueArray(copy);
        copy.i32Const(0);
        copy.i32Const(1);

        final BodyEncoder initData = encoder(values);
        pushValueArray(initData);
        initData.i32Const(0);
        initData.i32Const(0);
        initData.i32Const(1);

        final BodyEncoder initElement = encoder(references);
        initElement.i32Const(1);
        initElement.arrayNewDefault(TYPE);
        initElement.i32Const(0);
        initElement.i32Const(0);
        initElement.i32Const(1);

        assertAll(
                () -> assertThat(instruction(fill, body -> body.arrayFill(TYPE), body -> {
                })).isEqualTo("fb1000"),
                () -> assertThat(instruction(copy, body -> body.arrayCopy(TYPE, TYPE), body -> {
                })).isEqualTo("fb110000"),
                () -> assertThat(instruction(initData, body -> body.arrayInitData(TYPE, DATA), body -> {
                })).isEqualTo("fb120000"),
                () -> assertThat(instruction(
                        initElement, body -> body.arrayInitElem(TYPE, ELEMENT), body -> {
                        })).isEqualTo("fb130000"));
    }

    @Test
    @DisplayName("writes every cast, conversion and i31 instruction opcode")
    void writesReferenceInstructionBytes() {
        final StructType structure = structure();
        final RefType nonNullStruct = new RefType(false, AbsHeapType.STRUCT);

        final BodyEncoder testNonNull = encoder(structure);
        testNonNull.refNull(AbsHeapType.ANY);
        final BodyEncoder testNullable = encoder(structure);
        testNullable.refNull(AbsHeapType.ANY);
        final BodyEncoder castNonNull = encoder(structure);
        castNonNull.refNull(AbsHeapType.ANY);
        final BodyEncoder castNullable = encoder(structure);
        castNullable.refNull(AbsHeapType.ANY);

        final BodyEncoder toAny = encoder(structure);
        toAny.refNull(AbsHeapType.EXTERN);
        final BodyEncoder toExtern = encoder(structure);
        toExtern.refNull(AbsHeapType.ANY);
        final BodyEncoder refI31 = encoder(structure);
        refI31.i32Const(1);
        final BodyEncoder i31Signed = encoder(structure);
        i31Signed.refNull(AbsHeapType.I31);
        final BodyEncoder i31Unsigned = encoder(structure);
        i31Unsigned.refNull(AbsHeapType.I31);

        assertAll(
                () -> assertThat(instruction(
                        testNonNull, body -> body.refTest(nonNullStruct), BodyEncoder::drop))
                        .isEqualTo("fb146b"),
                () -> assertThat(instruction(
                        testNullable, body -> body.refTest(RefType.STRUCTREF), BodyEncoder::drop))
                        .isEqualTo("fb156b"),
                () -> assertThat(instruction(
                        castNonNull, body -> body.refCast(nonNullStruct), BodyEncoder::drop))
                        .isEqualTo("fb166b"),
                () -> assertThat(instruction(
                        castNullable, body -> body.refCast(RefType.STRUCTREF), BodyEncoder::drop))
                        .isEqualTo("fb176b"),
                () -> assertThat(castBranchInstruction(false)).isEqualTo("fb1803006e6b"),
                () -> assertThat(castBranchInstruction(true)).isEqualTo("fb1903006e6b"),
                () -> assertThat(instruction(toAny, BodyEncoder::anyConvertExtern, BodyEncoder::drop))
                        .isEqualTo("fb1a"),
                () -> assertThat(instruction(toExtern, BodyEncoder::externConvertAny, BodyEncoder::drop))
                        .isEqualTo("fb1b"),
                () -> assertThat(instruction(refI31, BodyEncoder::refI31, BodyEncoder::drop))
                        .isEqualTo("fb1c"),
                () -> assertThat(instruction(
                        i31Signed, body -> body.i31Get(true), BodyEncoder::drop))
                        .isEqualTo("fb1d"),
                () -> assertThat(instruction(
                        i31Unsigned, body -> body.i31Get(false), BodyEncoder::drop))
                        .isEqualTo("fb1e"));
    }

    @Test
    @DisplayName("checks packed field access, mutation and field-index failures")
    void checksStructureRules() {
        final BodyEncoder packedPlain = encoder(structure());
        final BodyEncoder unpackedSigned = encoder(structure());
        final BodyEncoder packedSet = encoder(structure());
        packedSet.structNewDefault(TYPE);
        packedSet.i32Const(300);
        packedSet.structSet(TYPE, 1);
        packedSet.finish();

        final BodyEncoder tooLarge = encoder(structure());

        assertAll(
                () -> assertThatThrownBy(() -> packedPlain.structGet(TYPE, 1))
                        .isInstanceOf(WasmBuildException.class)
                        .hasMessageContaining(
                                "struct.get cannot read the packed field 1 of type $t; use the signed overload"),
                () -> assertThatThrownBy(() -> unpackedSigned.structGet(TYPE, 0, true))
                        .isInstanceOf(WasmBuildException.class)
                        .hasMessageContaining(
                                "struct.get_s requires a packed field, but field 0 of type $t has the type i32"),
                () -> assertThatIllegalArgumentException().isThrownBy(() -> tooLarge.structGet(TYPE, -1))
                        .withMessage("field must be non-negative, but was -1"),
                () -> assertThatThrownBy(() -> tooLarge.structGet(TYPE, Integer.MAX_VALUE))
                        .isInstanceOf(WasmBuildException.class)
                        .hasMessageContaining(
                                "struct.get field 2147483647 is out of range for type $t with 2 fields"));
    }

    @Test
    @DisplayName("checks aggregate defaultability, mutability, storage and kind rules")
    void checksAggregateRules() {
        final StructType nonDefaultStruct = new StructType(List.of(valueField(
                new RefType(false, AbsHeapType.ANY), Mutability.CONST)));
        final ArrayType nonDefaultArray = new ArrayType(valueField(
                new RefType(false, AbsHeapType.ANY), Mutability.CONST));
        final BodyEncoder structDefault = encoder(nonDefaultStruct);
        final BodyEncoder arrayDefault = encoder(nonDefaultArray);

        final BodyEncoder immutableSet = encoder(valueArray(Mutability.CONST));
        final BodyEncoder wrongDataStorage = encoder(referenceArray(Mutability.VAR));
        final BodyEncoder wrongElementStorage = encoder(valueArray(Mutability.VAR));
        final BodyEncoder wrongStructKind = encoder(valueArray(Mutability.VAR));

        assertAll(
                () -> assertThatThrownBy(() -> structDefault.structNewDefault(TYPE))
                        .isInstanceOf(WasmBuildException.class)
                        .hasMessageContaining(
                                "struct.new_default requires defaultable fields, but field 0 of type $t"
                                        + " has the type (ref any)"),
                () -> assertThatThrownBy(() -> arrayDefault.arrayNewDefault(TYPE))
                        .isInstanceOf(WasmBuildException.class)
                        .hasMessageContaining(
                                "array.new_default requires a defaultable element, but the element of type $t"
                                        + " has the type (ref any)"),
                () -> assertThatThrownBy(() -> immutableSet.arraySet(TYPE))
                        .isInstanceOf(WasmBuildException.class)
                        .hasMessageContaining(
                                "array.set requires a mutable element, but type $t has an immutable element"),
                () -> assertThatThrownBy(() -> wrongDataStorage.arrayNewData(TYPE, DATA))
                        .isInstanceOf(WasmBuildException.class)
                        .hasMessageContaining(
                                "array.new_data requires a numeric or vector element, but type $t"
                                        + " has the element type anyref"),
                () -> assertThatThrownBy(() -> wrongElementStorage.arrayNewElem(TYPE, ELEMENT))
                        .isInstanceOf(WasmBuildException.class)
                        .hasMessageContaining(
                                "array.new_elem requires a reference element, but type $t has the element type i32"),
                () -> assertThatThrownBy(() -> wrongStructKind.structNew(TYPE))
                        .isInstanceOf(WasmBuildException.class)
                        .hasMessageContaining("struct.new needs a struct type, but type $t is an array type"));
    }

    @Test
    @DisplayName("rejects struct.set on an immutable field with its literal rule message")
    void rejectsStructSetOnImmutableField() {
        final BodyEncoder encoder = encoder(structure());

        assertThatThrownBy(() -> encoder.structSet(TYPE, 0))
                .isInstanceOf(WasmBuildException.class)
                .hasMessage(
                        "struct.set requires a mutable field, but field 0 of type $t is immutable"
                                + " (function $gc, offset 0, instruction struct.set, expected [], actual [])");
    }

    @Test
    @DisplayName("rejects array reads with the wrong packed-element overload")
    void rejectsArrayReadsWithWrongPackedElementOverload() {
        final BodyEncoder packed = encoder(packedArray(Mutability.VAR));
        final BodyEncoder unpackedSigned = encoder(valueArray(Mutability.VAR));
        final BodyEncoder unpackedUnsigned = encoder(valueArray(Mutability.VAR));

        assertAll(
                () -> assertThatThrownBy(() -> packed.arrayGet(TYPE))
                        .isInstanceOf(WasmBuildException.class)
                        .hasMessage(
                                "array.get cannot read the packed element of type $t; use the signed overload"
                                        + " (function $gc, offset 0, instruction array.get, expected [], actual [])"),
                () -> assertThatThrownBy(() -> unpackedSigned.arrayGet(TYPE, true))
                        .isInstanceOf(WasmBuildException.class)
                        .hasMessage(
                                "array.get_s requires a packed element, but the element of type $t has the type i32"
                                        + " (function $gc, offset 0, instruction array.get_s, expected [], actual [])"),
                () -> assertThatThrownBy(() -> unpackedUnsigned.arrayGet(TYPE, false))
                        .isInstanceOf(WasmBuildException.class)
                        .hasMessage(
                                "array.get_u requires a packed element, but the element of type $t has the type i32"
                                        + " (function $gc, offset 0, instruction "
                                        + "array.get_u, expected [], actual [])"));
    }

    @Test
    @DisplayName("rejects every mutable array operation on an immutable element")
    void rejectsMutableArrayOperationsOnImmutableElements() {
        final BodyEncoder fill = encoder(valueArray(Mutability.CONST));
        final BodyEncoder copy = encoder(valueArray(Mutability.CONST));
        final BodyEncoder initData = encoder(valueArray(Mutability.CONST));
        final BodyEncoder initElement = encoder(valueArray(Mutability.CONST));

        assertAll(
                () -> assertThatThrownBy(() -> fill.arrayFill(TYPE))
                        .isInstanceOf(WasmBuildException.class)
                        .hasMessage(
                                "array.fill requires a mutable element, but type $t has an immutable element"
                                        + " (function $gc, offset 0, instruction array.fill, expected [], actual [])"),
                () -> assertThatThrownBy(() -> copy.arrayCopy(TYPE, TYPE))
                        .isInstanceOf(WasmBuildException.class)
                        .hasMessage(
                                "array.copy requires a mutable element, but type $t has an immutable element"
                                        + " (function $gc, offset 0, instruction array.copy, expected [], actual [])"),
                () -> assertThatThrownBy(() -> initData.arrayInitData(TYPE, DATA))
                        .isInstanceOf(WasmBuildException.class)
                        .hasMessage(
                                "array.init_data requires a mutable element, but type $t has an immutable element"
                                        + " (function $gc, offset 0, instruction "
                                        + "array.init_data, expected [], actual [])"),
                () -> assertThatThrownBy(() -> initElement.arrayInitElem(TYPE, ELEMENT))
                        .isInstanceOf(WasmBuildException.class)
                        .hasMessage(
                                "array.init_elem requires a mutable element, but type $t has an immutable element"
                                        + " (function $gc, offset 0, instruction "
                                        + "array.init_elem, expected [], actual [])"));
    }

    @Test
    @DisplayName("rejects non-array types and reference elements for numeric array initialization")
    void rejectsInvalidArrayInstructionTypes() {
        final BodyEncoder nonArray = encoder(structure());
        final BodyEncoder reference = encoder(referenceArray(Mutability.VAR));

        assertAll(
                () -> assertThatThrownBy(() -> nonArray.arrayGet(TYPE))
                        .isInstanceOf(WasmBuildException.class)
                        .hasMessage(
                                "array.get needs an array type, but type $t is a struct type"
                                        + " (function $gc, offset 0, instruction array.get, expected [], actual [])"),
                () -> assertThatThrownBy(() -> reference.arrayInitData(TYPE, DATA))
                        .isInstanceOf(WasmBuildException.class)
                        .hasMessage(
                                "array.init_data requires a numeric or vector element, but type $t has the element"
                                        + " type anyref (function $gc, offset 0, instruction array.init_data,"
                                        + " expected [], actual [])"));
    }

    @Test
    @DisplayName("handles huge fixed arrays and reference bottoms without proportional allocation")
    void handlesRepeatedAndBottomOperands() {
        final BodyEncoder unreachable = encoder(valueArray(Mutability.VAR));
        unreachable.unreachable();
        unreachable.arrayNewFixed(TYPE, Integer.MAX_VALUE);
        unreachable.drop();
        final EncodedBody encoded = unreachable.finish();

        final BodyEncoder reachable = encoder(valueArray(Mutability.VAR));
        final WasmBuildException underflow = org.assertj.core.api.Assertions.catchThrowableOfType(
                WasmBuildException.class,
                () -> reachable.arrayNewFixed(TYPE, 1_000_000));

        final BodyEncoder referenceBottom = encoder(valueArray(Mutability.VAR));
        referenceBottom.unreachable();
        referenceBottom.refAsNonNull();

        final BodyEncoder validRefEq = encoder(structure());
        validRefEq.unreachable();
        validRefEq.refAsNonNull();
        validRefEq.refNull(AbsHeapType.EQ);
        validRefEq.refEq();

        final BodyEncoder invalidRefEq = encoder(structure());
        invalidRefEq.unreachable();
        invalidRefEq.i32Const(0);

        final BodyEncoder validI31 = encoder(structure());
        validI31.unreachable();
        validI31.refAsNonNull();
        validI31.i31Get(false);

        assertAll(
                () -> assertThat(encoded.maxArrayNewFixed()).isEqualTo(Integer.MAX_VALUE),
                () -> assertThat(underflow).hasMessageContaining("operand stack underflow"),
                () -> assertThat(underflow.expectedStack()).hasSize(16).containsOnly(NumType.I32),
                () -> assertThatThrownBy(() -> referenceBottom.arrayNewFixed(TYPE, 1))
                        .isInstanceOf(WasmBuildException.class)
                        .hasMessageContaining("operand type mismatch"),
                () -> assertThat(validRefEq.stack()).containsExactly(NumType.I32),
                () -> assertThatThrownBy(invalidRefEq::refEq)
                        .isInstanceOf(WasmBuildException.class)
                        .hasMessageContaining("operand type mismatch"),
                () -> assertThat(validI31.stack()).containsExactly(NumType.I32));
    }

    @Test
    @DisplayName("checks cast hierarchies including exception references")
    void checksCastHierarchies() {
        final BodyEncoder unrelated = encoder(structure());
        unrelated.refNull(AbsHeapType.ARRAY);
        unrelated.refCast(new RefType(false, AbsHeapType.STRUCT));

        final BodyEncoder external = encoder(structure());
        external.refNull(AbsHeapType.EXTERN);

        final BodyEncoder function = encoder(structure());
        function.refNull(AbsHeapType.FUNC);

        final BodyEncoder exception = encoder(structure());
        exception.refNull(AbsHeapType.EXN);
        exception.refCast(new RefType(false, AbsHeapType.EXN));

        assertAll(
                () -> assertThat(unrelated.stack()).containsExactly(new RefType(false, AbsHeapType.STRUCT)),
                () -> assertThatThrownBy(() -> external.refCast(new RefType(false, AbsHeapType.STRUCT)))
                        .isInstanceOf(WasmBuildException.class)
                        .hasMessageContaining("operand type mismatch"),
                () -> assertThatThrownBy(() -> function.refTest(new RefType(false, AbsHeapType.STRUCT)))
                        .isInstanceOf(WasmBuildException.class)
                        .hasMessageContaining("operand type mismatch"),
                () -> assertThat(exception.stack()).containsExactly(new RefType(false, AbsHeapType.EXN)));
    }

    @Test
    @DisplayName("records data use only after a data-array instruction succeeds")
    void recordsDataUseAfterSuccess() {
        final FakeBodyContext successContext = context(valueArray(Mutability.VAR), WasmFeatures.wasm3());
        final BodyEncoder success = new BodyEncoder(successContext, 0, "success", FuncType.empty());
        success.i32Const(0);
        success.i32Const(1);
        success.arrayNewData(TYPE, DATA);

        final FakeBodyContext failureContext = context(referenceArray(Mutability.VAR), WasmFeatures.wasm3());
        final BodyEncoder failure = new BodyEncoder(failureContext, 0, "failure", FuncType.empty());

        assertAll(
                () -> assertThat(successContext.dataIndexUsed()).isTrue(),
                () -> assertThatThrownBy(() -> failure.arrayNewData(TYPE, DATA))
                        .isInstanceOf(WasmBuildException.class),
                () -> assertThat(failureContext.dataIndexUsed()).isFalse());
    }

    @Test
    @DisplayName("rejects foreign and open handles before writing a GC instruction")
    void rejectsForeignAndOpenHandles() {
        final WasmModuleBuilder owner = WasmModuleBuilder.create();
        final TypeHandle foreignStructure = define(owner, "foreignStructure", structure());
        final TypeHandle foreignArray = define(owner, "foreignArray", valueArray(Mutability.VAR));
        final DataHandle foreignData = owner.passiveData(new byte[]{1});
        final ElemHandle foreignElement = owner.passiveElements(
                RefType.ANYREF, List.of(expression -> expression.refNull(AbsHeapType.ANY)));
        final RefType foreignReference = new RefType(true, new HeapType.Indexed(foreignStructure));

        final WasmModuleBuilder target = WasmModuleBuilder.create();
        final TypeHandle localArray = define(target, "localArray", valueArray(Mutability.VAR));
        final TypeHandle localReferences = define(target, "localReferences", referenceArray(Mutability.VAR));

        assertAll(
                () -> assertForeignInstruction(target, code -> code.unreachable().refTest(foreignReference)),
                () -> assertForeignInstruction(target, code -> code.unreachable().refCast(foreignReference)),
                () -> assertForeignInstruction(target, code -> {
                    final Label label = code.beginBlock(BlockType.of(RefType.ANYREF));
                    code.unreachable().brOnCast(label, RefType.ANYREF, foreignReference);
                }),
                () -> assertForeignInstruction(target, code -> code.unreachable().structNew(foreignStructure)),
                () -> assertForeignInstruction(
                        target, code -> code.unreachable().arrayCopy(localArray, foreignArray)),
                () -> assertForeignInstruction(
                        target, code -> code.unreachable().arrayNewData(localArray, foreignData)),
                () -> assertForeignInstruction(
                        target, code -> code.unreachable().arrayNewElem(localReferences, foreignElement)));

        final WasmModuleBuilder open = WasmModuleBuilder.create();
        open.recGroup(group -> {
            final TypeHandle structure = group.reserve("open");
            assertThatThrownBy(() -> open.function(
                            "body", FuncType.empty(), code -> code.unreachable().structNew(structure)))
                    .isInstanceOf(WasmBuildException.class)
                    .hasMessageContaining("type $open is not defined yet: its recursion group is still open");
            group.define(structure, true, List.of(), new StructType(List.of()));
        });
    }

    @Test
    @DisplayName("checks array-copy covariance and element-segment compatibility")
    void checksBulkArrayCompatibility() {
        final WasmModuleBuilder copy = WasmModuleBuilder.create();
        final TypeHandle structure = define(copy, "structure", new StructType(List.of()));
        final TypeHandle wide = define(copy, "wide", new ArrayType(valueField(RefType.ANYREF, Mutability.VAR)));
        final RefType narrowReference = new RefType(true, new HeapType.Indexed(structure));
        final TypeHandle narrow = define(
                copy, "narrow", new ArrayType(valueField(narrowReference, Mutability.VAR)));
        copy.function("covariant", FuncType.empty(), code -> code.unreachable().arrayCopy(wide, narrow));

        assertThatThrownBy(() -> copy.function(
                        "contravariant", FuncType.empty(), code -> code.unreachable().arrayCopy(narrow, wide)))
                .isInstanceOf(WasmBuildException.class)
                .hasMessageContaining("array.copy cannot copy elements of type $wide")
                .hasMessageContaining("into type $narrow");

        final TypeHandle numbers = define(copy, "numbers", valueArray(Mutability.VAR));
        final TypeHandle longs = define(
                copy, "longs", new ArrayType(valueField(NumType.I64, Mutability.VAR)));
        assertThatThrownBy(() -> copy.function(
                        "storage", FuncType.empty(), code -> code.unreachable().arrayCopy(numbers, longs)))
                .isInstanceOf(WasmBuildException.class)
                .hasMessageContaining("array.copy cannot copy elements of type $longs with element type i64")
                .hasMessageContaining("into type $numbers with element type i32");

        final WasmModuleBuilder elements = WasmModuleBuilder.create();
        final TypeHandle elementStructure = define(elements, "structure", new StructType(List.of()));
        final RefType elementNarrow = new RefType(true, new HeapType.Indexed(elementStructure));
        final TypeHandle narrowElements = define(
                elements, "narrow", new ArrayType(valueField(elementNarrow, Mutability.VAR)));
        final ElemHandle wideElements = elements.passiveElements(
                RefType.ANYREF, List.of(expression -> expression.refNull(AbsHeapType.ANY)));

        assertAll(
                () -> assertThatThrownBy(() -> elements.function(
                                "new", FuncType.empty(), code -> code.unreachable()
                                        .arrayNewElem(narrowElements, wideElements)))
                        .isInstanceOf(WasmBuildException.class)
                        .hasMessageContaining("array.new_elem cannot copy element segment"),
                () -> assertThatThrownBy(() -> elements.function(
                                "init", FuncType.empty(), code -> code.unreachable()
                                        .arrayInitElem(narrowElements, wideElements)))
                        .isInstanceOf(WasmBuildException.class)
                        .hasMessageContaining("array.init_elem cannot copy element segment"));
    }

    /**
     * Builds one module that uses every garbage-collection instruction member.
     *
     * @return complete bytes for a module that requires the garbage-collection feature
     */
    public static byte @NotNull [] everyGcMemberModule() {
        final WasmModuleBuilder module = WasmModuleBuilder.create();
        final TypeHandle structure = define(module, "structure", structure());
        final TypeHandle values = define(module, "values", valueArray(Mutability.VAR));
        final TypeHandle packed = define(module, "packed", packedArray(Mutability.VAR));
        final TypeHandle references = define(module, "references", referenceArray(Mutability.VAR));
        final DataHandle data = module.passiveData(new byte[]{1, 2, 3, 4});
        final ElemHandle elements = module.passiveElements(
                RefType.ANYREF, List.of(expression -> expression.refNull(AbsHeapType.ANY)));

        module.function("allGcInstructions", FuncType.empty(), code -> {
            code.unreachable();
            code.refEq().drop();
            code.structNew(structure).drop();
            code.structNewDefault(structure).drop();
            code.structGet(structure, 0).drop();
            code.structGet(structure, 1, true).drop();
            code.structGet(structure, 1, false).drop();
            code.structSet(structure, 1);
            code.arrayNew(values).drop();
            code.arrayNewDefault(values).drop();
            code.arrayNewFixed(values, 2).drop();
            code.arrayNewData(values, data).drop();
            code.arrayNewElem(references, elements).drop();
            code.arrayGet(values).drop();
            code.arrayGet(packed, true).drop();
            code.arrayGet(packed, false).drop();
            code.arraySet(values);
            code.arrayLen().drop();
            code.arrayFill(values);
            code.arrayCopy(values, values);
            code.arrayInitData(values, data);
            code.arrayInitElem(references, elements);
            code.refTest(new RefType(false, AbsHeapType.STRUCT)).drop();
            code.refTest(RefType.STRUCTREF).drop();
            code.refCast(new RefType(false, AbsHeapType.STRUCT)).drop();
            code.refCast(RefType.STRUCTREF).drop();
            final Label cast = code.beginBlock(BlockType.of(RefType.STRUCTREF));
            code.unreachable().brOnCast(cast, RefType.ANYREF, RefType.STRUCTREF).unreachable().end().drop();
            final RefType nonNullAny = new RefType(false, AbsHeapType.ANY);
            final Label castFail = code.beginBlock(BlockType.of(nonNullAny));
            code.unreachable()
                    .brOnCastFail(castFail, RefType.ANYREF, RefType.STRUCTREF)
                    .unreachable()
                    .end()
                    .drop();
            code.anyConvertExtern().drop();
            code.externConvertAny().drop();
            code.refI31().drop();
            code.i31Get(true).drop();
            code.i31Get(false).drop();
        });

        return module.build().bytes();
    }

    @Test
    @DisplayName("gates every GC member on the GC feature")
    void gatesEveryMemberOnGcFeature() {
        assertGcGate("ref.eq", BodyEncoder::refEq);
        assertGcGate("struct.new", body -> body.structNew(TYPE));
        assertGcGate("struct.new_default", body -> body.structNewDefault(TYPE));
        assertGcGate("struct.get", body -> body.structGet(TYPE, 0));
        assertGcGate("struct.get_s", body -> body.structGet(TYPE, 0, true));
        assertGcGate("struct.get_u", body -> body.structGet(TYPE, 0, false));
        assertGcGate("struct.set", body -> body.structSet(TYPE, 0));
        assertGcGate("array.new", body -> body.arrayNew(TYPE));
        assertGcGate("array.new_default", body -> body.arrayNewDefault(TYPE));
        assertGcGate("array.new_fixed", body -> body.arrayNewFixed(TYPE, 0));
        assertGcGate("array.new_data", body -> body.arrayNewData(TYPE, DATA));
        assertGcGate("array.new_elem", body -> body.arrayNewElem(TYPE, ELEMENT));
        assertGcGate("array.get", body -> body.arrayGet(TYPE));
        assertGcGate("array.get_s", body -> body.arrayGet(TYPE, true));
        assertGcGate("array.get_u", body -> body.arrayGet(TYPE, false));
        assertGcGate("array.set", body -> body.arraySet(TYPE));
        assertGcGate("array.len", BodyEncoder::arrayLen);
        assertGcGate("array.fill", body -> body.arrayFill(TYPE));
        assertGcGate("array.copy", body -> body.arrayCopy(TYPE, TYPE));
        assertGcGate("array.init_data", body -> body.arrayInitData(TYPE, DATA));
        assertGcGate("array.init_elem", body -> body.arrayInitElem(TYPE, ELEMENT));
        assertGcGate("ref.test", body -> body.refTest(RefType.STRUCTREF));
        assertGcGate("ref.cast", body -> body.refCast(RefType.STRUCTREF));
        assertGcCastBranchGate(false);
        assertGcCastBranchGate(true);
        assertGcGate("any.convert_extern", BodyEncoder::anyConvertExtern);
        assertGcGate("extern.convert_any", BodyEncoder::externConvertAny);
        assertGcGate("ref.i31", BodyEncoder::refI31);
        assertGcGate("i31.get_s", body -> body.i31Get(true));
        assertGcGate("i31.get_u", body -> body.i31Get(false));
    }

    @Test
    @DisplayName("rejects a branch hint before a GC member")
    void rejectsBranchHintBeforeGcMember() {
        final BodyEncoder encoder = encoder(structure());
        encoder.branchHint(true);

        assertThatThrownBy(encoder::refEq)
                .isInstanceOf(WasmBuildException.class)
                .hasMessageContaining(
                        "branchHint() must be followed directly by br_if or if, but ref.eq follows it");
    }

    /**
     * Defines one final singleton composite in a module.
     *
     * @param module destination module
     * @param name diagnostic type name
     * @param composite composite definition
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
     * Encodes one cast branch and returns only its instruction bytes.
     *
     * @param onFailure whether to encode {@code br_on_cast_fail}
     * @return lower-case hexadecimal instruction bytes
     */
    @NotNull
    private static String castBranchInstruction(final boolean onFailure) {
        final BodyEncoder encoder = encoder(structure());
        final RefType nonNullAny = new RefType(false, AbsHeapType.ANY);
        final Label label = encoder.beginBlock(BlockType.of(onFailure ? nonNullAny : RefType.STRUCTREF));
        encoder.refNull(AbsHeapType.ANY);
        final int start = encoder.bodyOffset();
        if (onFailure) {
            encoder.brOnCastFail(label, RefType.ANYREF, RefType.STRUCTREF);
        } else {
            encoder.brOnCast(label, RefType.ANYREF, RefType.STRUCTREF);
        }
        final int end = encoder.bodyOffset();
        encoder.drop();
        if (onFailure) {
            encoder.refNull(AbsHeapType.ANY);
            encoder.refAsNonNull();
        } else {
            encoder.refNull(AbsHeapType.STRUCT);
        }
        encoder.end();
        encoder.drop();
        return slice(encoder.finish().bytes(), start, end);
    }

    /**
     * Asserts a body instruction's foreign-handle failure.
     *
     * @param module target module
     * @param operation instruction invocation using a foreign handle
     */
    private static void assertForeignInstruction(@NotNull final WasmModuleBuilder module,
            @NotNull final Consumer<CodeBuilder> operation) {
        assertThatThrownBy(() -> module.function("foreign", FuncType.empty(), operation))
                .isInstanceOf(WasmBuildException.class)
                .hasMessageContaining("belongs to another WasmModuleBuilder");
    }

    /**
     * Checks one instruction against a feature profile without garbage collection.
     *
     * @param instruction canonical instruction name
     * @param operation instruction invocation
     */
    private static void assertGcGate(@NotNull final String instruction,
            @NotNull final Consumer<BodyEncoder> operation) {
        final BodyEncoder encoder = new BodyEncoder(
                context(structure(), WasmFeatures.wasm3().without(WasmFeature.GC)),
                0,
                "gate",
                FuncType.empty());

        assertThatThrownBy(() -> operation.accept(encoder))
                .as(instruction)
                .isInstanceOf(WasmBuildException.class)
                .hasMessageContaining(instruction + " requires the GC feature, which is not enabled");
    }

    /**
     * Checks one cast-branch instruction against a feature profile without garbage collection.
     *
     * @param onFailure whether to invoke {@code br_on_cast_fail}
     */
    private static void assertGcCastBranchGate(final boolean onFailure) {
        final String instruction = onFailure ? "br_on_cast_fail" : "br_on_cast";
        final BodyEncoder encoder = new BodyEncoder(
                context(structure(), WasmFeatures.wasm3().without(WasmFeature.GC)),
                0,
                "gate",
                FuncType.empty());
        final Label label = encoder.beginBlock(BlockType.empty());

        assertThatThrownBy(() -> {
            if (onFailure) {
                encoder.brOnCastFail(label, RefType.ANYREF, RefType.STRUCTREF);
            } else {
                encoder.brOnCast(label, RefType.ANYREF, RefType.STRUCTREF);
            }
        }).as(instruction)
                .isInstanceOf(WasmBuildException.class)
                .hasMessageContaining(instruction + " requires the GC feature, which is not enabled");
    }

    /**
     * Encodes one instruction between already-emitted operands and caller-selected cleanup.
     *
     * @param encoder open no-local encoder
     * @param operation operation whose exact bytes are selected
     * @param cleanup operations that restore the function's empty result stack
     * @return lower-case hexadecimal instruction bytes
     */
    @NotNull
    private static String instruction(@NotNull final BodyEncoder encoder,
            @NotNull final Consumer<BodyEncoder> operation,
            @NotNull final Consumer<BodyEncoder> cleanup) {
        final int start = encoder.bodyOffset();
        operation.accept(encoder);
        final int end = encoder.bodyOffset();
        cleanup.accept(encoder);
        return slice(encoder.finish().bytes(), start, end);
    }

    /**
     * Selects instruction-stream bytes from a no-local encoded body.
     *
     * @param body encoded body including the zero local-declaration vector
     * @param start instruction-stream-relative start
     * @param end instruction-stream-relative exclusive end
     * @return lower-case hexadecimal selected bytes
     */
    @NotNull
    private static String slice(@NotNull final byte @NotNull [] body,
            final int start,
            final int end) {
        return HexFormat.of().formatHex(Arrays.copyOfRange(body, start + 1, end + 1));
    }

    /**
     * Creates a fully featured encoder for one test composite.
     *
     * @param composite test composite assigned type index zero
     * @return open no-local body encoder
     */
    @NotNull
    private static BodyEncoder encoder(@NotNull final CompositeType composite) {
        return new BodyEncoder(context(composite, WasmFeatures.wasm3()), 0, "gc", FuncType.empty());
    }

    /**
     * Creates a fake context with one type and one segment of each kind.
     *
     * @param composite test composite assigned type index zero
     * @param features enabled feature profile
     * @return configured fake context
     */
    @NotNull
    private static FakeBodyContext context(@NotNull final CompositeType composite,
            @NotNull final WasmFeatures features) {
        final FakeBodyContext context = new FakeBodyContext(features);
        context.setTestComposite(TYPE, composite);
        context.setTestSegments(DATA, ELEMENT, RefType.ANYREF);
        return context;
    }

    /**
     * Pushes a one-element mutable value array.
     *
     * @param encoder destination encoder
     */
    private static void pushValueArray(@NotNull final BodyEncoder encoder) {
        encoder.i32Const(1);
        encoder.arrayNewDefault(TYPE);
    }

    /**
     * Creates the shared two-field structure used by instruction tests.
     *
     * @return an immutable i32 plus mutable packed-i8 structure
     */
    @NotNull
    private static StructType structure() {
        return new StructType(List.of(
                valueField(NumType.I32, Mutability.CONST),
                packedField(PackedType.I8, Mutability.VAR)));
    }

    /**
     * Creates an i32 array.
     *
     * @param mutability element mutability
     * @return array composite
     */
    @NotNull
    private static ArrayType valueArray(@NotNull final Mutability mutability) {
        return new ArrayType(valueField(NumType.I32, mutability));
    }

    /**
     * Creates a packed-i8 array.
     *
     * @param mutability element mutability
     * @return array composite
     */
    @NotNull
    private static ArrayType packedArray(@NotNull final Mutability mutability) {
        return new ArrayType(packedField(PackedType.I8, mutability));
    }

    /**
     * Creates an any-reference array.
     *
     * @param mutability element mutability
     * @return array composite
     */
    @NotNull
    private static ArrayType referenceArray(@NotNull final Mutability mutability) {
        return new ArrayType(valueField(RefType.ANYREF, mutability));
    }

    /**
     * Creates a value-backed aggregate field.
     *
     * @param type unpacked value type
     * @param mutability field mutability
     * @return aggregate field
     */
    @NotNull
    private static FieldType valueField(@NotNull final de.splatgames.aether.nodes.wasm.type.ValType type,
            @NotNull final Mutability mutability) {
        return new FieldType(new StorageType.Value(type), mutability);
    }

    /**
     * Creates a packed aggregate field.
     *
     * @param type packed storage width
     * @param mutability field mutability
     * @return aggregate field
     */
    @NotNull
    private static FieldType packedField(@NotNull final PackedType type,
            @NotNull final Mutability mutability) {
        return new FieldType(new StorageType.Packed(type), mutability);
    }
}
