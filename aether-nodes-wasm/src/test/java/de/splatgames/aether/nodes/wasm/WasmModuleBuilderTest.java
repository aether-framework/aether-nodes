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

import com.dylibso.chicory.runtime.Instance;
import de.splatgames.aether.nodes.diagnostic.Diagnostic;
import de.splatgames.aether.nodes.diagnostic.Severity;
import de.splatgames.aether.nodes.wasm.binary.CustomPlacement;
import de.splatgames.aether.nodes.wasm.binary.FunctionLayout;
import de.splatgames.aether.nodes.wasm.binary.WasmBinary;
import de.splatgames.aether.nodes.wasm.code.CodeBuilder;
import de.splatgames.aether.nodes.wasm.code.ConstExprBuilder;
import de.splatgames.aether.nodes.wasm.feature.WasmFeature;
import de.splatgames.aether.nodes.wasm.feature.WasmFeatures;
import de.splatgames.aether.nodes.wasm.handle.FuncHandle;
import de.splatgames.aether.nodes.wasm.handle.GlobalHandle;
import de.splatgames.aether.nodes.wasm.handle.MemoryHandle;
import de.splatgames.aether.nodes.wasm.handle.TableHandle;
import de.splatgames.aether.nodes.wasm.handle.TagHandle;
import de.splatgames.aether.nodes.wasm.handle.TypeHandle;
import de.splatgames.aether.nodes.wasm.type.AbsHeapType;
import de.splatgames.aether.nodes.wasm.type.AddressType;
import de.splatgames.aether.nodes.wasm.type.FuncType;
import de.splatgames.aether.nodes.wasm.type.GlobalType;
import de.splatgames.aether.nodes.wasm.type.HeapType;
import de.splatgames.aether.nodes.wasm.type.Limits;
import de.splatgames.aether.nodes.wasm.type.MemoryType;
import de.splatgames.aether.nodes.wasm.type.Mutability;
import de.splatgames.aether.nodes.wasm.type.NumType;
import de.splatgames.aether.nodes.wasm.type.RefType;
import de.splatgames.aether.nodes.wasm.type.TableType;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.Collections;
import java.util.HexFormat;
import java.util.List;
import java.util.function.Consumer;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatNoException;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies the public module-builder facade, module validity and independent runtime behaviour.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class WasmModuleBuilderTest {

    /**
     * Empty function signature shared by tests.
     */
    private static final FuncType EMPTY_FUNCTION = FuncType.empty();

    /**
     * Immutable i32 global type shared by tests.
     */
    private static final GlobalType CONST_I32 = new GlobalType(NumType.I32, Mutability.CONST);

    /**
     * Nullable funcref table type with one initial entry.
     */
    private static final TableType FUNC_TABLE = new TableType(RefType.FUNCREF, Limits.of(1));

    /**
     * One-page 32-bit memory type.
     */
    private static final MemoryType ONE_PAGE_MEMORY = new MemoryType(Limits.of(1));

    @Test
    @DisplayName("create defaults to WebAssembly 3 and emits the golden exported global module")
    void createsDefaultGoldenGlobalModule() {
        final WasmModuleBuilder module = WasmModuleBuilder.create();
        final GlobalHandle answer = module.global("answer", CONST_I32, init -> init.i32Const(42));
        module.exportGlobal("answer", answer);

        final WasmBinary binary = module.build();
        final String encoded = HexFormat.ofDelimiter(" ").formatHex(binary.bytes());
        final Instance instance = ChicoryOracle.instantiate(binary.bytes());

        assertAll(
                () -> assertThat(encoded).isEqualTo(
                        "00 61 73 6d 01 00 00 00 06 06 01 7f 00 41 2a 0b 07 0a 01 06 61 6e 73 77 65 72 03 00"),
                () -> assertThat(ChicoryOracle.validationError(binary.bytes())).isNull(),
                () -> assertThat(instance.exports().global("answer").getValue()).isEqualTo(42L),
                () -> assertThat(binary.warnings()).isEmpty(),
                () -> assertThat(module.toString()).isEqualTo("WasmModuleBuilder[functions=0, built=true]"));
    }

    @Test
    @DisplayName("emits the golden end-only exported function module")
    void emitsGoldenEndOnlyFunctionModule() {
        final WasmModuleBuilder module = WasmModuleBuilder.create();
        final FuncHandle run = module.function("run", EMPTY_FUNCTION, code -> {
        });
        module.exportFunction("run", run);

        final WasmBinary binary = module.build();

        assertAll(
                () -> assertThat(HexFormat.ofDelimiter(" ").formatHex(binary.bytes())).isEqualTo(
                        "00 61 73 6d 01 00 00 00 01 04 01 60 00 00 03 02 01 00 07 07 01 03 72 75 6e 00 00 "
                                + "0a 04 01 02 00 0b"),
                () -> assertThat(ChicoryOracle.validationError(binary.bytes())).isNull(),
                () -> assertThat(binary.codeSectionPayloadStart()).isEqualTo(29),
                () -> assertThat(binary.functions()).singleElement().satisfies(layout -> {
                    assertThat(layout.functionIndex()).isZero();
                    assertThat(layout.bodyStart()).isEqualTo(31);
                    assertThat(layout.bodyEnd()).isEqualTo(33);
                }));
    }

    @Test
    @DisplayName("active data initializes an exported memory in the independent runtime")
    void initializesExportedMemory() {
        final WasmModuleBuilder module = WasmModuleBuilder.create();
        final MemoryHandle memory = module.memory("memory", ONE_PAGE_MEMORY);
        module.activeData(memory, offset -> offset.i32Const(4), new byte[]{10, 20, 30});
        module.exportMemory("memory", memory);

        final WasmBinary binary = module.build();
        final Instance instance = ChicoryOracle.instantiate(binary.bytes());

        assertAll(
                () -> assertThat(ChicoryOracle.validationError(binary.bytes())).isNull(),
                () -> assertThat(instance.exports().memory("memory").readBytes(4, 3))
                        .containsExactly((byte) 10, (byte) 20, (byte) 30));
    }

    @Test
    @DisplayName("uses function indices for a non-nullable function-reference table")
    void writesCompactElementsForNonNullableFunctionReferences() {
        final WasmModuleBuilder module = WasmModuleBuilder.create();
        final FuncHandle function = module.function("f", EMPTY_FUNCTION, code -> {
        });
        final TableHandle table = module.table(
                "table", new TableType(new RefType(false, AbsHeapType.FUNC), Limits.of(2)),
                initializer -> initializer.refFunc(function));
        module.activeElements(table, offset -> offset.i32Const(0), List.of(function, function));

        final WasmBinary binary = module.build();

        assertAll(
                () -> assertThat(HexFormat.of().formatHex(binary.bytes())).contains("0908010041000b020000"),
                () -> assertThat(ChicoryOracle.validationError(binary.bytes())).isNull());
    }

    @Test
    @DisplayName("rejects null at every public reference-parameter boundary with its parameter name")
    @SuppressWarnings("DataFlowIssue")
    void rejectsNullPublicArguments() {
        final WasmModuleBuilder module = WasmModuleBuilder.create();
        final FuncHandle function = module.function("f", EMPTY_FUNCTION, code -> {
        });
        final TableHandle table = module.table("t", FUNC_TABLE);
        final MemoryHandle memory = module.memory("m", ONE_PAGE_MEMORY);
        final GlobalHandle global = module.global("g", CONST_I32, init -> init.i32Const(0));
        final TagHandle tag = module.tag("tag", EMPTY_FUNCTION);
        final Consumer<ConstExprBuilder> i32Zero = init -> init.i32Const(0);
        final Consumer<CodeBuilder> emptyBody = code -> {
        };

        assertAll(
                () -> assertThatNullPointerException().isThrownBy(() -> WasmModuleBuilder.create(null))
                        .withMessage("features"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> module.importFunction(null, "f", EMPTY_FUNCTION)).withMessage("module"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> module.importFunction("m", null, EMPTY_FUNCTION)).withMessage("name"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> module.importFunction("m", "f", (FuncType) null)).withMessage("type"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> module.importFunction("m", "f", (TypeHandle) null)).withMessage("type"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> module.importTable(null, "t", FUNC_TABLE)).withMessage("module"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> module.importTable("m", null, FUNC_TABLE)).withMessage("name"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> module.importTable("m", "t", null)).withMessage("type"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> module.importMemory(null, "m", ONE_PAGE_MEMORY)).withMessage("module"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> module.importMemory("m", null, ONE_PAGE_MEMORY)).withMessage("name"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> module.importMemory("m", "x", null)).withMessage("type"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> module.importGlobal(null, "g", CONST_I32)).withMessage("module"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> module.importGlobal("m", null, CONST_I32)).withMessage("name"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> module.importGlobal("m", "g", null)).withMessage("type"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> module.importTag(null, "tag", EMPTY_FUNCTION)).withMessage("module"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> module.importTag("m", null, EMPTY_FUNCTION)).withMessage("name"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> module.importTag("m", "tag", null)).withMessage("type"),
                () -> assertThatNullPointerException().isThrownBy(() -> module.functionType(null)).withMessage("type"),
                () -> assertThatNullPointerException().isThrownBy(() -> module.recGroup(null)).withMessage("group"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> module.function(null, EMPTY_FUNCTION, emptyBody)).withMessage("debugName"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> module.function("x", (FuncType) null, emptyBody)).withMessage("type"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> module.function("x", (TypeHandle) null, emptyBody)).withMessage("type"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> module.function("x", EMPTY_FUNCTION, null)).withMessage("body"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> module.deferredFunction(null, EMPTY_FUNCTION)).withMessage("debugName"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> module.deferredFunction("x", (FuncType) null)).withMessage("type"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> module.deferredFunction("x", (TypeHandle) null)).withMessage("type"),
                () -> assertThatNullPointerException().isThrownBy(() -> module.table(null, FUNC_TABLE))
                        .withMessage("debugName"),
                () -> assertThatNullPointerException().isThrownBy(() -> module.table("x", null))
                        .withMessage("type"),
                () -> assertThatNullPointerException().isThrownBy(() -> module.table(null, FUNC_TABLE, i32Zero))
                        .withMessage("debugName"),
                () -> assertThatNullPointerException().isThrownBy(() -> module.table("x", null, i32Zero))
                        .withMessage("type"),
                () -> assertThatNullPointerException().isThrownBy(() -> module.table("x", FUNC_TABLE, null))
                        .withMessage("init"),
                () -> assertThatNullPointerException().isThrownBy(() -> module.memory(null, ONE_PAGE_MEMORY))
                        .withMessage("debugName"),
                () -> assertThatNullPointerException().isThrownBy(() -> module.memory("x", null))
                        .withMessage("type"),
                () -> assertThatNullPointerException().isThrownBy(() -> module.tag(null, EMPTY_FUNCTION))
                        .withMessage("debugName"),
                () -> assertThatNullPointerException().isThrownBy(() -> module.tag("x", null))
                        .withMessage("type"),
                () -> assertThatNullPointerException().isThrownBy(() -> module.global(null, CONST_I32, i32Zero))
                        .withMessage("debugName"),
                () -> assertThatNullPointerException().isThrownBy(() -> module.global("x", null, i32Zero))
                        .withMessage("type"),
                () -> assertThatNullPointerException().isThrownBy(() -> module.global("x", CONST_I32, null))
                        .withMessage("init"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> module.activeData(null, i32Zero, new byte[0])).withMessage("memory"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> module.activeData(memory, null, new byte[0])).withMessage("offset"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> module.activeData(memory, i32Zero, null)).withMessage("bytes"),
                () -> assertThatNullPointerException().isThrownBy(() -> module.passiveData(null)).withMessage("bytes"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> module.activeElements(null, i32Zero, List.of(function)))
                        .withMessage("table"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> module.activeElements(table, null, List.of(function)))
                        .withMessage("offset"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> module.activeElements(table, i32Zero, null)).withMessage("functions"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> module.passiveElements(null, List.of())).withMessage("type"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> module.passiveElements(RefType.FUNCREF, null)).withMessage("items"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> module.declarativeElements(null)).withMessage("functions"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> module.exportFunction(null, function)).withMessage("name"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> module.exportFunction("x", null)).withMessage("function"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> module.exportTable(null, table)).withMessage("name"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> module.exportTable("x", null)).withMessage("table"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> module.exportMemory(null, memory)).withMessage("name"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> module.exportMemory("x", null)).withMessage("memory"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> module.exportGlobal(null, global)).withMessage("name"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> module.exportGlobal("x", null)).withMessage("global"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> module.exportTag(null, tag)).withMessage("name"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> module.exportTag("x", null)).withMessage("tag"),
                () -> assertThatNullPointerException().isThrownBy(() -> module.start(null)).withMessage("function"),
                () -> assertThatNullPointerException().isThrownBy(() -> module.debug(null)).withMessage("options"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> module.customSection(null, CustomPlacement.FIRST, new byte[0]))
                        .withMessage("name"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> module.customSection("x", null, new byte[0])).withMessage("placement"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> module.customSection("x", CustomPlacement.FIRST, null))
                        .withMessage("payload"));
    }

    @Test
    @DisplayName("rejects unpaired UTF-16 surrogates and duplicate export names across kinds")
    void rejectsInvalidAndDuplicateExportNames() {
        final WasmModuleBuilder invalid = WasmModuleBuilder.create();
        final FuncHandle function = invalid.function("f", EMPTY_FUNCTION, code -> {
        });

        assertThatIllegalArgumentException()
                .isThrownBy(() -> invalid.exportFunction("a\uD800", function))
                .withMessageContaining("surrogate");

        final WasmModuleBuilder duplicate = WasmModuleBuilder.create();
        final FuncHandle exportedFunction = duplicate.function("f", EMPTY_FUNCTION, code -> {
        });
        final MemoryHandle memory = duplicate.memory("m", ONE_PAGE_MEMORY);
        duplicate.exportFunction("same", exportedFunction);

        assertThatThrownBy(() -> duplicate.exportMemory("same", memory))
                .isInstanceOf(WasmBuildException.class)
                .hasMessage("export name \"same\" is already used by function $f");
    }

    @Test
    @DisplayName("mutable global export requires mutable-globals support")
    void gatesMutableGlobalExports() {
        final WasmFeatures features = WasmFeatures.wasm1().without(WasmFeature.MUTABLE_GLOBALS);
        final WasmModuleBuilder module = WasmModuleBuilder.create(features);
        final GlobalHandle global = module.global(
                "mutable", new GlobalType(NumType.I32, Mutability.VAR), init -> init.i32Const(0));

        assertThatThrownBy(() -> module.exportGlobal("mutable", global))
                .isInstanceOf(WasmBuildException.class)
                .hasMessageContaining("MUTABLE_GLOBALS");
    }

    @Test
    @DisplayName("memory and table declarations enforce unsigned core limits")
    void enforcesCoreLimits() {
        assertAll(
                () -> assertThatThrownBy(() -> WasmModuleBuilder.create().memory(
                                "m", new MemoryType(Limits.of(65_537))))
                        .isInstanceOf(WasmBuildException.class)
                        .hasMessage("memory $m has minimum 65537, above the maximum 65536 pages for a 32-bit memory"),
                () -> assertThatThrownBy(() -> WasmModuleBuilder.create().memory(
                                "m", new MemoryType(Limits.of(2, 1))))
                        .isInstanceOf(WasmBuildException.class)
                        .hasMessage("memory $m has maximum 1 below its minimum 2"),
                () -> assertThatThrownBy(() -> WasmModuleBuilder.create().memory(
                                "m64", new MemoryType(Limits.of(AddressType.I64, 281_474_976_710_657L))))
                        .isInstanceOf(WasmBuildException.class)
                        .hasMessageContaining("above the maximum 281474976710656 pages for a 64-bit memory"),
                () -> assertThatThrownBy(() -> WasmModuleBuilder.create().memory(
                                "m64", new MemoryType(Limits.of(AddressType.I64, -1L))))
                        .isInstanceOf(WasmBuildException.class)
                        .hasMessageContaining("18446744073709551615"),
                () -> assertThatThrownBy(() -> WasmModuleBuilder.create().table(
                                "t", new TableType(RefType.FUNCREF, Limits.of(4_294_967_296L))))
                        .isInstanceOf(WasmBuildException.class)
                        .hasMessageContaining("4294967296"));

        final WasmModuleBuilder accepted = WasmModuleBuilder.create();
        accepted.memory("m64", new MemoryType(Limits.of(AddressType.I64, 281_474_976_710_656L)));
        assertThatNoException().isThrownBy(accepted::build);
    }

    @Test
    @DisplayName("non-nullable tables require an explicit checked initializer")
    void requiresNonNullableTableInitializer() {
        final TableType nonNullable = new TableType(new RefType(false, AbsHeapType.FUNC), Limits.of(1));

        assertThatThrownBy(() -> WasmModuleBuilder.create().table("t", nonNullable))
                .isInstanceOf(WasmBuildException.class)
                .hasMessage("table $t has the non-nullable element type (ref func) and needs an initializer");

        final WasmModuleBuilder module = WasmModuleBuilder.create();
        final FuncHandle function = module.function("f", EMPTY_FUNCTION, code -> {
        });
        module.table("t", nonNullable, init -> init.refFunc(function));
        final WasmBinary binary = module.build();

        assertThat(ChicoryOracle.validationError(binary.bytes())).isNull();
    }

    @Test
    @DisplayName("explicit table initializers require function-references support")
    void gatesExplicitTableInitializers() {
        final WasmModuleBuilder module = WasmModuleBuilder.create(
                WasmFeatures.wasm3().without(WasmFeature.FUNCTION_REFERENCES));

        assertThatThrownBy(() -> module.table("t", FUNC_TABLE, init -> init.refNull(AbsHeapType.FUNC)))
                .isInstanceOf(WasmBuildException.class)
                .hasMessageContaining("FUNCTION_REFERENCES");
    }

    @Test
    @DisplayName("tags must be result-free and starts must have the empty signature")
    void checksTagAndStartSignatures() {
        final FuncType returnsI32 = FuncType.of(List.of(), List.of(NumType.I32));

        assertThatThrownBy(() -> WasmModuleBuilder.create().tag("tag", returnsI32))
                .isInstanceOf(WasmBuildException.class)
                .hasMessage("tag $tag has results [i32]; tag types must have none");

        final WasmModuleBuilder wrongStart = WasmModuleBuilder.create();
        final FuncHandle resultFunction = wrongStart.deferredFunction("result", returnsI32).handle();
        assertThatThrownBy(() -> wrongStart.start(resultFunction))
                .isInstanceOf(WasmBuildException.class)
                .hasMessage("the start function $result has type (func (result i32)); it must take and return nothing");

        final WasmModuleBuilder duplicateStart = WasmModuleBuilder.create();
        final FuncHandle first = duplicateStart.function("first", EMPTY_FUNCTION, code -> {
        });
        final FuncHandle second = duplicateStart.function("second", EMPTY_FUNCTION, code -> {
        });
        duplicateStart.start(first);
        assertThatThrownBy(() -> duplicateStart.start(second))
                .isInstanceOf(WasmBuildException.class)
                .hasMessage("the start function is already $first");
    }

    @Test
    @DisplayName("an imported empty function may be the start function")
    void acceptsImportedStartFunction() {
        final WasmModuleBuilder module = WasmModuleBuilder.create();
        final FuncHandle imported = module.importFunction("env", "start", EMPTY_FUNCTION);
        module.start(imported);

        final WasmBinary binary = module.build();

        assertThat(ChicoryOracle.validationError(binary.bytes())).isNull();
    }

    @Test
    @DisplayName("reserves builder-owned custom section names and accepts case-sensitive neighbours")
    void checksReservedCustomNames() {
        final List<String> reserved = List.of(
                "name", "sourceMappingURL", "producers", "build_id", "metadata.code.branch_hint");
        for (final String name : reserved) {
            final WasmModuleBuilder module = WasmModuleBuilder.create();
            assertThatThrownBy(() -> module.customSection(name, CustomPlacement.FIRST, new byte[0]))
                    .isInstanceOf(WasmBuildException.class)
                    .hasMessage("custom section name \"" + name + "\" is reserved for sections the builder writes");
        }

        final WasmModuleBuilder accepted = WasmModuleBuilder.create();
        accepted.customSection("metadata.codex", CustomPlacement.FIRST, new byte[]{1});
        accepted.customSection("Name", CustomPlacement.LAST, new byte[]{2});
        final WasmBinary binary = accepted.build();

        assertAll(
                () -> assertThat(ChicoryOracle.validationError(binary.bytes())).isNull(),
                () -> assertThat(new String(binary.bytes(), java.nio.charset.StandardCharsets.ISO_8859_1))
                        .contains("metadata.codex", "Name"));
    }

    @Test
    @DisplayName("active data offsets match the target memory address width")
    void checksActiveDataOffsetWidth() {
        final WasmModuleBuilder wrong = WasmModuleBuilder.create();
        final MemoryHandle wrongMemory = wrong.memory(
                "m64", new MemoryType(Limits.of(AddressType.I64, 1)));
        assertThatThrownBy(() -> wrong.activeData(wrongMemory, offset -> offset.i32Const(0), new byte[0]))
                .isInstanceOf(WasmBuildException.class)
                .hasMessageContaining("must produce exactly one value of type i64");

        final WasmModuleBuilder accepted = WasmModuleBuilder.create();
        final MemoryHandle memory = accepted.memory(
                "m64", new MemoryType(Limits.of(AddressType.I64, 1)));
        accepted.activeData(memory, offset -> offset.i64Const(0), new byte[0]);
        final WasmBinary binary = accepted.build();

        assertThat(ChicoryOracle.validationError(binary.bytes())).isNull();
    }

    @Test
    @DisplayName("function imports precede definitions in layouts and exports")
    void assignsFunctionIndicesAfterImports() {
        final WasmModuleBuilder module = WasmModuleBuilder.create();
        module.importFunction("env", "log", EMPTY_FUNCTION);
        final FuncHandle run = module.function("run", EMPTY_FUNCTION, code -> {
        });
        module.exportFunction("run", run);

        final WasmBinary binary = module.build();
        final byte[] bytes = binary.bytes();

        assertAll(
                () -> assertThat(ChicoryOracle.validationError(bytes)).isNull(),
                () -> assertThat(binary.functions()).singleElement()
                        .extracting(FunctionLayout::functionIndex).isEqualTo(1),
                () -> assertThat(HexFormat.of().formatHex(bytes)).contains("0001"));
    }

    @Test
    @DisplayName("foreign handles are rejected at every public handle-bearing operation")
    void rejectsForeignHandles() {
        final WasmModuleBuilder owner = WasmModuleBuilder.create();
        final FuncHandle function = owner.function("f", EMPTY_FUNCTION, code -> {
        });
        final TableHandle table = owner.table("t", FUNC_TABLE);
        final MemoryHandle memory = owner.memory("m", ONE_PAGE_MEMORY);
        final GlobalHandle global = owner.global("g", CONST_I32, init -> init.i32Const(0));
        final TagHandle tag = owner.tag("tag", EMPTY_FUNCTION);
        final TypeHandle type = owner.functionType(EMPTY_FUNCTION);

        assertForeign(() -> WasmModuleBuilder.create().exportFunction("x", function), "function $f");
        assertForeign(() -> WasmModuleBuilder.create().exportTable("x", table), "table $t");
        assertForeign(() -> WasmModuleBuilder.create().exportMemory("x", memory), "memory $m");
        assertForeign(() -> WasmModuleBuilder.create().exportGlobal("x", global), "global $g");
        assertForeign(() -> WasmModuleBuilder.create().exportTag("x", tag), "tag $tag");
        assertForeign(() -> WasmModuleBuilder.create().start(function), "function $f");
        assertForeign(
                () -> WasmModuleBuilder.create().activeData(memory, offset -> offset.i32Const(0), new byte[0]),
                "memory $m");
        assertForeign(
                () -> WasmModuleBuilder.create().activeElements(
                        table, offset -> offset.i32Const(0), List.of(function)),
                "table $t");
        assertForeign(() -> WasmModuleBuilder.create().declarativeElements(List.of(function)), "function $f");
        assertForeign(
                () -> WasmModuleBuilder.create().global("x", CONST_I32, init -> init.globalGet(global)),
                "global $g");
        assertForeign(
                () -> WasmModuleBuilder.create().global(
                        "x", new GlobalType(RefType.FUNCREF, Mutability.CONST), init -> init.refFunc(function)),
                "function $f");
        assertForeign(
                () -> WasmModuleBuilder.create().functionType(FuncType.of(
                        List.of(new RefType(true, new HeapType.Indexed(type))), List.of())),
                "type");
    }

    @Test
    @DisplayName("JavaScript local and parameter limits become ordered AN0760 warnings")
    void reportsWebLimitsAsWarnings() {
        final WasmModuleBuilder module = WasmModuleBuilder.create();
        final FuncType manyParams = FuncType.of(
                Collections.nCopies(1_001, NumType.I32), List.of());
        module.importFunction("env", "many", manyParams);
        module.function("locals", EMPTY_FUNCTION, code -> {
            for (int index = 0; index < 50_001; index++) {
                code.newLocal(NumType.I32, null);
            }
        });

        final WasmBinary binary = module.build();
        final List<Diagnostic> warnings = binary.warnings();

        assertAll(
                () -> assertThat(warnings).hasSize(2),
                () -> assertThat(warnings).allSatisfy(diagnostic -> {
                    assertThat(diagnostic.code()).isEqualTo(WasmCodes.WEB_LIMIT_EXCEEDED);
                    assertThat(diagnostic.severity()).isEqualTo(Severity.WARNING);
                }),
                () -> assertThat(warnings.get(0).message().toPlainString()).isEqualTo(
                        "module exceeds the web engine limit for number of function parameters: 1001 > 1000"),
                () -> assertThat(warnings.get(0).notes().getFirst().message().toPlainString())
                        .isEqualTo("in function type 0"),
                () -> assertThat(warnings.get(1).message().toPlainString()).isEqualTo(
                        "module exceeds the web engine limit for number of function locals: 50001 > 50000"),
                () -> assertThat(warnings.get(1).notes().getFirst().message().toPlainString())
                        .isEqualTo("in function 1 $locals"));
    }

    @Test
    @DisplayName("limitsAsErrors promotes web-limit diagnostics and spends the builder")
    void promotesWebLimitsToErrors() {
        final WasmModuleBuilder module = WasmModuleBuilder.create().limitsAsErrors(true);
        module.memory("m64", new MemoryType(Limits.of(AddressType.I64, 137_438_953_472L)));

        final WasmBuildException failure = org.assertj.core.api.Assertions.catchThrowableOfType(
                WasmBuildException.class, module::build);

        assertAll(
                () -> assertThat(failure).isNotNull(),
                () -> assertThat(failure.diagnostics()).singleElement().satisfies(diagnostic -> {
                    assertThat(diagnostic.code()).isEqualTo(WasmCodes.WEB_LIMIT_EXCEEDED_ERROR);
                    assertThat(diagnostic.severity()).isEqualTo(Severity.ERROR);
                    assertThat(diagnostic.message().toPlainString()).isEqualTo(
                            "module exceeds the web engine limit for memory pages: 137438953472 > 137438953471");
                    assertThat(diagnostic.notes().getFirst().message().toPlainString())
                            .isEqualTo("in memory 0 minimum");
                }),
                () -> assertThatThrownBy(module::build)
                        .isInstanceOf(IllegalStateException.class)
                        .hasMessage("the module was already built"));
    }

    @Test
    @DisplayName("lists reject null elements before any module state is registered")
    void rejectsNullListElements() {
        final WasmModuleBuilder module = WasmModuleBuilder.create();
        final TableHandle table = module.table("t", FUNC_TABLE);
        final List<FuncHandle> nullFunctions = Collections.singletonList(null);
        final List<Consumer<ConstExprBuilder>> nullItems = Collections.singletonList(null);

        assertAll(
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> module.activeElements(
                                table, offset -> offset.i32Const(0), nullFunctions)),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> module.passiveElements(RefType.FUNCREF, nullItems)),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> module.declarativeElements(nullFunctions)));
    }

    /**
     * Asserts that an operation rejects an otherwise valid handle from another builder.
     *
     * @param operation operation using the foreign handle
     * @param subject expected leading subject in the ownership failure
     */
    private static void assertForeign(
            @org.jetbrains.annotations.NotNull final org.assertj.core.api.ThrowableAssert.ThrowingCallable operation,
            @org.jetbrains.annotations.NotNull final String subject) {
        assertThatThrownBy(operation)
                .isInstanceOf(WasmBuildException.class)
                .hasMessageContaining(subject)
                .hasMessageContaining("belongs to another WasmModuleBuilder");
    }
}
