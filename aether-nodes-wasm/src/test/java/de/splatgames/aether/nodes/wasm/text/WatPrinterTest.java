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

package de.splatgames.aether.nodes.wasm.text;

import de.splatgames.aether.nodes.wasm.ChicoryOracle;
import de.splatgames.aether.nodes.wasm.handle.DataHandle;
import de.splatgames.aether.nodes.wasm.binary.DebugOptions;
import de.splatgames.aether.nodes.wasm.handle.ElemHandle;
import de.splatgames.aether.nodes.wasm.handle.FuncHandle;
import de.splatgames.aether.nodes.wasm.handle.GlobalHandle;
import de.splatgames.aether.nodes.wasm.handle.MemoryHandle;
import de.splatgames.aether.nodes.wasm.handle.TableHandle;
import de.splatgames.aether.nodes.wasm.handle.TagHandle;
import de.splatgames.aether.nodes.wasm.handle.TypeHandle;
import de.splatgames.aether.nodes.wasm.binary.WasmBinary;
import de.splatgames.aether.nodes.wasm.feature.WasmFeatures;
import de.splatgames.aether.nodes.wasm.WasmModuleBuilder;
import de.splatgames.aether.nodes.wasm.code.BlockType;
import de.splatgames.aether.nodes.wasm.code.Local;
import de.splatgames.aether.nodes.wasm.code.MemArg;
import de.splatgames.aether.nodes.wasm.code.MemoryOp;
import de.splatgames.aether.nodes.wasm.decode.DecodeLimits;
import de.splatgames.aether.nodes.wasm.decode.module.DecodedModule;
import de.splatgames.aether.nodes.wasm.debug.IndirectNameMap;
import de.splatgames.aether.nodes.wasm.debug.NameMap;
import de.splatgames.aether.nodes.wasm.debug.NameSection;
import de.splatgames.aether.nodes.wasm.decode.WasmReader;
import de.splatgames.aether.nodes.wasm.internal.NameSectionWriter;
import de.splatgames.aether.nodes.wasm.testing.UncheckedModuleWriter;
import de.splatgames.aether.nodes.wasm.type.AbsHeapType;
import de.splatgames.aether.nodes.wasm.type.AddressType;
import de.splatgames.aether.nodes.wasm.type.FieldType;
import de.splatgames.aether.nodes.wasm.type.FuncType;
import de.splatgames.aether.nodes.wasm.type.GlobalType;
import de.splatgames.aether.nodes.wasm.type.HeapType;
import de.splatgames.aether.nodes.wasm.type.Limits;
import de.splatgames.aether.nodes.wasm.type.MemoryType;
import de.splatgames.aether.nodes.wasm.type.Mutability;
import de.splatgames.aether.nodes.wasm.type.NumType;
import de.splatgames.aether.nodes.wasm.type.RefType;
import de.splatgames.aether.nodes.wasm.type.StorageType;
import de.splatgames.aether.nodes.wasm.type.StructType;
import de.splatgames.aether.nodes.wasm.type.TableType;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.List;
import java.util.concurrent.atomic.AtomicReferenceArray;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIOException;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies deterministic WAT rendering, bounds and independent text round trips.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class WatPrinterTest {

    @Test
    @DisplayName("prints the exported answer module literally and round trips its bytes")
    void printsAnswerModule() {
        final WasmModuleBuilder builder = WasmModuleBuilder.create();
        final GlobalHandle answer = builder.global(
                "answer", new GlobalType(NumType.I32, Mutability.CONST), init -> init.i32Const(42));
        builder.exportGlobal("answer", answer);
        final WasmBinary binary = builder.build();
        final DecodedModule module = decode(binary.bytes());
        final String text = WatPrinter.toString(module, WatOptions.defaults());
        final StringBuilder streamed = new StringBuilder();

        try {
            WatPrinter.print(module, WatOptions.defaults(), streamed);
        } catch (final IOException impossible) {
            throw new AssertionError(impossible);
        }

        assertAll(
                () -> assertThat(text).isEqualTo("""
                        (module
                          (global (;0;) i32 i32.const 42)
                          (export "answer" (global 0))
                        )
                        """),
                () -> assertThat(streamed.toString()).isEqualTo(text),
                () -> assertThat(ChicoryOracle.wat(text)).containsExactly(binary.bytes()));
    }

    @Test
    @DisplayName("prints the independent 161-byte probe module with identifiers")
    void printsProbeModuleWithNames() {
        final WasmBinary binary = probeBuilder()
                .debug(DebugOptions.none()
                        .withNames(true)
                        .withExtendedNames(true)
                        .withModuleName("m"))
                .build();
        final String text = WatPrinter.toString(decode(binary.bytes()), WatOptions.defaults());

        assertAll(
                () -> assertThat(text).isEqualTo("""
                        (module $m
                          (type (;0;) (func (param i32)))
                          (type (;1;) (func (param i32) (result i32)))
                          (import "env" "log" (func $env.log (;0;) (type 0)))
                          (import "env" "g" (global $env.g (;0;) i32))
                          (func $main (;1;) (type 1) (param i32) (result i32)
                            (local $x i64)
                            (local i32)
                            (local $y i32)
                            local.get 0
                          )
                          (table $tab (;0;) 1 funcref)
                          (memory $mem (;0;) 1)
                          (tag $ex (;0;) (type 0))
                          (global $glob (;1;) i32 i32.const 0)
                        )
                        """),
                () -> assertThat(ChicoryOracle.wat(text)).containsExactly(binary.bytes()));
    }

    @Test
    @DisplayName("GC, exception, SIMD and custom-placement seeds match reviewed snapshots")
    void matchesProposalSnapshots() throws IOException {
        for (final String name : List.of("gc-types", "exceptions", "simd", "custom-placements")) {
            final String actual = WatPrinter.toString(
                    decode(resource("/de/splatgames/aether/nodes/wasm/decode/"
                            + "WasmReaderFuzzTestInputs/readNeverThrows/" + name)),
                    WatOptions.defaults().withNames(false));
            final String expected = new String(
                    resource("/de/splatgames/aether/nodes/wasm/text/" + name + ".wat"),
                    StandardCharsets.UTF_8);
            assertThat(actual).as(name).isEqualTo(expected);
        }
    }

    @Test
    @DisplayName("all builder instruction families survive an exact text round trip")
    void roundTripsBuilderInstructionFamilies() {
        final WasmBinary binary = instructionFamilyBuilder().build();
        final String text = WatPrinter.toString(
                decode(binary.bytes()), WatOptions.defaults().withNames(false));

        assertThat(ChicoryOracle.wat(text)).containsExactly(binary.bytes());
    }

    @Test
    @DisplayName("offset comments use lower-case module-absolute instruction offsets")
    void printsInstructionOffsets() {
        final WasmModuleBuilder builder = WasmModuleBuilder.create();
        builder.function("f", FuncType.empty(), code -> code.i32Const(1).drop());
        final String text = WatPrinter.toString(
                decode(builder.build().bytes()), WatOptions.defaults().withOffsets(true));

        assertThat(text).isEqualTo("""
                (module
                  (type (;0;) (func))
                  (func (;0;) (type 0)
                    i32.const 1 ;; @0x17
                    drop ;; @0x19
                  )
                )
                """);
    }

    @Test
    @DisplayName("duplicate and empty names keep only the first usable identifier")
    void resolvesIdentifierCollisions() {
        final WasmModuleBuilder builder = WasmModuleBuilder.create();
        builder.function("f", FuncType.empty(), code -> {
        });
        final FuncHandle second = builder.function("f", FuncType.empty(), code -> {
        });
        builder.function("", FuncType.empty(), code -> code.call(second));
        builder.debug(DebugOptions.none().withNames(true));
        final String text = WatPrinter.toString(decode(builder.build().bytes()), WatOptions.defaults());

        assertAll(
                () -> assertThat(text).contains("(func $f (;0;)", "(func (;1;)", "(func (;2;)"),
                () -> assertThat(text).contains("call 1"),
                () -> assertThat(text).doesNotContain("(func $f (;1;)", "(func $ (;2;)"));
    }

    @Test
    @DisplayName("quoted identifiers represent names containing spaces")
    void quotesIdentifiers() {
        final WasmModuleBuilder builder = WasmModuleBuilder.create();
        builder.function("a b", FuncType.empty(), code -> {
        });
        builder.debug(DebugOptions.none().withNames(true).withModuleName("my mod"));

        assertThat(WatPrinter.toString(decode(builder.build().bytes()), WatOptions.defaults()))
                .startsWith("(module $\"my mod\"\n")
                .contains("(func $\"a b\" (;0;)");
    }

    @Test
    @DisplayName("prints an empty module name without an empty identifier")
    void printsEmptyModuleNameWithoutIdentifier() {
        final byte[] emptyModuleName = {0, 1, 0};
        final DecodedModule module = decode(UncheckedModuleWriter.create()
                .section(0, UncheckedModuleWriter.fragment().name("name").raw(emptyModuleName).toBytes())
                .toBytes());

        assertAll(
                () -> assertThat(module.names().moduleName()).isEmpty(),
                () -> assertThat(WatPrinter.toString(module, WatOptions.defaults())).isEqualTo("(module\n)\n"));
    }

    @Test
    @DisplayName("name sections become identifiers when enabled and raw customs when disabled")
    void controlsRawNameSection() {
        final WasmModuleBuilder builder = WasmModuleBuilder.create();
        builder.function("f", FuncType.empty(), code -> {
        });
        builder.debug(DebugOptions.none().withNames(true));
        final DecodedModule module = decode(builder.build().bytes());
        final String withNames = WatPrinter.toString(module, WatOptions.defaults());
        final String rawNames = WatPrinter.toString(module, WatOptions.defaults().withNames(false));

        assertAll(
                () -> assertThat(withNames).doesNotContain("@custom \"name\""),
                () -> assertThat(rawNames).contains("(@custom \"name\" (after code)"));
    }

    @Test
    @DisplayName("a custom section after data count uses the before-code annotation")
    void printsDataCountPlacement() {
        final byte[] type = UncheckedModuleWriter.fragment().u32(1).u8(0x60).u32(0).u32(0).toBytes();
        final byte[] function = UncheckedModuleWriter.fragment().u32(1).u32(0).toBytes();
        final byte[] dataCount = UncheckedModuleWriter.fragment().u32(0).toBytes();
        final byte[] custom = UncheckedModuleWriter.fragment().name("c").u8('a').toBytes();
        final byte[] code = UncheckedModuleWriter.fragment().u32(1).u32(2).u32(0).u8(0x0B).toBytes();
        final byte[] bytes = UncheckedModuleWriter.create()
                .section(1, type)
                .section(3, function)
                .section(12, dataCount)
                .section(0, custom)
                .section(10, code)
                .toBytes();

        assertThat(WatPrinter.toString(decode(bytes), WatOptions.defaults().withNames(false)))
                .contains("(@custom \"c\" (before code) \"a\")");
    }

    @Test
    @DisplayName("data strings split after 4096 bytes and retain an explicit empty string")
    void chunksDataStrings() {
        final byte[] data = new byte[5_000];
        final WasmModuleBuilder builder = WasmModuleBuilder.create();
        builder.passiveData(data);
        builder.passiveData(new byte[0]);
        final WasmBinary binary = builder.build();
        final String text = WatPrinter.toString(decode(binary.bytes()), WatOptions.defaults());

        assertAll(
                () -> assertThat(text).contains("(data (;0;)", "\" \"", "(data (;1;) \"\")"),
                () -> assertThat(ChicoryOracle.wat(text)).containsExactly(binary.bytes()));
    }

    @Test
    @DisplayName("prints at most fifty thousand locals from a four-billion-local declaration")
    void boundsPrintedLocals() {
        final byte[] module = moduleWithBody(new byte[]{
                1, (byte) 0xFF, (byte) 0xFF, (byte) 0xFF, (byte) 0xFF, 0x0F, 0x7F, 0x0B});
        final DecodeLimits limits = DecodeLimits.defaults().withMaxFunctionLocals(0xFFFF_FFFFL);
        final DecodedModule decoded = WasmReader.read(
                module, WasmFeatures.wasm3(), limits, de.splatgames.aether.nodes.control.Cancellation.NONE)
                .moduleOrThrow();
        final String text = WatPrinter.toString(decoded, WatOptions.defaults());

        assertAll(
                () -> assertThat(text).contains(";; 4294917295 more locals not shown"),
                () -> assertThat(text.length()).isLessThan(300_000));
    }

    @Test
    @DisplayName("caps indentation for sixty-five thousand nested blocks")
    void capsDeepIndentation() {
        final int depth = 65_536;
        final byte[] body = new byte[depth * 3 + 2];
        body[0] = 0;
        int offset = 1;
        for (int index = 0; index < depth; index++) {
            body[offset++] = 0x02;
            body[offset++] = 0x40;
        }
        for (int index = 0; index <= depth; index++) {
            body[offset++] = 0x0B;
        }
        final DecodeLimits limits = DecodeLimits.defaults().withMaxControlDepth(100_000);
        final DecodedModule decoded = WasmReader.read(
                moduleWithBody(body),
                WasmFeatures.wasm3(),
                limits,
                de.splatgames.aether.nodes.control.Cancellation.NONE).moduleOrThrow();
        final String text = WatPrinter.toString(decoded, WatOptions.defaults());
        final int longest = text.lines().mapToInt(String::length).max().orElseThrow();

        assertAll(
                () -> assertThat(longest).isLessThanOrEqualTo(140),
                () -> assertThat(text).endsWith(")\n"));
    }

    @Test
    @DisplayName("invalid semantic indices and typed select operands remain printable")
    void printsInvalidSemanticOperandsNumerically() {
        final byte[] body = {
                0,
                0x10, 0x63,
                0x1C, 0x02, 0x7F, 0x7E,
                0x0B};
        final String text = WatPrinter.toString(decode(moduleWithBody(body)), WatOptions.defaults());

        assertAll(
                () -> assertThat(text).contains("call 99"),
                () -> assertThat(text).contains("select (result i32) (result i64)"));
    }

    @Test
    @DisplayName("prints signed integer minima and exact floating-point spellings")
    void printsNumericConstants() {
        final byte[] body = HexFormat.of().parseHex(
                "00418080808078428080808080808080807f430000c07f430100807f43000000800b");
        final String text = WatPrinter.toString(decode(moduleWithBody(body)), WatOptions.defaults());

        assertAll(
                () -> assertThat(text).contains("i32.const -2147483648"),
                () -> assertThat(text).contains("i64.const -9223372036854775808"),
                () -> assertThat(text).contains("f32.const nan"),
                () -> assertThat(text).contains("f32.const nan:0x1"),
                () -> assertThat(text).contains("f32.const -0x0.0p0"));
    }

    @Test
    @DisplayName("prints extreme memory operands literally")
    void printsExtremeMemoryOperands() {
        final byte[] type = UncheckedModuleWriter.fragment().u32(1).u8(0x60).u32(0).u32(0).toBytes();
        final byte[] function = UncheckedModuleWriter.fragment().u32(1).u32(0).toBytes();
        final byte[] memory = UncheckedModuleWriter.fragment().u32(1).u8(0).u32(1).toBytes();
        final byte[] body = UncheckedModuleWriter.fragment()
                .u32(0).u8(0x41).u8(0).u8(0x28).u32(63)
                .raw(HexFormat.of().parseHex("ffffffffffffffffff01")).u8(0x1A).u8(0x0B).toBytes();
        final byte[] code = UncheckedModuleWriter.fragment().u32(1).u32(body.length).raw(body).toBytes();
        final String text = WatPrinter.toString(decode(UncheckedModuleWriter.create()
                .section(1, type)
                .section(3, function)
                .section(5, memory)
                .section(10, code)
                .toBytes()), WatOptions.defaults());

        assertThat(text).contains("i32.load offset=18446744073709551615 align=9223372036854775808");
    }

    @Test
    @DisplayName("ignores out-of-range name entries and prints malformed name sections raw")
    void handlesOutOfRangeAndMalformedNameSections() {
        final byte[] validName = {1, 4, 1, 7, 1, 'f'};
        final byte[] malformedName = {0, 1, 1};
        final String outOfRange = WatPrinter.toString(decode(UncheckedModuleWriter.create()
                .section(0, UncheckedModuleWriter.fragment().name("name").raw(validName).toBytes())
                .toBytes()), WatOptions.defaults());
        final String malformed = WatPrinter.toString(decode(UncheckedModuleWriter.create()
                .section(0, UncheckedModuleWriter.fragment().name("name").raw(malformedName).toBytes())
                .toBytes()), WatOptions.defaults());

        assertAll(
                () -> assertThat(outOfRange).isEqualTo("(module\n)\n"),
                () -> assertThat(malformed).contains("(@custom \"name\" (before first) \"\\00\\01\\01\")"));
    }

    @Test
    @DisplayName("prints structural function types and recursion-group forms literally")
    void printsTypeAndRecursionGroupEdgeForms() {
        final byte[] structType = UncheckedModuleWriter.fragment().u32(1).u8(0x5F).u8(0).toBytes();
        final byte[] function = UncheckedModuleWriter.fragment().u32(1).u32(0).toBytes();
        final byte[] code = UncheckedModuleWriter.fragment().u32(1).u32(2).u8(0).u8(0x0B).toBytes();
        final String structural = WatPrinter.toString(decode(UncheckedModuleWriter.create()
                .section(1, structType)
                .section(3, function)
                .section(10, code)
                .toBytes()), WatOptions.defaults());
        final String singleton = WatPrinter.toString(decode(UncheckedModuleWriter.create()
                .section(1, new byte[]{1, 0x4E, 1, 0x60, 0, 0})
                .toBytes()), WatOptions.defaults());
        final String empty = WatPrinter.toString(decode(UncheckedModuleWriter.create()
                .section(1, new byte[]{1, 0x4E, 0})
                .toBytes()), WatOptions.defaults());

        assertAll(
                () -> assertThat(structural).contains("(func (;0;) (type 0)\n"),
                () -> assertThat(singleton).isEqualTo("(module\n  (type (;0;) (func))\n)\n"),
                () -> assertThat(empty).isEqualTo("(module\n  (rec)\n)\n"));
    }

    @Test
    @DisplayName("prints table, memory and indirect-call operands in text order")
    void printsMultiIndexOperandsInTextOrder() {
        final WasmModuleBuilder builder = WasmModuleBuilder.create();
        final TypeHandle type = builder.functionType(FuncType.empty());
        builder.memory("first", new MemoryType(Limits.of(1)));
        final MemoryHandle secondMemory = builder.memory("second", new MemoryType(Limits.of(1)));
        builder.table("first", new TableType(RefType.FUNCREF, Limits.of(1)));
        final TableHandle secondTable = builder.table("second", new TableType(RefType.FUNCREF, Limits.of(1)));
        final DataHandle data = builder.passiveData(new byte[]{1});
        final FuncHandle target = builder.function("target", FuncType.empty(), code -> {
        });
        final ElemHandle elements = builder.passiveElements(
                RefType.FUNCREF, List.of(expression -> expression.refFunc(target)));
        builder.function("operands", FuncType.empty(), code -> code
                .i32Const(0).i32Const(0).i32Const(1).memoryInit(secondMemory, data)
                .i32Const(0).i32Const(0).i32Const(1).tableInit(secondTable, elements)
                .i32Const(0).callIndirect(secondTable, type));

        final String text = WatPrinter.toString(decode(builder.build().bytes()), WatOptions.defaults());
        assertThat(text).contains("memory.init 1 0", "table.init 1 0", "call_indirect 1 (type 0)");
    }

    @Test
    @DisplayName("uses names for definitions and references in every supported index space")
    void printsNamedReferencesInEveryIndexSpace() {
        final WasmModuleBuilder builder = WasmModuleBuilder.create();
        final FuncType signature = FuncType.empty();
        final TypeHandle type = builder.functionType(signature);
        final FuncHandle imported = builder.importFunction("env", "imp", signature);
        builder.memory("first", new MemoryType(Limits.of(1)));
        final MemoryHandle memory = builder.memory("memory", new MemoryType(Limits.of(1)));
        builder.table("first", new TableType(RefType.FUNCREF, Limits.of(1)));
        final TableHandle table = builder.table("table", new TableType(RefType.FUNCREF, Limits.of(1)));
        final GlobalHandle global = builder.global(
                "global", new GlobalType(NumType.I32, Mutability.VAR), init -> init.i32Const(0));
        final TagHandle tag = builder.tag("tag", signature);
        final DataHandle data = builder.passiveData(new byte[]{1});
        final ElemHandle elements = builder.passiveElements(
                RefType.FUNCREF, List.of(expression -> expression.refFunc(imported)));
        builder.function("caller", signature, code -> {
            final Local local = code.newLocal(NumType.I32, null);
            code.i32Const(0).localSet(local).localGet(local).drop();
            code.i32Const(0).globalSet(global);
            code.i32Const(0).i32Const(0).i32Const(1).memoryInit(memory, data).dataDrop(data);
            code.i32Const(0).i32Const(0).i32Const(1).tableInit(table, elements).elemDrop(elements);
            code.i32Const(0).callIndirect(table, type).call(imported).throwTag(tag);
        });
        final byte[] bytes = withNames(builder.build().bytes(), NameSection.builder()
                .functionNames(NameMap.builder().add(0, "imp").add(1, "caller").build())
                .localNames(IndirectNameMap.builder()
                        .add(1, NameMap.builder().add(0, "local").build())
                        .build())
                .typeNames(NameMap.builder().add(0, "sig").build())
                .tableNames(NameMap.builder().add(1, "table").build())
                .memoryNames(NameMap.builder().add(1, "memory").build())
                .globalNames(NameMap.builder().add(0, "global").build())
                .elementNames(NameMap.builder().add(0, "element").build())
                .dataNames(NameMap.builder().add(0, "data").build())
                .tagNames(NameMap.builder().add(0, "tag").build())
                .build());
        final String text = WatPrinter.toString(decode(bytes), WatOptions.defaults());

        assertAll(
                () -> assertThat(text).contains(
                        "(type $sig", "(func $caller", "(local $local i32)", "call $imp",
                        "global.set $global", "memory.init $memory $data", "data.drop $data",
                        "table.init $table $element", "elem.drop $element",
                        "call_indirect $table (type $sig)", "throw $tag", "(elem $element", "(data $data"),
                () -> assertThat(ChicoryOracle.wat(text)).isNotEmpty());
    }

    @Test
    @DisplayName("streams a try-table's catch clauses without one field-sized append")
    void streamsTryTableCatchClauses() throws IOException {
        final UncheckedModuleWriter body = UncheckedModuleWriter.fragment().u32(0).u8(0x1F).u8(0x40).u32(32);
        for (int index = 0; index < 32; index++) {
            body.u8(2).u8(0);
        }
        final MaximumAppendable output = new MaximumAppendable(64);
        final DecodedModule module = decode(moduleWithBody(body.u8(1).u8(0x0B).u8(0x0B).toBytes()));

        WatPrinter.print(module, WatOptions.defaults(), output);

        assertThat(output.text()).contains("try_table (catch_all 0) (catch_all 0)");
    }

    @Test
    @DisplayName("eight concurrent calls render one immutable module identically")
    void printsConcurrently() throws InterruptedException {
        final DecodedModule module = decode(probeBuilder()
                .debug(DebugOptions.none().withNames(true).withModuleName("concurrent"))
                .build().bytes());
        final String expected = WatPrinter.toString(module, WatOptions.defaults());
        final AtomicReferenceArray<String> results = new AtomicReferenceArray<>(8);
        final AtomicReferenceArray<Throwable> failures = new AtomicReferenceArray<>(8);
        final List<Thread> threads = new ArrayList<>();
        for (int index = 0; index < 8; index++) {
            final int position = index;
            final Thread thread = new Thread(() -> {
                try {
                    results.set(position, WatPrinter.toString(module, WatOptions.defaults()));
                } catch (final Throwable throwable) {
                    failures.set(position, throwable);
                }
            }, "wat-printer-" + index);
            threads.add(thread);
            thread.start();
        }
        for (final Thread thread : threads) {
            thread.join(60_000);
            assertThat(thread.isAlive()).as(thread.getName()).isFalse();
        }
        for (int index = 0; index < 8; index++) {
            final int position = index;
            assertAll(
                    () -> assertThat(failures.get(position)).as("worker %s", position).isNull(),
                    () -> assertThat(results.get(position)).as("worker %s", position).isEqualTo(expected));
        }
    }

    @Test
    @DisplayName("rejects null arguments and passes through append failures")
    @SuppressWarnings("NullAway")
    void rejectsNullsAndPropagatesIo() {
        final DecodedModule module = decode(UncheckedModuleWriter.create().toBytes());
        final WatOptions options = WatOptions.defaults();
        final IOException failure = new IOException("stop");
        final ThirdAppendFails out = new ThirdAppendFails(failure);

        assertAll(
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> WatPrinter.toString(null, options)).withMessage("module"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> WatPrinter.toString(module, null)).withMessage("options"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> WatPrinter.print(module, options, null)).withMessage("out"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> WatPrinter.print(module, options, new StringBuilder(), null))
                        .withMessage("cancellation"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> WatPrinter.toString(module, options, null))
                        .withMessage("cancellation"),
                () -> assertThatIOException()
                        .isThrownBy(() -> WatPrinter.print(module, options, out))
                        .isSameAs(failure),
                () -> assertThat(out.appended()).isNotEmpty());
    }

    /**
     * Builds one valid module spanning every builder instruction family.
     *
     * @return unfinished module builder without generated custom sections
     */
    @NotNull
    private static WasmModuleBuilder instructionFamilyBuilder() {
        final WasmModuleBuilder module = WasmModuleBuilder.create();
        final FuncType emptyType = FuncType.empty();
        final TypeHandle emptyTypeHandle = module.functionType(emptyType);
        final MemoryHandle narrowMemory = module.memory("narrow", new MemoryType(Limits.of(1)));
        final MemoryHandle wideMemory = module.memory(
                "wide", new MemoryType(Limits.of(AddressType.I64, 1)));
        final TableHandle table = module.table("table", new TableType(RefType.FUNCREF, Limits.of(1)));
        final GlobalHandle counter = module.global(
                "counter", new GlobalType(NumType.I32, Mutability.VAR), init -> init.i32Const(0));
        final TagHandle failure = module.tag("failure", emptyType);
        final DataHandle data = module.passiveData(new byte[]{1});
        final List<TypeHandle> gcTypes = module.recGroup(group -> {
            final TypeHandle structure = group.reserve("structure");
            final TypeHandle companion = group.reserve("companion");
            group.define(structure, true, List.of(), new StructType(List.of()));
            group.define(companion, true, List.of(), new StructType(List.of(
                    new FieldType(new StorageType.Value(NumType.I32), Mutability.CONST))));
        });
        final TypeHandle structure = gcTypes.getFirst();
        final FuncHandle target = module.function("target", emptyType, code -> {
        });
        final ElemHandle elements = module.passiveElements(
                RefType.FUNCREF, List.of(expression -> expression.refFunc(target)));

        module.function("families", emptyType, code -> {
            final Local local = code.newLocal(NumType.I32, "local");
            code.i32Const(1).localSet(local).localGet(local).drop();
            code.globalGet(counter).drop().i32Const(2).globalSet(counter);
            code.block(BlockType.empty(), block -> block.nop());
            code.i32Const(1).ifThenElse(
                    BlockType.empty(), thenCode -> thenCode.nop(), elseCode -> elseCode.nop());
            code.call(target).i32Const(0).callIndirect(table, emptyTypeHandle);
            code.refFunc(target).callRef(emptyTypeHandle);
            code.i32Const(3).i32Const(4).i32Add().drop();
            code.i64Const(0).memory(MemoryOp.I32_LOAD, wideMemory, new MemArg(2, 4_294_967_296L)).drop();
            code.i64Const(0).i32Const(0).i32Const(1).memoryCopy(wideMemory, narrowMemory);
            code.i32Const(0).i32Const(0).i32Const(1).memoryInit(narrowMemory, data).dataDrop(data);
            code.tableSize(table).drop();
            code.i32Const(0).i32Const(0).i32Const(1).tableInit(table, elements).elemDrop(elements);
            code.v128Const(0, 0).drop();
            code.refNull(AbsHeapType.FUNC).refIsNull().drop();
            code.refFunc(target).drop();
            code.structNewDefault(structure).drop();
            final RefType nullableStructure = new RefType(true, new HeapType.Indexed(structure));
            code.refNull(AbsHeapType.ANY).refTest(nullableStructure).drop();
            code.refNull(AbsHeapType.ANY).refCast(nullableStructure).drop();
        });
        module.function("throws", emptyType, code -> code.throwTag(failure));
        module.function("tail", emptyType, code -> code.returnCall(target));
        return module;
    }

    /**
     * Builds the independently probed import, declaration and local shape.
     *
     * @return unfinished module builder
     */
    @NotNull
    private static WasmModuleBuilder probeBuilder() {
        final WasmModuleBuilder module = WasmModuleBuilder.create();
        final FuncType logType = FuncType.of(List.of(NumType.I32), List.of());
        final FuncType mainType = FuncType.of(List.of(NumType.I32), List.of(NumType.I32));
        module.importFunction("env", "log", logType);
        module.importGlobal("env", "g", new GlobalType(NumType.I32, Mutability.CONST));
        module.table("tab", new de.splatgames.aether.nodes.wasm.type.TableType(
                de.splatgames.aether.nodes.wasm.type.RefType.FUNCREF, Limits.of(1)));
        module.memory("mem", new MemoryType(Limits.of(1)));
        module.tag("ex", logType);
        module.global("glob", new GlobalType(NumType.I32, Mutability.CONST), init -> init.i32Const(0));
        module.function("main", mainType, code -> {
            code.newLocal(NumType.I64, "x");
            code.newLocal(NumType.I32, null);
            code.newLocal(NumType.I32, "y");
            code.localGet(code.param(0));
        });
        return module;
    }

    /**
     * Appends one name custom section to already complete module bytes.
     *
     * @param module complete module without a name section
     * @param names name model to encode
     * @return complete module with the supplied trailing name section
     */
    private static byte @NotNull [] withNames(@NotNull final byte @NotNull [] module,
            @NotNull final NameSection names) {
        final byte[] payload = UncheckedModuleWriter.fragment()
                .name("name")
                .raw(NameSectionWriter.payload(names))
                .toBytes();
        return UncheckedModuleWriter.fragment().raw(module).section(0, payload).toBytes();
    }

    /**
     * Frames one function body with the canonical empty function type.
     *
     * @param body complete body payload after its size, including locals and final end
     * @return complete module bytes
     */
    private static byte @NotNull [] moduleWithBody(@NotNull final byte[] body) {
        final byte[] type = UncheckedModuleWriter.fragment().u32(1).u8(0x60).u32(0).u32(0).toBytes();
        final byte[] function = UncheckedModuleWriter.fragment().u32(1).u32(0).toBytes();
        final byte[] code = UncheckedModuleWriter.fragment().u32(1).u32(body.length).raw(body).toBytes();
        return UncheckedModuleWriter.create()
                .section(1, type)
                .section(3, function)
                .section(10, code)
                .toBytes();
    }

    /**
     * Reads one binary or text classpath fixture.
     *
     * @param path absolute resource path
     * @return exact fixture bytes
     * @throws IOException if the resource is absent or unreadable
     */
    private static byte @NotNull [] resource(@NotNull final String path) throws IOException {
        try (final InputStream input = WatPrinterTest.class.getResourceAsStream(path)) {
            if (input == null) {
                throw new IOException("missing fixture " + path);
            }
            return input.readAllBytes();
        }
    }

    /**
     * Decodes one module under the complete feature set.
     *
     * @param bytes complete module bytes
     * @return successful decoded module
     */
    @NotNull
    private static DecodedModule decode(@NotNull final byte[] bytes) {
        return WasmReader.read(bytes, WasmFeatures.wasm3()).moduleOrThrow();
    }

    /**
     * Retains output while rejecting one append operation larger than the configured bounded unit.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class MaximumAppendable implements Appendable {

        /**
         * Largest accepted single append operation.
         */
        private final int maximumLength;

        /**
         * Retained streamed output.
         */
        @NotNull
        private final StringBuilder output = new StringBuilder();

        /**
         * Creates one destination with a per-append bound.
         *
         * @param maximumLength largest accepted sequence length
         */
        private MaximumAppendable(final int maximumLength) {
            this.maximumLength = maximumLength;
        }

        /**
         * Appends one bounded complete character sequence.
         *
         * @param csq sequence to append
         * @return this destination
         * @throws IOException if the supplied sequence exceeds the bound
         */
        @NotNull
        @Override
        public Appendable append(@Nullable final CharSequence csq) throws IOException {
            checkLength(csq == null ? 4 : csq.length());
            this.output.append(csq);
            return this;
        }

        /**
         * Appends one bounded character-sequence range.
         *
         * @param csq sequence containing the range
         * @param start first included character
         * @param end first excluded character
         * @return this destination
         * @throws IOException if the supplied range exceeds the bound
         */
        @NotNull
        @Override
        public Appendable append(@Nullable final CharSequence csq, final int start, final int end) throws IOException {
            checkLength(end - start);
            this.output.append(csq, start, end);
            return this;
        }

        /**
         * Appends one character.
         *
         * @param character character to append
         * @return this destination
         */
        @NotNull
        @Override
        public Appendable append(final char character) {
            this.output.append(character);
            return this;
        }

        /**
         * Returns all output accepted by this bounded destination.
         *
         * @return exact output text
         */
        @NotNull
        private String text() {
            return this.output.toString();
        }

        /**
         * Rejects a sequence that would represent a field-sized buffered append.
         *
         * @param length number of appended characters
         * @throws IOException if {@code length} exceeds the configured bound
         */
        private void checkLength(final int length) throws IOException {
            if (length > this.maximumLength) {
                throw new IOException("append exceeds " + this.maximumLength + " characters");
            }
        }
    }

    /**
     * Retains two append operations and throws one configured failure from the third.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class ThirdAppendFails implements Appendable {

        /**
         * Configured checked failure.
         */
        @NotNull
        private final IOException failure;

        /**
         * Retained output preceding the failure.
         */
        @NotNull
        private final StringBuilder appended = new StringBuilder();

        /**
         * Remaining successful append calls.
         */
        private int remaining = 2;

        /**
         * Creates one failing destination.
         *
         * @param failure checked failure to throw
         */
        private ThirdAppendFails(@NotNull final IOException failure) {
            this.failure = failure;
        }

        /**
         * Appends or throws on the third call.
         *
         * @param csq text to append
         * @return this destination
         * @throws IOException on the third append call
         */
        @NotNull
        @Override
        public Appendable append(@Nullable final CharSequence csq) throws IOException {
            check();
            this.appended.append(csq);
            return this;
        }

        /**
         * Appends a range or throws on the third call.
         *
         * @param csq text to append
         * @param start first character
         * @param end exclusive end
         * @return this destination
         * @throws IOException on the third append call
         */
        @NotNull
        @Override
        public Appendable append(@Nullable final CharSequence csq, final int start, final int end) throws IOException {
            check();
            this.appended.append(csq, start, end);
            return this;
        }

        /**
         * Appends one character or throws on the third call.
         *
         * @param character character to append
         * @return this destination
         * @throws IOException on the third append call
         */
        @NotNull
        @Override
        public Appendable append(final char character) throws IOException {
            check();
            this.appended.append(character);
            return this;
        }

        /**
         * Returns retained output before the failure.
         *
         * @return retained prefix
         */
        @NotNull
        private String appended() {
            return this.appended.toString();
        }

        /**
         * Charges one append call and throws at zero.
         *
         * @throws IOException when no successful call remains
         */
        private void check() throws IOException {
            if (this.remaining-- == 0) {
                throw this.failure;
            }
        }
    }
}
