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

package de.splatgames.aether.nodes.wasm.internal.section;

import de.splatgames.aether.nodes.wasm.ChicoryOracle;
import de.splatgames.aether.nodes.wasm.feature.WasmFeatures;
import de.splatgames.aether.nodes.wasm.handle.DataHandle;
import de.splatgames.aether.nodes.wasm.handle.ElemHandle;
import de.splatgames.aether.nodes.wasm.handle.FuncHandle;
import de.splatgames.aether.nodes.wasm.handle.GlobalHandle;
import de.splatgames.aether.nodes.wasm.handle.MemoryHandle;
import de.splatgames.aether.nodes.wasm.handle.TableHandle;
import de.splatgames.aether.nodes.wasm.handle.TagHandle;
import de.splatgames.aether.nodes.wasm.handle.TypeHandle;
import de.splatgames.aether.nodes.wasm.internal.body.ConstExpr;
import de.splatgames.aether.nodes.wasm.internal.body.ConstOp;
import de.splatgames.aether.nodes.wasm.internal.body.EncodedBody;
import de.splatgames.aether.nodes.wasm.internal.module.FakeIndexResolver;
import de.splatgames.aether.nodes.wasm.internal.module.IndexResolver;
import de.splatgames.aether.nodes.wasm.internal.module.ModuleEntries;
import de.splatgames.aether.nodes.wasm.internal.module.ModuleSnapshot;
import de.splatgames.aether.nodes.wasm.internal.module.TypeRegistry;
import de.splatgames.aether.nodes.wasm.type.FuncType;
import de.splatgames.aether.nodes.wasm.type.GlobalType;
import de.splatgames.aether.nodes.wasm.type.HeapType;
import de.splatgames.aether.nodes.wasm.type.Limits;
import de.splatgames.aether.nodes.wasm.type.MemoryType;
import de.splatgames.aether.nodes.wasm.type.Mutability;
import de.splatgames.aether.nodes.wasm.type.NumType;
import de.splatgames.aether.nodes.wasm.type.RefType;
import de.splatgames.aether.nodes.wasm.type.TableType;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Function;
import java.util.stream.Collectors;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies literal standard-section payloads and independent Chicory validation.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class SectionEncoderTest {

    /**
     * Builder identity shared by fixture handles.
     */
    private static final long BUILDER_ID = 71;

    @Test
    @DisplayName("encodes one literal payload for every non-code standard section")
    void encodesEveryStandardSection() {
        final Fixture fixture = fixture();

        final List<EncodedSection> sections = SectionEncoder.encode(
                fixture.snapshot(), fixture.types(), fixture.resolver());
        final Map<Integer, EncodedSection> byId = sections.stream()
                .collect(Collectors.toMap(EncodedSection::id, Function.identity()));

        assertAll(
                () -> assertThat(sections).extracting(EncodedSection::id)
                        .containsExactly(1, 2, 3, 4, 5, 13, 6, 7, 8, 9, 12, 11),
                () -> assertThat(hex(byId.get(1).payload())).isEqualTo("01600000"),
                () -> assertThat(hex(byId.get(2).payload())).isEqualTo("01016d01660000"),
                () -> assertThat(hex(byId.get(3).payload())).isEqualTo("0100"),
                () -> assertThat(hex(byId.get(4).payload())).isEqualTo("01700001"),
                () -> assertThat(hex(byId.get(5).payload())).isEqualTo("010001"),
                () -> assertThat(hex(byId.get(13).payload())).isEqualTo("010000"),
                () -> assertThat(hex(byId.get(6).payload())).isEqualTo("017f00412a0b"),
                () -> assertThat(hex(byId.get(7).payload())).isEqualTo("010372756e0001"),
                () -> assertThat(hex(byId.get(8).payload())).isEqualTo("01"),
                () -> assertThat(hex(byId.get(9).payload())).isEqualTo("010041000b0101"),
                () -> assertThat(hex(byId.get(12).payload())).isEqualTo("01"),
                () -> assertThat(hex(byId.get(11).payload())).isEqualTo("010041000b017a"));

        final EncodedBody body = new EncodedBody(1, "run", new byte[]{0, 0x0B}, List.of(), 0);
        final byte[] module = ModuleWriter.write(sections, List.of(body), List.of()).bytes();
        assertThat(ChicoryOracle.validationError(module)).isNull();
    }

    @Test
    @DisplayName("encodes all selected element segment flag forms literally")
    void encodesElementForms() {
        final AtomicInteger serials = new AtomicInteger();
        final TypeRegistry types = new TypeRegistry(BUILDER_ID, WasmFeatures.wasm3(), serials::incrementAndGet);
        final TypeHandle functionType = types.internFunctionType(FuncType.empty());
        final FuncHandle function = new FuncHandle(BUILDER_ID, 20, "f", FuncType.empty());
        final TableHandle table0 = new TableHandle(
                BUILDER_ID, 21, "t0", new TableType(RefType.FUNCREF, Limits.of(1)));
        final TableHandle table1 = new TableHandle(
                BUILDER_ID, 22, "t1", new TableType(RefType.FUNCREF, Limits.of(1)));
        final ConstExpr offset = i32(0);
        final ConstExpr item = new ConstExpr(
                List.of(new ConstOp.RefFunc(function)),
                new RefType(false, new HeapType.Indexed(functionType)), List.of(function));
        final FakeIndexResolver resolver = new FakeIndexResolver()
                .put(functionType, 0).put(function, 0).put(table0, 0).put(table1, 1);

        final ModuleEntries.Elem activeZero = ModuleEntries.Elem.functions(
                new ElemHandle(BUILDER_ID, 30, "a0"), 0, ModuleEntries.ElemMode.ACTIVE,
                table0, offset, RefType.FUNCREF, List.of(function));
        final ModuleEntries.Elem activeOne = ModuleEntries.Elem.functions(
                new ElemHandle(BUILDER_ID, 31, "a1"), 0, ModuleEntries.ElemMode.ACTIVE,
                table1, offset, RefType.FUNCREF, List.of(function));
        final ModuleEntries.Elem typed = ModuleEntries.Elem.items(
                new ElemHandle(BUILDER_ID, 32, "typed"), 0, ModuleEntries.ElemMode.ACTIVE,
                table0, offset, new RefType(true, new HeapType.Indexed(functionType)), List.of(item));
        final ModuleEntries.Elem passive = ModuleEntries.Elem.functions(
                new ElemHandle(BUILDER_ID, 33, "passive"), 0, ModuleEntries.ElemMode.PASSIVE,
                null, null, RefType.FUNCREF, List.of(function));
        final ModuleEntries.Elem declarative = ModuleEntries.Elem.functions(
                null, 0, ModuleEntries.ElemMode.DECLARATIVE,
                null, null, RefType.FUNCREF, List.of(function));

        assertAll(
                () -> assertThat(elementHex(activeZero, types, resolver))
                        .isEqualTo("010041000b0100"),
                () -> assertThat(elementHex(activeOne, types, resolver))
                        .isEqualTo("01020141000b000100"),
                () -> assertThat(elementHex(typed, types, resolver))
                        .isEqualTo("01060041000b630001d2000b"),
                () -> assertThat(elementHex(passive, types, resolver))
                        .isEqualTo("01057001d2000b"),
                () -> assertThat(elementHex(declarative, types, resolver))
                        .isEqualTo("0103000100"));
    }

    @Test
    @DisplayName("encodes active memory-zero, active indexed-memory and passive data flags")
    void encodesDataForms() {
        final AtomicInteger serials = new AtomicInteger();
        final TypeRegistry types = new TypeRegistry(BUILDER_ID, WasmFeatures.wasm3(), serials::incrementAndGet);
        final MemoryType memoryType = new MemoryType(Limits.of(1));
        final MemoryHandle memory0 = new MemoryHandle(BUILDER_ID, 40, "m0", memoryType);
        final MemoryHandle memory1 = new MemoryHandle(BUILDER_ID, 41, "m1", memoryType);
        final FakeIndexResolver resolver = new FakeIndexResolver().put(memory0, 0).put(memory1, 1);
        final DataHandle handle = new DataHandle(BUILDER_ID, 42, "d");

        final ModuleEntries.Data activeZero = new ModuleEntries.Data(
                handle, 0, memory0, i32(0), new byte[]{(byte) 0xAA});
        final ModuleEntries.Data activeOne = new ModuleEntries.Data(
                handle, 0, memory1, i32(0), new byte[]{(byte) 0xAA});
        final ModuleEntries.Data passive = new ModuleEntries.Data(
                handle, 0, null, null, new byte[]{(byte) 0xAA});

        assertAll(
                () -> assertThat(dataHex(activeZero, types, resolver)).isEqualTo("010041000b01aa"),
                () -> assertThat(dataHex(activeOne, types, resolver)).isEqualTo("01020141000b01aa"),
                () -> assertThat(dataHex(passive, types, resolver)).isEqualTo("010101aa"));
    }

    /**
     * Creates the all-section fixture.
     */
    @NotNull
    private static Fixture fixture() {
        final AtomicInteger serials = new AtomicInteger();
        final TypeRegistry types = new TypeRegistry(BUILDER_ID, WasmFeatures.wasm3(), serials::incrementAndGet);
        final TypeHandle type = types.internFunctionType(FuncType.empty());
        final FuncHandle imported = new FuncHandle(BUILDER_ID, 10, "imported", FuncType.empty());
        final FuncHandle function = new FuncHandle(BUILDER_ID, 11, "run", FuncType.empty());
        final TableHandle table = new TableHandle(
                BUILDER_ID, 12, "table", new TableType(RefType.FUNCREF, Limits.of(1)));
        final MemoryHandle memory = new MemoryHandle(
                BUILDER_ID, 13, "memory", new MemoryType(Limits.of(1)));
        final TagHandle tag = new TagHandle(BUILDER_ID, 14, "tag", FuncType.empty());
        final GlobalHandle global = new GlobalHandle(
                BUILDER_ID, 15, "answer", new GlobalType(NumType.I32, Mutability.CONST));
        final ModuleEntries.Function importedEntry = new ModuleEntries.Function(
                imported, type, new ModuleEntries.ImportName("m", "f"), 0);
        final ModuleEntries.Function functionEntry = new ModuleEntries.Function(function, type, null, 0);
        final ModuleEntries.Table tableEntry = new ModuleEntries.Table(table, null, 0, null);
        final ModuleEntries.Memory memoryEntry = new ModuleEntries.Memory(memory, null, 0);
        final ModuleEntries.Tag tagEntry = new ModuleEntries.Tag(tag, type, null, 0);
        final ModuleEntries.Global globalEntry = new ModuleEntries.Global(global, null, 0, i32(42));
        final ModuleEntries.Elem element = ModuleEntries.Elem.functions(
                new ElemHandle(BUILDER_ID, 16, "elem"), 0, ModuleEntries.ElemMode.ACTIVE,
                table, i32(0), RefType.FUNCREF, List.of(function));
        final ModuleEntries.Data data = new ModuleEntries.Data(
                new DataHandle(BUILDER_ID, 17, "data"), 0, memory, i32(0), new byte[]{0x7A});
        final ModuleSnapshot snapshot = new ModuleSnapshot(
                List.of(importedEntry), List.of(functionEntry), List.of(tableEntry), List.of(memoryEntry),
                List.of(tagEntry), List.of(globalEntry),
                List.of(new ModuleEntries.Export("run", ModuleEntries.ExternKind.FUNCTION, function)),
                function, List.of(element), true, List.of(data), List.of());
        final FakeIndexResolver resolver = new FakeIndexResolver()
                .put(type, 0).put(imported, 0).put(function, 1).put(table, 0)
                .put(memory, 0).put(tag, 0).put(global, 0);
        return new Fixture(types, resolver, snapshot);
    }

    /**
     * Creates one checked i32 constant expression.
     */
    @NotNull
    private static ConstExpr i32(final int value) {
        return new ConstExpr(List.of(new ConstOp.I32Const(value)), NumType.I32, List.of());
    }

    /**
     * Returns one element-section payload in hexadecimal.
     */
    @NotNull
    private static String elementHex(@NotNull final ModuleEntries.Elem element,
            @NotNull final TypeRegistry types,
            @NotNull final IndexResolver resolver) {
        final ModuleSnapshot snapshot = new ModuleSnapshot(
                List.of(), List.of(), List.of(), List.of(), List.of(), List.of(), List.of(),
                null, List.of(element), false, List.of(), List.of());
        return hex(section(SectionEncoder.encode(snapshot, types, resolver), 9).payload());
    }

    /**
     * Returns one data-section payload in hexadecimal.
     */
    @NotNull
    private static String dataHex(@NotNull final ModuleEntries.Data data,
            @NotNull final TypeRegistry types,
            @NotNull final IndexResolver resolver) {
        final ModuleSnapshot snapshot = new ModuleSnapshot(
                List.of(), List.of(), List.of(), List.of(), List.of(), List.of(), List.of(),
                null, List.of(), false, List.of(data), List.of());
        return hex(section(SectionEncoder.encode(snapshot, types, resolver), 11).payload());
    }

    /**
     * Finds one encoded section by id.
     */
    @NotNull
    private static EncodedSection section(@NotNull final List<EncodedSection> sections, final int id) {
        return sections.stream().filter(candidate -> candidate.id() == id).findFirst().orElseThrow();
    }

    /**
     * Renders bytes as lower-case hexadecimal.
     */
    @NotNull
    private static String hex(@NotNull final byte @NotNull [] bytes) {
        return HexFormat.of().formatHex(bytes);
    }

    /**
     * Carries the full-section fixture.
     *
     * @param types canonical type registry
     * @param resolver final index resolver
     * @param snapshot declaration snapshot
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record Fixture(@NotNull TypeRegistry types,
            @NotNull FakeIndexResolver resolver,
            @NotNull ModuleSnapshot snapshot) {
    }
}
