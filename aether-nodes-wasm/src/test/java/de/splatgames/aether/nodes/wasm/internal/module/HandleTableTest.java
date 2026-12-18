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

import de.splatgames.aether.nodes.wasm.WasmBuildException;
import de.splatgames.aether.nodes.wasm.feature.WasmFeatures;
import de.splatgames.aether.nodes.wasm.handle.DataHandle;
import de.splatgames.aether.nodes.wasm.handle.ElemHandle;
import de.splatgames.aether.nodes.wasm.handle.FuncHandle;
import de.splatgames.aether.nodes.wasm.handle.GlobalHandle;
import de.splatgames.aether.nodes.wasm.handle.MemoryHandle;
import de.splatgames.aether.nodes.wasm.handle.TableHandle;
import de.splatgames.aether.nodes.wasm.handle.TagHandle;
import de.splatgames.aether.nodes.wasm.handle.TypeHandle;
import de.splatgames.aether.nodes.wasm.type.FuncType;
import de.splatgames.aether.nodes.wasm.type.GlobalType;
import de.splatgames.aether.nodes.wasm.type.Limits;
import de.splatgames.aether.nodes.wasm.type.MemoryType;
import de.splatgames.aether.nodes.wasm.type.Mutability;
import de.splatgames.aether.nodes.wasm.type.NumType;
import de.splatgames.aether.nodes.wasm.type.RefType;
import de.splatgames.aether.nodes.wasm.type.TableType;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies handle ownership, declaration lookup and final index computation.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class HandleTableTest {

    /**
     * Builder identity used by owned test handles.
     */
    private static final long BUILDER_ID = 31;

    @Test
    @DisplayName("computes external indices from frozen import counts and kind-local ordinals")
    void computesExternalIndices() {
        final AtomicInteger serials = new AtomicInteger();
        final TypeRegistry types = new TypeRegistry(BUILDER_ID, WasmFeatures.wasm3(), serials::incrementAndGet);
        final TypeHandle type = types.internFunctionType(FuncType.empty());
        final HandleTable handles = new HandleTable(BUILDER_ID, types);
        final FuncHandle imported = function(serials, "imported");
        final FuncHandle defined = function(serials, "defined");
        final TableHandle table = table(serials, "table");
        final MemoryHandle memory = memory(serials, "memory");
        final GlobalHandle global = global(serials, "global");
        final TagHandle tag = tag(serials, "tag");

        handles.add(new ModuleEntries.Function(
                imported, type, new ModuleEntries.ImportName("m", "f"), 0));
        handles.add(new ModuleEntries.Function(defined, type, null, 0));
        handles.add(new ModuleEntries.Table(table, null, 0, null));
        handles.add(new ModuleEntries.Memory(memory, null, 0));
        handles.add(new ModuleEntries.Global(global, null, 0, null));
        handles.add(new ModuleEntries.Tag(tag, type, null, 0));

        assertAll(
                () -> assertThat(handles.functionIndex(imported)).isZero(),
                () -> assertThat(handles.functionIndex(defined)).isEqualTo(1),
                () -> assertThat(handles.tableIndex(table)).isZero(),
                () -> assertThat(handles.memoryIndex(memory)).isZero(),
                () -> assertThat(handles.globalIndex(global)).isZero(),
                () -> assertThat(handles.tagIndex(tag)).isZero(),
                () -> assertThat(handles.typeIndex(type)).isZero(),
                () -> assertThat(handles.importCount(ModuleEntries.ExternKind.FUNCTION)).isEqualTo(1),
                () -> assertThat(handles.definedCount(ModuleEntries.ExternKind.FUNCTION)).isEqualTo(1),
                () -> assertThat(handles.definedCount(ModuleEntries.ExternKind.TABLE)).isEqualTo(1));
    }

    @Test
    @DisplayName("keeps data and element indices equal to declaration ordinals")
    void computesSegmentIndices() {
        final AtomicInteger serials = new AtomicInteger();
        final TypeRegistry types = new TypeRegistry(BUILDER_ID, WasmFeatures.wasm3(), serials::incrementAndGet);
        final HandleTable handles = new HandleTable(BUILDER_ID, types);
        final DataHandle data = new DataHandle(BUILDER_ID, serials.incrementAndGet(), "data");
        final ElemHandle element = new ElemHandle(BUILDER_ID, serials.incrementAndGet(), "elem");
        handles.add(new ModuleEntries.Data(data, 4, null, null, new byte[]{1}));
        handles.add(ModuleEntries.Elem.functions(
                element, 5, ModuleEntries.ElemMode.PASSIVE, null, null, RefType.FUNCREF, List.of()));

        assertAll(
                () -> assertThat(handles.dataIndex(data)).isEqualTo(4),
                () -> assertThat(handles.elemIndex(element)).isEqualTo(5));
    }

    @Test
    @DisplayName("rejects foreign handles with kind-specific literal messages")
    void rejectsForeignHandles() {
        final AtomicInteger serials = new AtomicInteger();
        final TypeRegistry types = new TypeRegistry(BUILDER_ID, WasmFeatures.wasm3(), serials::incrementAndGet);
        final HandleTable handles = new HandleTable(BUILDER_ID, types);

        assertAll(
                () -> assertThatThrownBy(() -> handles.functionIndex(new FuncHandle(99, 1, "f", FuncType.empty())))
                        .isInstanceOf(WasmBuildException.class)
                        .hasMessage("function $f belongs to another WasmModuleBuilder"),
                () -> assertThatThrownBy(() -> handles.tableIndex(new TableHandle(
                        99, 2, "t", new TableType(RefType.FUNCREF, Limits.of(0)))))
                        .isInstanceOf(WasmBuildException.class)
                        .hasMessage("table $t belongs to another WasmModuleBuilder"),
                () -> assertThatThrownBy(() -> handles.memoryIndex(new MemoryHandle(
                        99, 3, "m", new MemoryType(Limits.of(0)))))
                        .isInstanceOf(WasmBuildException.class)
                        .hasMessage("memory $m belongs to another WasmModuleBuilder"),
                () -> assertThatThrownBy(() -> handles.globalIndex(new GlobalHandle(
                        99, 4, "g", new GlobalType(NumType.I32, Mutability.CONST))))
                        .isInstanceOf(WasmBuildException.class)
                        .hasMessage("global $g belongs to another WasmModuleBuilder"),
                () -> assertThatThrownBy(() -> handles.tagIndex(new TagHandle(99, 5, "e", FuncType.empty())))
                        .isInstanceOf(WasmBuildException.class)
                        .hasMessage("tag $e belongs to another WasmModuleBuilder"),
                () -> assertThatThrownBy(() -> handles.dataIndex(new DataHandle(99, 6, "d")))
                        .isInstanceOf(WasmBuildException.class)
                        .hasMessage("data segment $d belongs to another WasmModuleBuilder"),
                () -> assertThatThrownBy(() -> handles.elemIndex(new ElemHandle(99, 7, "e")))
                        .isInstanceOf(WasmBuildException.class)
                        .hasMessage("element segment $e belongs to another WasmModuleBuilder"));
    }

    @Test
    @DisplayName("rejects owned but undeclared handles and null lookups")
    void rejectsUnknownAndNullHandles() {
        final AtomicInteger serials = new AtomicInteger();
        final TypeRegistry types = new TypeRegistry(BUILDER_ID, WasmFeatures.wasm3(), serials::incrementAndGet);
        final HandleTable handles = new HandleTable(BUILDER_ID, types);
        final FuncHandle unknown = new FuncHandle(BUILDER_ID, 999, "missing", FuncType.empty());

        assertAll(
                () -> assertThatThrownBy(() -> handles.functionIndex(unknown))
                        .isInstanceOf(WasmBuildException.class)
                        .hasMessage("function $missing is not declared in this module"),
                () -> assertThatNullPointerException().isThrownBy(() -> handles.functionIndex(null)));
    }

    /**
     * Creates an owned function handle.
     */
    @NotNull
    private static FuncHandle function(@NotNull final AtomicInteger serials,
            @NotNull final String name) {
        return new FuncHandle(BUILDER_ID, serials.incrementAndGet(), name, FuncType.empty());
    }

    /**
     * Creates an owned table handle.
     */
    @NotNull
    private static TableHandle table(@NotNull final AtomicInteger serials,
            @NotNull final String name) {
        return new TableHandle(
                BUILDER_ID, serials.incrementAndGet(), name,
                new TableType(RefType.FUNCREF, Limits.of(0)));
    }

    /**
     * Creates an owned memory handle.
     */
    @NotNull
    private static MemoryHandle memory(@NotNull final AtomicInteger serials,
            @NotNull final String name) {
        return new MemoryHandle(
                BUILDER_ID, serials.incrementAndGet(), name, new MemoryType(Limits.of(0)));
    }

    /**
     * Creates an owned global handle.
     */
    @NotNull
    private static GlobalHandle global(@NotNull final AtomicInteger serials,
            @NotNull final String name) {
        return new GlobalHandle(
                BUILDER_ID, serials.incrementAndGet(), name,
                new GlobalType(NumType.I32, Mutability.CONST));
    }

    /**
     * Creates an owned tag handle.
     */
    @NotNull
    private static TagHandle tag(@NotNull final AtomicInteger serials,
            @NotNull final String name) {
        return new TagHandle(BUILDER_ID, serials.incrementAndGet(), name, FuncType.empty());
    }
}
