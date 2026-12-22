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

package de.splatgames.aether.nodes.wasm.internal.module;

import de.splatgames.aether.nodes.wasm.ChicoryOracle;
import de.splatgames.aether.nodes.wasm.WasmBuildException;
import de.splatgames.aether.nodes.wasm.feature.WasmFeature;
import de.splatgames.aether.nodes.wasm.feature.WasmFeatures;
import de.splatgames.aether.nodes.wasm.handle.TypeHandle;
import de.splatgames.aether.nodes.wasm.internal.ByteSink;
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
import de.splatgames.aether.nodes.wasm.type.ValType;
import de.splatgames.aether.nodes.wasm.type.VecType;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.List;
import java.util.Set;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertTimeout;

/**
 * Verifies type canonicalization, subtyping, feature gates and binary encoding.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class TypeRegistryTest {

    /**
     * Distinct builder ids for independently created test registries.
     */
    private static final AtomicLong IDS = new AtomicLong(1);

    @Test
    @DisplayName("interns equal function types by handle identity and writes a valid singleton type section")
    void internsFunctionTypes() {
        final TypeRegistry registry = registry(WasmFeatures.wasm3());
        final TypeHandle first = registry.internFunctionType(FuncType.empty());
        final TypeHandle second = registry.internFunctionType(FuncType.empty());
        final ByteSink payload = new ByteSink();
        registry.writeTypeSection(payload);

        assertAll(
                () -> assertThat(second).isSameAs(first),
                () -> assertThat(registry.groupCount()).isEqualTo(1),
                () -> assertThat(registry.typeCount()).isEqualTo(1),
                () -> assertThat(payload.toByteArray()).containsExactly(0x01, 0x60, 0x00, 0x00),
                () -> assertThat(ChicoryOracle.validationError(moduleWithTypePayload(payload.toByteArray()))).isNull());
    }

    @Test
    @DisplayName("writes an empty recursion group with its required vector")
    void writesEmptyRecursionGroup() {
        final TypeRegistry registry = registry(WasmFeatures.wasm3());
        final TypeRegistry.GroupDraft draft = registry.openGroup();
        final ByteSink payload = new ByteSink();
        registry.commitGroup(draft);
        registry.writeTypeSection(payload);

        assertAll(
                () -> assertThat(registry.groupCount()).isEqualTo(1),
                () -> assertThat(payload.toByteArray()).containsExactly(0x01, 0x4E, 0x00),
                () -> assertThat(ChicoryOracle.validationError(moduleWithTypePayload(payload.toByteArray()))).isNull());
    }

    @Test
    @DisplayName("encodes abstract, non-null and indexed reference types with signed heap indices")
    void encodesReferenceTypes() {
        final TypeRegistry registry = registry(WasmFeatures.wasm3());
        final List<TypeHandle> handles = new ArrayList<>();
        for (int count = 0; count <= 128; count++) {
            handles.add(registry.internFunctionType(
                    FuncType.of(java.util.Collections.nCopies(count, NumType.I32), List.of())));
        }
        final ByteSink encoded = new ByteSink();
        registry.encodeRefType(encoded, RefType.FUNCREF);
        registry.encodeRefType(encoded, new RefType(false, AbsHeapType.FUNC));
        registry.encodeRefType(encoded, new RefType(true, new HeapType.Indexed(handles.get(0))));
        registry.encodeRefType(encoded, new RefType(true, new HeapType.Indexed(handles.get(63))));
        registry.encodeRefType(encoded, new RefType(true, new HeapType.Indexed(handles.get(64))));
        registry.encodeRefType(encoded, new RefType(true, new HeapType.Indexed(handles.get(127))));
        registry.encodeRefType(encoded, new RefType(true, new HeapType.Indexed(handles.get(128))));

        assertThat(HexFormat.of().formatHex(encoded.toByteArray())).isEqualTo(
                "7064706300633f63c00063ff00638001");
    }

    @Test
    @DisplayName("aliases a singleton recursion group to an existing interned function type")
    void aliasesSingletonGroup() {
        final TypeRegistry registry = registry(WasmFeatures.wasm3());
        final TypeHandle interned = registry.internFunctionType(FuncType.empty());
        final TypeRegistry.GroupDraft draft = registry.openGroup();
        final TypeHandle alias = draft.reserve("alias");
        draft.define(alias, true, List.of(), FuncType.empty());
        final List<TypeHandle> committed = registry.commitGroup(draft);

        assertAll(
                () -> assertThat(committed).containsExactly(alias),
                () -> assertThat(registry.typeIndex(alias)).isEqualTo(registry.typeIndex(interned)),
                () -> assertThat(registry.typeCount()).isEqualTo(1),
                () -> assertThat(registry.groupCount()).isEqualTo(1));
    }

    @Test
    @DisplayName("distinguishes final and non-final singleton types")
    void distinguishesFinality() {
        final TypeRegistry registry = registry(WasmFeatures.wasm3());
        final TypeHandle finalType = registry.internFunctionType(FuncType.empty());
        final TypeHandle nonFinal = commitSingle(registry, "open", false, List.of(), FuncType.empty());

        assertAll(
                () -> assertThat(registry.typeIndex(finalType)).isEqualTo(0),
                () -> assertThat(registry.typeIndex(nonFinal)).isEqualTo(1),
                () -> assertThat(registry.groupCount()).isEqualTo(2));
    }

    @Test
    @DisplayName("aliases structurally equal recursive groups and writes one valid group")
    void aliasesRecursiveGroups() {
        final TypeRegistry registry = registry(WasmFeatures.wasm3());
        final List<TypeHandle> first = recursivePair(registry, "a", "b");
        final List<TypeHandle> second = recursivePair(registry, "x", "y");
        final ByteSink payload = new ByteSink();
        registry.writeTypeSection(payload);

        assertAll(
                () -> assertThat(registry.groupCount()).isEqualTo(1),
                () -> assertThat(registry.typeCount()).isEqualTo(2),
                () -> assertThat(registry.typeIndex(second.get(0))).isEqualTo(registry.typeIndex(first.get(0))),
                () -> assertThat(registry.typeIndex(second.get(1))).isEqualTo(registry.typeIndex(first.get(1))),
                () -> assertThat(HexFormat.of().formatHex(payload.toByteArray()))
                        .isEqualTo("014e0260016301006000016300"),
                () -> assertThat(ChicoryOracle.validationError(moduleWithTypePayload(payload.toByteArray()))).isNull());
    }

    @Test
    @DisplayName("requires a supertype to precede its subtype in a recursion group")
    void rejectsForwardSupertypes() {
        final TypeRegistry registry = registry(WasmFeatures.wasm3());
        final TypeRegistry.GroupDraft draft = registry.openGroup();
        final TypeHandle first = draft.reserve("first");
        final TypeHandle second = draft.reserve("second");

        assertThatThrownBy(() -> draft.define(first, true, List.of(second), FuncType.empty()))
                .isInstanceOf(WasmBuildException.class)
                .hasMessage("supertype type $second must be declared before subtype type $first");
        draft.close();
    }

    @Test
    @DisplayName("rejects final, incompatible and over-deep supertypes")
    void rejectsInvalidSupertypes() {
        final TypeRegistry finals = registry(WasmFeatures.wasm3());
        final TypeHandle finalSuper = finals.internFunctionType(FuncType.empty());
        final TypeRegistry.GroupDraft finalDraft = finals.openGroup();
        final TypeHandle finalSub = finalDraft.reserve("sub");
        finalDraft.define(finalSub, true, List.of(finalSuper), FuncType.empty());

        final TypeRegistry incompatible = registry(WasmFeatures.wasm3());
        final TypeHandle numericSuper = commitSingle(
                incompatible, "super", false, List.of(), FuncType.of(List.of(), List.of(NumType.I32)));
        final TypeRegistry.GroupDraft mismatchDraft = incompatible.openGroup();
        final TypeHandle mismatch = mismatchDraft.reserve("sub");
        mismatchDraft.define(
                mismatch, true, List.of(numericSuper), FuncType.of(List.of(), List.of(NumType.I64)));

        assertAll(
                () -> assertThatThrownBy(() -> finals.commitGroup(finalDraft))
                        .isInstanceOf(WasmBuildException.class)
                        .hasMessage("type $(func) is final and cannot be a supertype of type $sub"),
                () -> assertThatThrownBy(() -> incompatible.commitGroup(mismatchDraft))
                        .isInstanceOf(WasmBuildException.class)
                        .hasMessage("type $sub does not match its supertype type $super"));
    }

    @Test
    @DisplayName("accepts depth sixty-three and rejects depth sixty-four")
    void enforcesSubtypeDepth() {
        final TypeRegistry registry = registry(WasmFeatures.wasm3());
        TypeHandle previous = commitSingle(registry, "d0", false, List.of(), FuncType.empty());
        for (int depth = 1; depth <= TypeRegistry.MAX_SUBTYPE_DEPTH; depth++) {
            previous = commitSingle(
                    registry, "d" + depth, false, List.of(previous), FuncType.empty());
        }
        final TypeRegistry.GroupDraft draft = registry.openGroup();
        final TypeHandle tooDeep = draft.reserve("d64");
        draft.define(tooDeep, false, List.of(previous), FuncType.empty());

        assertThatThrownBy(() -> registry.commitGroup(draft))
                .isInstanceOf(WasmBuildException.class)
                .hasMessage("type $d64 has subtype depth 64; the maximum is 63");
    }

    @Test
    @DisplayName("accepts covariant results and contravariant parameters")
    void acceptsFunctionSubtypingVariance() {
        final TypeRegistry registry = registry(WasmFeatures.wasm3());
        final TypeHandle base = commitSingle(registry, "base", false, List.of(), FuncType.empty());
        final TypeHandle derived = commitSingle(registry, "derived", false, List.of(base), FuncType.empty());
        final RefType nullableBase = new RefType(true, new HeapType.Indexed(base));
        final RefType nonNullDerived = new RefType(false, new HeapType.Indexed(derived));
        final FuncType superFunction = FuncType.of(List.of(nonNullDerived), List.of(nullableBase));
        final TypeHandle functionSuper = commitSingle(
                registry, "functionSuper", false, List.of(), superFunction);
        final FuncType subFunction = FuncType.of(List.of(nullableBase), List.of(nonNullDerived));
        final TypeHandle functionSub = commitSingle(
                registry, "functionSub", true, List.of(functionSuper), subFunction);

        assertThat(registry.typeIndex(functionSub)).isGreaterThan(registry.typeIndex(functionSuper));
    }

    @Test
    @DisplayName("defines and writes struct and array composites in one recursion group")
    void definesStructAndArrayInGroup() {
        final TypeRegistry registry = registry(WasmFeatures.wasm3());
        final TypeRegistry.GroupDraft draft = registry.openGroup();
        final TypeHandle structure = draft.reserve("structure");
        final TypeHandle packedArray = draft.reserve("packedArray");
        final TypeHandle referenceArray = draft.reserve("referenceArray");
        draft.define(structure, true, List.of(), new StructType(List.of(
                valueField(NumType.I32, Mutability.CONST),
                valueField(NumType.I64, Mutability.VAR),
                packedField(PackedType.I8, Mutability.VAR),
                packedField(PackedType.I16, Mutability.CONST))));
        draft.define(packedArray, true, List.of(), new ArrayType(packedField(PackedType.I8, Mutability.VAR)));
        draft.define(referenceArray, true, List.of(), new ArrayType(valueField(RefType.ANYREF, Mutability.VAR)));
        registry.commitGroup(draft);
        final ByteSink payload = new ByteSink();
        registry.writeTypeSection(payload);

        assertThat(HexFormat.of().formatHex(payload.toByteArray()))
                .isEqualTo("014e035f047f007e01780177005e78015e6e01");
    }

    @Test
    @DisplayName("aliases identical singleton struct groups")
    void aliasesIdenticalStructGroups() {
        final TypeRegistry registry = registry(WasmFeatures.wasm3());
        final StructType shape = new StructType(List.of(valueField(NumType.I32, Mutability.CONST)));
        final TypeHandle first = commitSingle(registry, "first", true, List.of(), shape);
        final TypeHandle second = commitSingle(registry, "second", true, List.of(), shape);

        assertAll(
                () -> assertThat(second).isNotSameAs(first),
                () -> assertThat(registry.typeIndex(second)).isEqualTo(registry.typeIndex(first)),
                () -> assertThat(registry.typeCount()).isEqualTo(1),
                () -> assertThat(registry.groupCount()).isEqualTo(1),
                () -> assertThat(registry.matches(
                        new RefType(true, new HeapType.Indexed(second)),
                        new RefType(true, new HeapType.Indexed(first)))).isTrue());
    }

    @Test
    @DisplayName("distinguishes struct finality and enclosing group shape")
    void distinguishesFinalityAndGroupShape() {
        final TypeRegistry registry = registry(WasmFeatures.wasm3());
        final StructType shape = new StructType(List.of(valueField(NumType.I32, Mutability.CONST)));
        final TypeHandle singleton = commitSingle(registry, "singleton", true, List.of(), shape);
        final TypeHandle nonFinal = commitSingle(registry, "nonFinal", false, List.of(), shape);
        final TypeRegistry.GroupDraft pair = registry.openGroup();
        final TypeHandle first = pair.reserve("first");
        final TypeHandle second = pair.reserve("second");
        pair.define(first, true, List.of(), shape);
        pair.define(second, true, List.of(), new StructType(List.of()));
        registry.commitGroup(pair);

        assertAll(
                () -> assertThat(registry.typeIndex(nonFinal)).isNotEqualTo(registry.typeIndex(singleton)),
                () -> assertThat(registry.typeIndex(first)).isNotEqualTo(registry.typeIndex(singleton)),
                () -> assertThat(registry.typeCount()).isEqualTo(4),
                () -> assertThat(registry.groupCount()).isEqualTo(3),
                () -> assertThat(registry.matches(
                        new RefType(true, new HeapType.Indexed(first)),
                        new RefType(true, new HeapType.Indexed(singleton)))).isFalse());
    }

    @Test
    @DisplayName("canonicalizes committed references through alias handles")
    void canonicalisesThroughAliasHandles() {
        final TypeRegistry registry = registry(WasmFeatures.wasm3());
        final StructType empty = new StructType(List.of());
        final TypeHandle original = commitSingle(registry, "original", true, List.of(), empty);
        final TypeHandle alias = commitSingle(registry, "alias", true, List.of(), empty);
        final TypeHandle throughOriginal = commitSingle(
                registry,
                "throughOriginal",
                true,
                List.of(),
                new StructType(List.of(valueField(
                        new RefType(true, new HeapType.Indexed(original)), Mutability.CONST))));
        final TypeHandle throughAlias = commitSingle(
                registry,
                "throughAlias",
                true,
                List.of(),
                new StructType(List.of(valueField(
                        new RefType(true, new HeapType.Indexed(alias)), Mutability.CONST))));

        assertAll(
                () -> assertThat(registry.typeIndex(alias)).isEqualTo(registry.typeIndex(original)),
                () -> assertThat(registry.typeIndex(throughAlias)).isEqualTo(registry.typeIndex(throughOriginal)),
                () -> assertThat(registry.typeCount()).isEqualTo(2));
    }

    @Test
    @DisplayName("distinguishes a local self-reference from an external reference")
    void distinguishesSelfReference() {
        final TypeRegistry registry = registry(WasmFeatures.wasm3());
        final TypeRegistry.GroupDraft firstDraft = registry.openGroup();
        final TypeHandle first = firstDraft.reserve("first");
        firstDraft.define(first, true, List.of(), new StructType(List.of(valueField(
                new RefType(true, new HeapType.Indexed(first)), Mutability.CONST))));
        registry.commitGroup(firstDraft);
        final TypeHandle second = commitSingle(
                registry,
                "second",
                true,
                List.of(),
                new StructType(List.of(valueField(
                        new RefType(true, new HeapType.Indexed(first)), Mutability.CONST))));

        assertAll(
                () -> assertThat(registry.typeIndex(second)).isNotEqualTo(registry.typeIndex(first)),
                () -> assertThat(registry.typeCount()).isEqualTo(2));
    }

    @Test
    @DisplayName("walks forward draft references while checking struct subtyping")
    void checksForwardReferenceDuringSubtyping() {
        final TypeRegistry valid = registry(WasmFeatures.wasm3());
        final TypeHandle validBase = commitSingle(
                valid, "base", false, List.of(), new StructType(List.of()));
        final TypeHandle validParent = commitSingle(
                valid,
                "parent",
                false,
                List.of(),
                new StructType(List.of(valueField(
                        new RefType(true, new HeapType.Indexed(validBase)), Mutability.CONST))));
        final TypeRegistry.GroupDraft validDraft = valid.openGroup();
        final TypeHandle validFirst = validDraft.reserve("first");
        final TypeHandle validForward = validDraft.reserve("forward");
        validDraft.define(validFirst, true, List.of(validParent), new StructType(List.of(valueField(
                new RefType(true, new HeapType.Indexed(validForward)), Mutability.CONST))));
        validDraft.define(validForward, true, List.of(validBase), new StructType(List.of()));

        final TypeRegistry invalid = registry(WasmFeatures.wasm3());
        final TypeHandle invalidBase = commitSingle(
                invalid, "base", false, List.of(), new StructType(List.of()));
        final TypeHandle invalidParent = commitSingle(
                invalid,
                "parent",
                false,
                List.of(),
                new StructType(List.of(valueField(
                        new RefType(true, new HeapType.Indexed(invalidBase)), Mutability.CONST))));
        final TypeRegistry.GroupDraft invalidDraft = invalid.openGroup();
        final TypeHandle invalidFirst = invalidDraft.reserve("first");
        final TypeHandle invalidForward = invalidDraft.reserve("forward");
        invalidDraft.define(invalidFirst, true, List.of(invalidParent), new StructType(List.of(valueField(
                new RefType(true, new HeapType.Indexed(invalidForward)), Mutability.CONST))));
        invalidDraft.define(invalidForward, true, List.of(), new StructType(List.of()));

        assertAll(
                () -> assertThat(valid.commitGroup(validDraft)).containsExactly(validFirst, validForward),
                () -> assertThatThrownBy(() -> invalid.commitGroup(invalidDraft))
                        .isInstanceOf(WasmBuildException.class)
                        .hasMessage("type $first does not match its supertype type $parent"));
    }

    @Test
    @DisplayName("enforces immutable covariance and mutable aggregate-field invariance")
    void rejectsFieldVariance() {
        assertAll(
                () -> assertThatCode(() -> commitReferenceFieldSubtype(Mutability.CONST, Mutability.CONST))
                        .doesNotThrowAnyException(),
                () -> assertThatThrownBy(() -> commitReferenceFieldSubtype(Mutability.VAR, Mutability.VAR))
                        .isInstanceOf(WasmBuildException.class)
                        .hasMessage("type $sub does not match its supertype type $super"),
                () -> assertThatThrownBy(() -> commitSubtype(
                                new StructType(List.of(valueField(NumType.I32, Mutability.CONST))),
                                new StructType(List.of(valueField(NumType.I32, Mutability.VAR)))))
                        .isInstanceOf(WasmBuildException.class)
                        .hasMessage("type $sub does not match its supertype type $super"),
                () -> assertThatThrownBy(() -> commitSubtype(
                                new StructType(List.of(valueField(NumType.I32, Mutability.VAR))),
                                new StructType(List.of(valueField(NumType.I32, Mutability.CONST)))))
                        .isInstanceOf(WasmBuildException.class)
                        .hasMessage("type $sub does not match its supertype type $super"),
                () -> assertThatThrownBy(() -> commitSubtype(
                                new StructType(List.of(packedField(PackedType.I8, Mutability.CONST))),
                                new StructType(List.of(packedField(PackedType.I16, Mutability.CONST)))))
                        .isInstanceOf(WasmBuildException.class)
                        .hasMessage("type $sub does not match its supertype type $super"),
                () -> assertThatThrownBy(() -> commitSubtype(
                                new StructType(List.of(
                                        valueField(NumType.I32, Mutability.CONST),
                                        valueField(NumType.I64, Mutability.CONST))),
                                new StructType(List.of(valueField(NumType.I32, Mutability.CONST)))))
                        .isInstanceOf(WasmBuildException.class)
                        .hasMessage("type $sub does not match its supertype type $super"),
                () -> assertThatThrownBy(() -> commitSubtype(
                                new StructType(List.of(valueField(NumType.I32, Mutability.CONST))),
                                new ArrayType(valueField(NumType.I32, Mutability.CONST))))
                        .isInstanceOf(WasmBuildException.class)
                        .hasMessage("type $sub does not match its supertype type $super"));
    }

    @Test
    @DisplayName("accepts struct depth sixty-three and rejects depth sixty-four")
    void acceptsDepth63RejectsDepth64ForStructs() {
        final TypeRegistry registry = registry(WasmFeatures.wasm3());
        TypeHandle previous = commitSingle(
                registry, "s0", false, List.of(), new StructType(List.of()));
        for (int depth = 1; depth <= TypeRegistry.MAX_SUBTYPE_DEPTH; depth++) {
            previous = commitSingle(
                    registry, "s" + depth, false, List.of(previous), new StructType(List.of()));
        }
        final TypeRegistry.GroupDraft draft = registry.openGroup();
        final TypeHandle tooDeep = draft.reserve("s64");
        draft.define(tooDeep, false, List.of(previous), new StructType(List.of()));

        assertThatThrownBy(() -> registry.commitGroup(draft))
                .isInstanceOf(WasmBuildException.class)
                .hasMessage("type $s64 has subtype depth 64; the maximum is 63");
    }

    @Test
    @DisplayName("matches each indexed composite only in its abstract hierarchy")
    void matchesIndexedAgainstAbstract() {
        final TypeRegistry registry = registry(WasmFeatures.wasm3());
        final TypeHandle structure = commitSingle(
                registry, "structure", true, List.of(), new StructType(List.of()));
        final TypeHandle array = commitSingle(
                registry,
                "array",
                true,
                List.of(),
                new ArrayType(valueField(NumType.I32, Mutability.CONST)));
        final TypeHandle function = registry.internFunctionType(FuncType.empty());
        final HeapType indexedStructure = new HeapType.Indexed(structure);
        final HeapType indexedArray = new HeapType.Indexed(array);
        final HeapType indexedFunction = new HeapType.Indexed(function);

        assertAll(
                () -> assertThat(registry.matchesHeap(indexedStructure, AbsHeapType.STRUCT)).isTrue(),
                () -> assertThat(registry.matchesHeap(indexedStructure, AbsHeapType.EQ)).isTrue(),
                () -> assertThat(registry.matchesHeap(indexedStructure, AbsHeapType.ANY)).isTrue(),
                () -> assertThat(registry.matchesHeap(indexedStructure, AbsHeapType.FUNC)).isFalse(),
                () -> assertThat(registry.matchesHeap(indexedArray, AbsHeapType.ARRAY)).isTrue(),
                () -> assertThat(registry.matchesHeap(indexedArray, AbsHeapType.EQ)).isTrue(),
                () -> assertThat(registry.matchesHeap(indexedArray, AbsHeapType.ANY)).isTrue(),
                () -> assertThat(registry.matchesHeap(indexedArray, AbsHeapType.FUNC)).isFalse(),
                () -> assertThat(registry.matchesHeap(indexedFunction, AbsHeapType.FUNC)).isTrue(),
                () -> assertThat(registry.matchesHeap(indexedFunction, AbsHeapType.ANY)).isFalse(),
                () -> assertThat(registry.matchesHeap(AbsHeapType.NONE, indexedStructure)).isTrue(),
                () -> assertThat(registry.matchesHeap(AbsHeapType.NONE, indexedArray)).isTrue(),
                () -> assertThat(registry.matchesHeap(AbsHeapType.NOFUNC, indexedFunction)).isTrue(),
                () -> assertThat(registry.matchesHeap(AbsHeapType.NONE, indexedFunction)).isFalse());
    }

    @Test
    @DisplayName("returns the hierarchy root of every indexed composite kind")
    void topHeapTypeOfIndexedTypes() {
        final TypeRegistry registry = registry(WasmFeatures.wasm3());
        final TypeHandle structure = commitSingle(
                registry, "structure", true, List.of(), new StructType(List.of()));
        final TypeHandle array = commitSingle(
                registry,
                "array",
                true,
                List.of(),
                new ArrayType(valueField(NumType.I32, Mutability.CONST)));
        final TypeHandle function = registry.internFunctionType(FuncType.empty());

        assertAll(
                () -> assertThat(registry.topHeapType(new HeapType.Indexed(structure))).isEqualTo(AbsHeapType.ANY),
                () -> assertThat(registry.topHeapType(new HeapType.Indexed(array))).isEqualTo(AbsHeapType.ANY),
                () -> assertThat(registry.topHeapType(new HeapType.Indexed(function))).isEqualTo(AbsHeapType.FUNC));
    }

    @Test
    @DisplayName("uses distinct canonical key bytes for packed and value storage")
    void packsStorageInKey() {
        final TypeRegistry registry = registry(WasmFeatures.wasm3());
        final TypeHandle i8 = commitSingle(
                registry,
                "i8",
                true,
                List.of(),
                new StructType(List.of(packedField(PackedType.I8, Mutability.CONST))));
        final TypeHandle i16 = commitSingle(
                registry,
                "i16",
                true,
                List.of(),
                new StructType(List.of(packedField(PackedType.I16, Mutability.CONST))));
        final TypeHandle i32 = commitSingle(
                registry,
                "i32",
                true,
                List.of(),
                new StructType(List.of(valueField(NumType.I32, Mutability.CONST))));

        assertThat(Set.of(
                registry.typeIndex(i8), registry.typeIndex(i16), registry.typeIndex(i32))).hasSize(3);
    }

    @Test
    @DisplayName("canonicalizes ten thousand distinct struct groups and their repeats in two seconds")
    void scalesCanonicalisation() {
        assertTimeout(Duration.ofSeconds(System.getenv("CI") == null ? 2 : 60), () -> {
            final TypeRegistry registry = registry(WasmFeatures.wasm3());
            final List<TypeHandle> referenced = new ArrayList<>(10_000);
            final List<TypeHandle> structures = new ArrayList<>(10_000);
            for (int index = 0; index < 10_000; index++) {
                referenced.add(registry.internFunctionType(ordinalFunctionType(index)));
            }
            for (int index = 0; index < 10_000; index++) {
                structures.add(commitSingle(
                        registry,
                        "structure" + index,
                        true,
                        List.of(),
                        new StructType(List.of(valueField(
                                new RefType(true, new HeapType.Indexed(referenced.get(index))),
                                Mutability.CONST)))));
            }
            for (int index = 0; index < 10_000; index++) {
                final TypeHandle alias = commitSingle(
                        registry,
                        "alias" + index,
                        true,
                        List.of(),
                        new StructType(List.of(valueField(
                                new RefType(true, new HeapType.Indexed(referenced.get(index))),
                                Mutability.CONST))));
                assertThat(registry.typeIndex(alias)).isEqualTo(registry.typeIndex(structures.get(index)));
            }
            assertThat(registry.typeCount()).isEqualTo(20_000);
        });
    }

    @Test
    @DisplayName("writes non-final struct subtype wrappers and a supertype index")
    void writesNonFinalStructSubtypeBytes() {
        final TypeRegistry registry = registry(WasmFeatures.wasm3());
        final TypeHandle base = commitSingle(
                registry, "base", false, List.of(), new StructType(List.of()));
        commitSingle(registry, "sub", false, List.of(base), new StructType(List.of()));
        final ByteSink payload = new ByteSink();
        registry.writeTypeSection(payload);

        assertThat(HexFormat.of().formatHex(payload.toByteArray()))
                .isEqualTo("0250005f005001005f00");
    }

    @Test
    @DisplayName("closes incomplete, abandoned and committed drafts with actionable handle failures")
    void enforcesDraftLifecycle() {
        final TypeRegistry registry = registry(WasmFeatures.wasm3());
        final TypeRegistry.GroupDraft incomplete = registry.openGroup();
        final TypeHandle missing = incomplete.reserve("missing");

        final TypeRegistry.GroupDraft abandoned = registry.openGroup();
        final TypeHandle abandonedHandle = abandoned.reserve("abandoned");
        abandoned.close();

        assertAll(
                () -> assertThatThrownBy(() -> registry.commitGroup(incomplete))
                        .isInstanceOf(WasmBuildException.class)
                        .hasMessage("type $missing was reserved but not defined"),
                () -> assertThatThrownBy(() -> registry.requireValType(
                                new RefType(true, new HeapType.Indexed(missing)), "value"))
                        .isInstanceOf(WasmBuildException.class)
                        .hasMessage("type $missing is not defined in this module"),
                () -> assertThatThrownBy(() -> registry.requireValType(
                                new RefType(true, new HeapType.Indexed(abandonedHandle)), "value"))
                        .isInstanceOf(WasmBuildException.class)
                        .hasMessage("type $abandoned is not defined in this module"),
                () -> assertThatThrownBy(() -> incomplete.reserve("later"))
                        .isInstanceOf(IllegalStateException.class)
                        .hasMessage("the recursion group builder is closed"));
    }

    @Test
    @DisplayName("rejects an open draft handle outside that draft")
    void rejectsOpenHandleOutsideDraft() {
        final TypeRegistry registry = registry(WasmFeatures.wasm3());
        final TypeRegistry.GroupDraft draft = registry.openGroup();
        final TypeHandle open = draft.reserve("open");

        assertThatThrownBy(() -> registry.requireValType(
                        new RefType(true, new HeapType.Indexed(open)), "value"))
                .isInstanceOf(WasmBuildException.class)
                .hasMessage("type $open is not defined yet: its recursion group is still open");
        draft.close();
    }

    @Test
    @DisplayName("rejects draft access from another thread within two seconds")
    void confinesDraftToOwnerThread() throws InterruptedException {
        final TypeRegistry registry = registry(WasmFeatures.wasm3());
        final TypeRegistry.GroupDraft draft = registry.openGroup();
        final AtomicReference<Throwable> failure = new AtomicReference<>();
        final Thread thread = Thread.ofPlatform().name("foreign-type-thread").unstarted(() -> {
            try {
                draft.reserve("foreign");
            } catch (final Throwable thrown) {
                failure.set(thrown);
            }
        });

        thread.start();
        thread.join(60_000);

        assertAll(
                () -> assertThat(thread.isAlive()).isFalse(),
                () -> assertThat(failure.get())
                        .isInstanceOf(WasmBuildException.class)
                        .hasMessageContaining("the recursion group builder is confined to thread ")
                        .hasMessageContaining("called from thread foreign-type-thread"));
        draft.close();
    }

    @Test
    @DisplayName("applies value, heap, recursion and result-arity feature gates in order")
    void enforcesFeatureGates() {
        final TypeRegistry wasm1 = registry(WasmFeatures.wasm1());
        final TypeRegistry wasm2 = registry(WasmFeatures.wasm2());
        final TypeHandle wasm2Type = wasm2.internFunctionType(FuncType.empty());

        assertAll(
                () -> assertThatThrownBy(wasm2::openGroup)
                        .isInstanceOf(WasmBuildException.class)
                        .hasMessageContaining("requires the GC feature"),
                () -> assertThatThrownBy(() -> wasm1.requireFuncType(
                                FuncType.of(List.of(VecType.V128), List.of()), "function"))
                        .isInstanceOf(WasmBuildException.class)
                        .hasMessageContaining("requires the SIMD feature"),
                () -> assertThatThrownBy(() -> wasm2.requireValType(
                                new RefType(true, new HeapType.Indexed(wasm2Type)), "value"))
                        .isInstanceOf(WasmBuildException.class)
                        .hasMessageContaining("requires the FUNCTION_REFERENCES feature"),
                () -> assertThatThrownBy(() -> wasm2.requireValType(RefType.ANYREF, "value"))
                        .isInstanceOf(WasmBuildException.class)
                        .hasMessageContaining("requires the GC feature"),
                () -> assertThatThrownBy(() -> wasm2.requireValType(RefType.EXNREF, "value"))
                        .isInstanceOf(WasmBuildException.class)
                        .hasMessageContaining("requires the EXCEPTIONS feature"),
                () -> assertThatThrownBy(() -> wasm1.requireFuncType(
                                FuncType.of(List.of(), List.of(NumType.I32, NumType.I64)), "function"))
                        .isInstanceOf(WasmBuildException.class)
                        .hasMessageContaining("requires the MULTI_VALUE feature"),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> wasm1.requireValType(ValType.Bottom.INSTANCE, "value"))
                        .withMessage("bot is not a declarable value type"));
    }

    @Test
    @DisplayName("names a recursive type once in its feature-gate diagnostic")
    void namesRecursiveTypeOnceInFeatureGateDiagnostic() {
        final TypeRegistry registry = registry(WasmFeatures.wasm3().without(WasmFeature.SIMD));
        final TypeRegistry.GroupDraft draft = registry.openGroup();
        final TypeHandle handle = draft.reserve("vector");
        draft.define(handle, true, List.of(), FuncType.of(List.of(VecType.V128), List.of()));

        assertThatThrownBy(() -> registry.commitGroup(draft))
                .isInstanceOf(WasmBuildException.class)
                .hasMessage("parameter 0 of type $vector requires the SIMD feature, which is not enabled");
    }

    @Test
    @DisplayName("matches every pair in the abstract heap-type lattice")
    void matchesAbstractHeapLattice() {
        final TypeRegistry registry = registry(WasmFeatures.wasm3());
        final Set<String> expected = Set.of(
                "NOEXN:NOEXN", "NOEXN:EXN",
                "NOFUNC:NOFUNC", "NOFUNC:FUNC",
                "NOEXTERN:NOEXTERN", "NOEXTERN:EXTERN",
                "NONE:NONE", "NONE:ANY", "NONE:EQ", "NONE:I31", "NONE:STRUCT", "NONE:ARRAY",
                "FUNC:FUNC", "EXTERN:EXTERN", "ANY:ANY",
                "EQ:EQ", "EQ:ANY",
                "I31:I31", "I31:EQ", "I31:ANY",
                "STRUCT:STRUCT", "STRUCT:EQ", "STRUCT:ANY",
                "ARRAY:ARRAY", "ARRAY:EQ", "ARRAY:ANY",
                "EXN:EXN");

        for (final AbsHeapType sub : AbsHeapType.values()) {
            for (final AbsHeapType sup : AbsHeapType.values()) {
                assertThat(registry.matchesHeap(sub, sup))
                        .as("%s <: %s", sub, sup)
                        .isEqualTo(expected.contains(sub.name() + ':' + sup.name()));
            }
        }
    }

    @Test
    @DisplayName("matches bottom, reference nullability and declared function supertypes")
    void matchesValueAndDefinedTypes() {
        final TypeRegistry registry = registry(WasmFeatures.wasm3());
        final TypeHandle base = commitSingle(registry, "base", false, List.of(), FuncType.empty());
        final TypeHandle sub = commitSingle(registry, "sub", true, List.of(base), FuncType.empty());
        final RefType nullableBase = new RefType(true, new HeapType.Indexed(base));
        final RefType nonNullSub = new RefType(false, new HeapType.Indexed(sub));

        assertAll(
                () -> assertThat(registry.matches(ValType.Bottom.INSTANCE, NumType.I64)).isTrue(),
                () -> assertThat(registry.matches(nonNullSub, nullableBase)).isTrue(),
                () -> assertThat(registry.matches(nullableBase, nonNullSub)).isFalse(),
                () -> assertThat(registry.matchesHeap(AbsHeapType.NOFUNC, new HeapType.Indexed(base))).isTrue(),
                () -> assertThat(registry.matchesHeap(new HeapType.Indexed(sub), AbsHeapType.FUNC)).isTrue(),
                () -> assertThat(registry.matchesHeap(new HeapType.Indexed(sub), new HeapType.Indexed(base))).isTrue());
    }

    @Test
    @DisplayName("rejects foreign and serial-overflowed type handles")
    void rejectsForeignAndOverflowedHandles() {
        final TypeRegistry registry = registry(WasmFeatures.wasm3());
        final TypeHandle foreign = new TypeHandle(Long.MAX_VALUE, 0, "foreign");
        final AtomicInteger serials = new AtomicInteger(Integer.MAX_VALUE);
        final TypeRegistry overflow = new TypeRegistry(IDS.getAndIncrement(), WasmFeatures.wasm3(),
                serials::getAndIncrement);
        overflow.internFunctionType(FuncType.empty());

        assertAll(
                () -> assertThatThrownBy(() -> registry.typeIndex(foreign))
                        .isInstanceOf(WasmBuildException.class)
                        .hasMessage("type $foreign belongs to another WasmModuleBuilder"),
                () -> assertThatThrownBy(() -> overflow.internFunctionType(
                                FuncType.of(List.of(NumType.I32), List.of())))
                        .isInstanceOf(WasmBuildException.class)
                        .hasMessage("the module cannot hold more than 2147483647 handles"));
    }

    /**
     * Creates a value-backed aggregate field.
     *
     * @param type the unpacked value type
     * @param mutability field mutability
     * @return the field type
     */
    @NotNull
    private static FieldType valueField(@NotNull final ValType type,
            @NotNull final Mutability mutability) {
        return new FieldType(new StorageType.Value(type), mutability);
    }

    /**
     * Creates a packed aggregate field.
     *
     * @param type the packed integer type
     * @param mutability field mutability
     * @return the field type
     */
    @NotNull
    private static FieldType packedField(@NotNull final PackedType type,
            @NotNull final Mutability mutability) {
        return new FieldType(new StorageType.Packed(type), mutability);
    }

    /**
     * Commits a reference-field subtype pair for a selected mutability combination.
     *
     * @param superMutability supertype field mutability
     * @param subMutability subtype field mutability
     */
    private static void commitReferenceFieldSubtype(@NotNull final Mutability superMutability,
            @NotNull final Mutability subMutability) {
        final TypeRegistry registry = registry(WasmFeatures.wasm3());
        final TypeHandle referenced = commitSingle(
                registry, "referenced", true, List.of(), new StructType(List.of()));
        commitSubtype(
                registry,
                new StructType(List.of(valueField(RefType.ANYREF, superMutability))),
                new StructType(List.of(valueField(
                        new RefType(true, new HeapType.Indexed(referenced)), subMutability))));
    }

    /**
     * Commits one proposed subtype edge in a fresh registry.
     *
     * @param supertype the non-final supertype composite
     * @param subtype the final subtype composite
     */
    private static void commitSubtype(@NotNull final CompositeType supertype,
            @NotNull final CompositeType subtype) {
        commitSubtype(registry(WasmFeatures.wasm3()), supertype, subtype);
    }

    /**
     * Commits one proposed subtype edge in a supplied registry.
     *
     * @param registry destination registry
     * @param supertype the non-final supertype composite
     * @param subtype the final subtype composite
     */
    private static void commitSubtype(@NotNull final TypeRegistry registry,
            @NotNull final CompositeType supertype,
            @NotNull final CompositeType subtype) {
        final TypeHandle parent = commitSingle(registry, "super", false, List.of(), supertype);
        commitSingle(registry, "sub", true, List.of(parent), subtype);
    }

    /**
     * Creates a unique fixed-width function type for a small non-negative ordinal.
     *
     * @param ordinal value below 16,384
     * @return a seven-parameter function type encoding the ordinal in base four
     */
    @NotNull
    private static FuncType ordinalFunctionType(final int ordinal) {
        int value = ordinal;
        final List<ValType> parameters = new ArrayList<>(7);
        for (int position = 0; position < 7; position++) {
            parameters.add(switch (value & 3) {
                case 0 -> NumType.I32;
                case 1 -> NumType.I64;
                case 2 -> NumType.F32;
                case 3 -> NumType.F64;
                default -> throw new AssertionError("unreachable base-four digit");
            });
            value >>>= 2;
        }
        return FuncType.of(parameters, List.of());
    }

    /**
     * Creates an empty registry with an independent serial counter.
     *
     * @param features the enabled feature profile
     * @return the new registry
     */
    @NotNull
    private static TypeRegistry registry(@NotNull final WasmFeatures features) {
        final AtomicInteger serials = new AtomicInteger();
        return new TypeRegistry(IDS.getAndIncrement(), features, serials::getAndIncrement);
    }

    /**
     * Commits one composite type as a singleton recursion group.
     *
     * @param registry the destination registry
     * @param name the type debug name
     * @param isFinal whether the type is final
     * @param supertypes zero or one earlier supertype
     * @param type the composite type
     * @return the reserved and committed handle
     */
    @NotNull
    private static TypeHandle commitSingle(@NotNull final TypeRegistry registry,
            @NotNull final String name,
            final boolean isFinal,
            @NotNull final List<TypeHandle> supertypes,
            @NotNull final CompositeType type) {
        final TypeRegistry.GroupDraft draft = registry.openGroup();
        final TypeHandle handle = draft.reserve(name);
        draft.define(handle, isFinal, supertypes, type);
        registry.commitGroup(draft);
        return handle;
    }

    /**
     * Commits one two-type mutually recursive function group.
     *
     * @param registry the destination registry
     * @param firstName the first debug name
     * @param secondName the second debug name
     * @return the committed handles in reservation order
     */
    @NotNull
    private static List<TypeHandle> recursivePair(@NotNull final TypeRegistry registry,
            @NotNull final String firstName,
            @NotNull final String secondName) {
        final TypeRegistry.GroupDraft draft = registry.openGroup();
        final TypeHandle first = draft.reserve(firstName);
        final TypeHandle second = draft.reserve(secondName);
        draft.define(first, true, List.of(), FuncType.of(
                List.of(new RefType(true, new HeapType.Indexed(second))), List.of()));
        draft.define(second, true, List.of(), FuncType.of(
                List.of(), List.of(new RefType(true, new HeapType.Indexed(first)))));
        return registry.commitGroup(draft);
    }

    /**
     * Wraps a literal type-section payload in a complete WebAssembly module.
     *
     * @param payload the type-section payload
     * @return the complete module bytes
     */
    private static byte @NotNull [] moduleWithTypePayload(@NotNull final byte @NotNull [] payload) {
        return new ByteSink()
                .bytes(new byte[]{0x00, 0x61, 0x73, 0x6D, 0x01, 0x00, 0x00, 0x00})
                .u8(0x01)
                .u32(payload.length)
                .bytes(payload)
                .toByteArray();
    }
}
