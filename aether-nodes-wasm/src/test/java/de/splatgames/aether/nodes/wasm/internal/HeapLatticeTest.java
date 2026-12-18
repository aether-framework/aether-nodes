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

package de.splatgames.aether.nodes.wasm.internal;

import de.splatgames.aether.nodes.wasm.type.AbsHeapType;
import de.splatgames.aether.nodes.wasm.type.ArrayType;
import de.splatgames.aether.nodes.wasm.type.FieldType;
import de.splatgames.aether.nodes.wasm.type.FuncType;
import de.splatgames.aether.nodes.wasm.type.Mutability;
import de.splatgames.aether.nodes.wasm.type.NumType;
import de.splatgames.aether.nodes.wasm.type.StorageType;
import de.splatgames.aether.nodes.wasm.type.StructType;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies every fixed edge and hierarchy root of the WebAssembly heap lattice.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class HeapLatticeTest {

    @Test
    @DisplayName("matches the complete abstract heap-type lattice")
    void matchesAbstractTypes() {
        final Set<String> matches = Set.of(
                "ANY:ANY",
                "EQ:EQ", "EQ:ANY",
                "I31:I31", "I31:EQ", "I31:ANY",
                "STRUCT:STRUCT", "STRUCT:EQ", "STRUCT:ANY",
                "ARRAY:ARRAY", "ARRAY:EQ", "ARRAY:ANY",
                "NONE:NONE", "NONE:ANY", "NONE:EQ", "NONE:I31", "NONE:STRUCT", "NONE:ARRAY",
                "FUNC:FUNC", "NOFUNC:NOFUNC", "NOFUNC:FUNC",
                "EXTERN:EXTERN", "NOEXTERN:NOEXTERN", "NOEXTERN:EXTERN",
                "EXN:EXN", "NOEXN:NOEXN", "NOEXN:EXN");

        for (final AbsHeapType sub : AbsHeapType.values()) {
            for (final AbsHeapType sup : AbsHeapType.values()) {
                assertThat(HeapLattice.matchesAbstract(sub, sup))
                        .as("%s <: %s", sub, sup)
                        .isEqualTo(matches.contains(sub.name() + ':' + sup.name()));
            }
        }
    }

    @Test
    @DisplayName("matches defined kinds only against their abstract supertypes and bottoms")
    void matchesDefinedKinds() {
        final Set<String> definedToAbstract = Set.of(
                "FUNC:FUNC",
                "STRUCT:STRUCT", "STRUCT:EQ", "STRUCT:ANY",
                "ARRAY:ARRAY", "ARRAY:EQ", "ARRAY:ANY");
        final Set<String> abstractToDefined = Set.of(
                "NOFUNC:FUNC", "NONE:STRUCT", "NONE:ARRAY");

        for (final HeapLattice.DefinedKind kind : HeapLattice.DefinedKind.values()) {
            for (final AbsHeapType type : AbsHeapType.values()) {
                assertAll(
                        () -> assertThat(HeapLattice.definedMatchesAbstract(kind, type))
                                .as("%s <: %s", kind, type)
                                .isEqualTo(definedToAbstract.contains(kind.name() + ':' + type.name())),
                        () -> assertThat(HeapLattice.abstractMatchesDefined(type, kind))
                                .as("%s <: %s", type, kind)
                                .isEqualTo(abstractToDefined.contains(type.name() + ':' + kind.name())));
            }
        }
    }

    @Test
    @DisplayName("returns the literal hierarchy root for every abstract and defined kind")
    void returnsHierarchyRoots() {
        final Map<AbsHeapType, AbsHeapType> abstractRoots = Map.ofEntries(
                Map.entry(AbsHeapType.ANY, AbsHeapType.ANY),
                Map.entry(AbsHeapType.EQ, AbsHeapType.ANY),
                Map.entry(AbsHeapType.I31, AbsHeapType.ANY),
                Map.entry(AbsHeapType.STRUCT, AbsHeapType.ANY),
                Map.entry(AbsHeapType.ARRAY, AbsHeapType.ANY),
                Map.entry(AbsHeapType.NONE, AbsHeapType.ANY),
                Map.entry(AbsHeapType.FUNC, AbsHeapType.FUNC),
                Map.entry(AbsHeapType.NOFUNC, AbsHeapType.FUNC),
                Map.entry(AbsHeapType.EXTERN, AbsHeapType.EXTERN),
                Map.entry(AbsHeapType.NOEXTERN, AbsHeapType.EXTERN),
                Map.entry(AbsHeapType.EXN, AbsHeapType.EXN),
                Map.entry(AbsHeapType.NOEXN, AbsHeapType.EXN));

        for (final AbsHeapType type : AbsHeapType.values()) {
            assertThat(HeapLattice.top(type)).as("top(%s)", type).isEqualTo(abstractRoots.get(type));
        }
        assertAll(
                () -> assertThat(HeapLattice.top(HeapLattice.DefinedKind.FUNC)).isEqualTo(AbsHeapType.FUNC),
                () -> assertThat(HeapLattice.top(HeapLattice.DefinedKind.STRUCT)).isEqualTo(AbsHeapType.ANY),
                () -> assertThat(HeapLattice.top(HeapLattice.DefinedKind.ARRAY)).isEqualTo(AbsHeapType.ANY));
    }

    @Test
    @DisplayName("classifies every composite kind")
    void classifiesComposites() {
        final FieldType field = new FieldType(new StorageType.Value(NumType.I32), Mutability.CONST);

        assertAll(
                () -> assertThat(HeapLattice.DefinedKind.of(FuncType.empty()))
                        .isEqualTo(HeapLattice.DefinedKind.FUNC),
                () -> assertThat(HeapLattice.DefinedKind.of(new StructType(List.of(field))))
                        .isEqualTo(HeapLattice.DefinedKind.STRUCT),
                () -> assertThat(HeapLattice.DefinedKind.of(new ArrayType(field)))
                        .isEqualTo(HeapLattice.DefinedKind.ARRAY));
    }

    @Test
    @DisplayName("rejects null at every public lattice boundary")
    @SuppressWarnings("DataFlowIssue")
    void rejectsNullArguments() {
        assertAll(
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> HeapLattice.matchesAbstract(null, AbsHeapType.ANY)).withMessage("sub"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> HeapLattice.matchesAbstract(AbsHeapType.ANY, null)).withMessage("sup"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> HeapLattice.definedMatchesAbstract(null, AbsHeapType.ANY))
                        .withMessage("sub"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> HeapLattice.definedMatchesAbstract(HeapLattice.DefinedKind.FUNC, null))
                        .withMessage("sup"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> HeapLattice.abstractMatchesDefined(null, HeapLattice.DefinedKind.FUNC))
                        .withMessage("sub"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> HeapLattice.abstractMatchesDefined(AbsHeapType.ANY, null))
                        .withMessage("sup"),
                () -> assertThatNullPointerException().isThrownBy(() -> HeapLattice.top((AbsHeapType) null))
                        .withMessage("type"),
                () -> assertThatNullPointerException().isThrownBy(() -> HeapLattice.top(
                                (HeapLattice.DefinedKind) null))
                        .withMessage("kind"),
                () -> assertThatNullPointerException().isThrownBy(() -> HeapLattice.DefinedKind.of(null))
                        .withMessage("type"));
    }
}
