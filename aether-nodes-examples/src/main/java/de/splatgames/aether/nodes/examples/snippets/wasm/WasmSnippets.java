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

package de.splatgames.aether.nodes.examples.snippets.wasm;

import de.splatgames.aether.nodes.diagnostic.Severity;
import de.splatgames.aether.nodes.emit.sourcemap.SourceMapV3Options;
import de.splatgames.aether.nodes.source.SourceMap;
import de.splatgames.aether.nodes.source.SourceUnit;
import de.splatgames.aether.nodes.source.Span;
import de.splatgames.aether.nodes.source.text.SourceText;
import de.splatgames.aether.nodes.wasm.binary.BuildId;
import de.splatgames.aether.nodes.wasm.binary.DebugOptions;
import de.splatgames.aether.nodes.wasm.DeferredFunction;
import de.splatgames.aether.nodes.wasm.handle.FuncHandle;
import de.splatgames.aether.nodes.wasm.binary.FunctionLayout;
import de.splatgames.aether.nodes.wasm.handle.GlobalHandle;
import de.splatgames.aether.nodes.wasm.handle.MemoryHandle;
import de.splatgames.aether.nodes.wasm.handle.TagHandle;
import de.splatgames.aether.nodes.wasm.handle.TypeHandle;
import de.splatgames.aether.nodes.wasm.binary.WasmBinary;
import de.splatgames.aether.nodes.wasm.feature.WasmFeature;
import de.splatgames.aether.nodes.wasm.WasmBuildException;
import de.splatgames.aether.nodes.wasm.feature.WasmFeatures;
import de.splatgames.aether.nodes.wasm.WasmModuleBuilder;
import de.splatgames.aether.nodes.wasm.code.BlockType;
import de.splatgames.aether.nodes.wasm.code.Catch;
import de.splatgames.aether.nodes.wasm.code.Local;
import de.splatgames.aether.nodes.wasm.code.MemArg;
import de.splatgames.aether.nodes.wasm.code.MemoryOp;
import de.splatgames.aether.nodes.wasm.code.NumericOp;
import de.splatgames.aether.nodes.wasm.debug.NameSection;
import de.splatgames.aether.nodes.wasm.debug.Producers;
import de.splatgames.aether.nodes.wasm.decode.module.DecodedModule;
import de.splatgames.aether.nodes.wasm.decode.DecodeResult;
import de.splatgames.aether.nodes.wasm.decode.WasmProblem;
import de.splatgames.aether.nodes.wasm.decode.WasmReader;
import de.splatgames.aether.nodes.wasm.testing.UncheckedModuleWriter;
import de.splatgames.aether.nodes.wasm.text.WatOptions;
import de.splatgames.aether.nodes.wasm.text.WatPrinter;
import de.splatgames.aether.nodes.wasm.type.AddressType;
import de.splatgames.aether.nodes.wasm.type.FieldType;
import de.splatgames.aether.nodes.wasm.type.FuncType;
import de.splatgames.aether.nodes.wasm.type.GlobalType;
import de.splatgames.aether.nodes.wasm.type.HeapType;
import de.splatgames.aether.nodes.wasm.type.Limits;
import de.splatgames.aether.nodes.wasm.type.MemoryType;
import de.splatgames.aether.nodes.wasm.type.Mutability;
import de.splatgames.aether.nodes.wasm.type.NumType;
import de.splatgames.aether.nodes.wasm.type.PackedType;
import de.splatgames.aether.nodes.wasm.type.RefType;
import de.splatgames.aether.nodes.wasm.type.StorageType;
import de.splatgames.aether.nodes.wasm.type.StructType;
import de.splatgames.aether.nodes.wasm.validate.WasmValidator;
import org.jetbrains.annotations.NotNull;

import java.util.HexFormat;
import java.util.List;
import java.util.Objects;

/**
 * Supplies complete WebAssembly examples included from public API JavaDoc.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class WasmSnippets {

    /**
     * Prevents construction of the snippet container.
     */
    private WasmSnippets() {
    }

    /**
     * Selects a standard profile and applies explicit immutable feature changes.
     *
     * @return membership results and the final feature count
     */
    @NotNull
    public static String wasmFeaturePresets() {
        // @formatter:off
        // @start region="wasmFeaturePresets"
        final WasmFeatures features = WasmFeatures.wasm2().with(WasmFeature.TAIL_CALL).without(WasmFeature.SIMD);
        return features.has(WasmFeature.TAIL_CALL) + " " + features.has(WasmFeature.SIMD)
                + " " + features.asSet().size();
        // @end
        // @formatter:on
    }

    /**
     * Constructs scalar and reference-bearing function signatures.
     *
     * @return the two WebAssembly text-format signatures
     */
    @NotNull
    public static String wasmFunctionType() {
        // @formatter:off
        // @start region="wasmFunctionType"
        final FuncType add = FuncType.of(List.of(NumType.I32, NumType.I32), List.of(NumType.I64));
        final FuncType callback = FuncType.of(List.of(RefType.FUNCREF), List.of());
        return add + " | " + callback;
        // @end
        // @formatter:on
    }

    /**
     * Decodes a built module and inspects its exported function.
     *
     * @return success, export name and defined-function count
     */
    @NotNull
    public static String wasmReader() {
        // @formatter:off
        // @start region="wasmReader"
        final WasmModuleBuilder builder = WasmModuleBuilder.create();
        final FuncHandle answer = builder.function(
                "answer", FuncType.of(List.of(), List.of(NumType.I32)), code -> code.i32Const(42));
        builder.exportFunction("answer", answer);
        final DecodeResult result = WasmReader.read(builder.build().bytes(), WasmFeatures.wasm3());
        final DecodedModule module = result.moduleOrThrow();
        return result.isSuccess() + " " + module.exports().getFirst().name() + " " + module.functions().size();
        // @end
        // @formatter:on
    }

    /**
     * Validates a decoded module and distinguishes errors from warnings.
     *
     * @return whether the result is empty and whether the module is valid
     */
    @NotNull
    public static String wasmValidator() {
        // @formatter:off
        // @start region="wasmValidator"
        final WasmModuleBuilder builder = WasmModuleBuilder.create();
        final FuncHandle answer = builder.function(
                "answer", FuncType.of(List.of(), List.of(NumType.I32)), code -> code.i32Const(42));
        builder.exportFunction("answer", answer);
        final DecodedModule module = WasmReader.read(builder.build().bytes(), WasmFeatures.wasm3()).moduleOrThrow();
        final List<WasmProblem> problems = WasmValidator.validate(module, WasmFeatures.wasm3());
        final boolean valid = problems.stream().noneMatch(
                problem -> problem.severity() == de.splatgames.aether.nodes.diagnostic.Severity.ERROR);
        return problems.isEmpty() + " " + valid;
        // @end
        // @formatter:on
    }

    /**
     * Validates a decoded module and distinguishes errors from warnings.
     *
     * <p>Shows the same validation as {@link #wasmValidator()} with the severity comparison on its own line.
     *
     * @return whether the result is empty and whether the module is valid
     */
    @NotNull
    public static String wasmValidatorNarrow() {
        // @formatter:off
        // @start region="wasmValidatorNarrow"
        final WasmModuleBuilder builder = WasmModuleBuilder.create();
        final FuncHandle answer = builder.function(
                "answer", FuncType.of(List.of(), List.of(NumType.I32)), code -> code.i32Const(42));
        builder.exportFunction("answer", answer);
        final DecodedModule module = WasmReader.read(
                builder.build().bytes(), WasmFeatures.wasm3()).moduleOrThrow();
        final List<WasmProblem> problems = WasmValidator.validate(module, WasmFeatures.wasm3());
        final boolean valid = problems.stream().noneMatch(
                problem -> problem.severity() == Severity.ERROR);
        return problems.isEmpty() + " " + valid;
        // @end
        // @formatter:on
    }

    /**
     * Requests builder-generated names and provenance and reads them back.
     *
     * @return module, function, URL, producer and build-id summary
     */
    @NotNull
    public static String wasmDebugOptions() {
        // @formatter:off
        // @start region="wasmDebugOptions"
        final WasmModuleBuilder builder = WasmModuleBuilder.create();
        builder.function("run", FuncType.empty(), code -> { });
        builder.debug(DebugOptions.none()
                .withNames(true)
                .withModuleName("demo")
                .withProducer("language", "Tiny", "1.0")
                .withSourceMappingUrl("demo.wasm.map")
                .withBuildId(new BuildId.Content()));
        final DecodedModule module = WasmReader.read(
                builder.build().bytes(), WasmFeatures.wasm3()).moduleOrThrow();
        final NameSection names = Objects.requireNonNull(module.names(), "names");
        final Producers producers = Objects.requireNonNull(module.producers(), "producers");
        final byte[] buildId = Objects.requireNonNull(module.buildId(), "buildId");
        return names.moduleName() + " "
                + names.functionNames().find(0) + " "
                + module.sourceMappingUrl() + " "
                + producers.entries("language") + " "
                + buildId.length;
        // @end
        // @formatter:on
    }

    /**
     * Exports two source marks as Source Map v3 JSON.
     *
     * @return deterministic source-map JSON
     */
    @NotNull
    public static String wasmSourceMap() {
        // @formatter:off
        // @start region="wasmSourceMap"
        final SourceMap sources = SourceMap.create();
        final SourceUnit unit = sources.addRoot(SourceText.of("a.tiny", "ab\ncd"));
        final WasmModuleBuilder builder = WasmModuleBuilder.create();
        builder.function("f", FuncType.empty(), code -> {
            code.mark(unit.span(0, 1));
            code.nop();
            code.mark(unit.span(3, 4));
            code.nop();
        });
        final WasmBinary binary = builder.build();
        return binary.sourceMapV3("f.wasm", sources, SourceMapV3Options.defaults());
        // @end
        // @formatter:on
    }

    /**
     * Renders one decoded module as deterministic WebAssembly text.
     *
     * @return complete WAT with a final line feed
     */
    @NotNull
    public static String wasmWatPrinter() {
        final WasmModuleBuilder builder = WasmModuleBuilder.create();
        final GlobalHandle answer = builder.global(
                "answer", new GlobalType(NumType.I32, Mutability.CONST), init -> init.i32Const(42));
        builder.exportGlobal("answer", answer);
        final WasmBinary binary = builder.build();
        // @formatter:off
        // @start region="wasmWatPrinter"
        final DecodedModule module = WasmReader.read(binary.bytes(), WasmFeatures.wasm3()).moduleOrThrow();
        return WatPrinter.toString(module, WatOptions.defaults());
        // @end
        // @formatter:on
    }

    /**
     * Frames a deliberately inconsistent function declaration without validating it.
     *
     * @return bytes, decode success and first diagnostic code
     */
    @NotNull
    public static String wasmUncheckedModule() {
        // @formatter:off
        // @start region="wasmUncheckedModule"
        final byte[] type = UncheckedModuleWriter.fragment()
                .u32(1).u8(0x60).u32(0).u32(0).toBytes();
        final byte[] function = UncheckedModuleWriter.fragment().u32(1).u32(7).toBytes();
        final byte[] bytes = UncheckedModuleWriter.create()
                .section(1, type)
                .section(3, function)
                .toBytes();
        final DecodeResult result = WasmReader.read(bytes, WasmFeatures.wasm3());
        final WasmProblem error = Objects.requireNonNull(result.findError(), "error");
        return HexFormat.of().formatHex(bytes) + " "
                + result.isSuccess() + " " + error.code().id();
        // @end
        // @formatter:on
    }

    /**
     * Treats a Java {@code long} as an unsigned 64-bit WebAssembly limit.
     *
     * @return unsigned text and an unsigned comparison result
     */
    @NotNull
    public static String wasmUnsignedLimits() {
        // @formatter:off
        // @start region="wasmUnsignedLimits"
        final Limits limits = Limits.of(AddressType.I64, 0, -1L);
        return limits + " " + (Long.compareUnsigned(limits.max(), 65_536L) > 0);
        // @end
        // @formatter:on
    }

    /**
     * Builds an experimental structure with packed mutable and reference fields.
     *
     * @return the WebAssembly text-format structure body
     */
    @NotNull
    public static String wasmGcTypes() {
        // @formatter:off
        // @start region="wasmGcTypes"
        final StructType type = new StructType(List.of(
                new FieldType(new StorageType.Packed(PackedType.I8), Mutability.VAR),
                new FieldType(new StorageType.Value(RefType.ANYREF), Mutability.CONST)));
        return type.toString();
        // @end
        // @formatter:on
    }

    /**
     * Builds a mutually recursive object vtable and dispatch function.
     *
     * @return the complete module's byte count
     */
    @NotNull
    public static String wasmRecGroup() {
        // @formatter:off
        // @start region="wasmRecGroup"
        final WasmModuleBuilder module = WasmModuleBuilder.create();
        final List<TypeHandle> types = module.recGroup(group -> {
            final TypeHandle object = group.reserve("object");
            final TypeHandle vtable = group.reserve("vtable");
            final TypeHandle method = group.reserve("method");
            group.define(object, false, List.of(), new StructType(List.of(new FieldType(
                    new StorageType.Value(new RefType(false, new HeapType.Indexed(vtable))), Mutability.CONST))));
            group.define(vtable, false, List.of(), new StructType(List.of(new FieldType(
                    new StorageType.Value(new RefType(false, new HeapType.Indexed(method))), Mutability.CONST))));
            group.define(method, true, List.of(), FuncType.of(
                    List.of(new RefType(false, new HeapType.Indexed(object))), List.of(NumType.I32)));
        });
        final TypeHandle object = types.get(0);
        final TypeHandle vtable = types.get(1);
        final TypeHandle method = types.get(2);
        final FuncHandle implementation = module.function(
                "impl", method, code -> code.localGet(code.param(0)).drop().i32Const(7));
        final RefType vtableReference = new RefType(false, new HeapType.Indexed(vtable));
        final GlobalHandle vtableGlobal = module.global(
                "vtable", new GlobalType(vtableReference, Mutability.CONST),
                init -> init.refFunc(implementation).structNew(vtable));
        final FuncHandle dispatch = module.function(
                "dispatch", FuncType.of(List.of(), List.of(NumType.I32)),
                code -> code.globalGet(vtableGlobal).structNew(object)
                        .globalGet(vtableGlobal).structGet(vtable, 0).callRef(method));
        module.exportFunction("dispatch", dispatch);
        return Integer.toString(module.build().size());
        // @end
        // @formatter:on
    }

    /**
     * Builds a checked mutable-structure counter with garbage-collection instructions.
     *
     * @return the module's space-delimited bytes
     */
    @NotNull
    public static String wasmGcInstructions() {
        // @formatter:off
        // @start region="wasmGcInstructions"
        final WasmModuleBuilder module = WasmModuleBuilder.create();
        final TypeHandle counter = module.recGroup(group -> {
            final TypeHandle type = group.reserve("counter");
            group.define(type, true, List.of(), new StructType(List.of(new FieldType(
                    new StorageType.Value(NumType.I32), Mutability.VAR))));
        }).getFirst();
        final RefType counterReference = new RefType(false, new HeapType.Indexed(counter));
        final FuncHandle increment = module.function("increment",
                FuncType.of(List.of(), List.of(NumType.I32)), code -> {
                    final Local local = code.newLocal(counterReference, "counter");
                    code.i32Const(41).structNew(counter).localSet(local);
                    code.localGet(local);
                    code.localGet(local).structGet(counter, 0).i32Const(1).i32Add();
                    code.structSet(counter, 0);
                    code.localGet(local).structGet(counter, 0);
                });
        module.exportFunction("increment", increment);
        return HexFormat.ofDelimiter(" ").formatHex(module.build().bytes());
        // @end
        // @formatter:on
    }

    /**
     * Builds and exports a constant global as a complete WebAssembly module.
     *
     * @return the module's space-delimited bytes
     */
    @NotNull
    public static String wasmModuleBuilder() {
        // @formatter:off
        // @start region="wasmModuleBuilder"
        final WasmModuleBuilder module = WasmModuleBuilder.create();
        final GlobalHandle answer = module.global("answer",
                new GlobalType(NumType.I32, Mutability.CONST), init -> init.i32Const(42));
        module.exportGlobal("answer", answer);
        return HexFormat.ofDelimiter(" ").formatHex(module.build().bytes());
        // @end
        // @formatter:on
    }

    /**
     * Builds an imported printer, a memory with data and an exported entry point that prints one byte.
     *
     * @return the module's space-delimited bytes
     */
    @NotNull
    public static String wasmImportsAndMemory() {
        // @formatter:off
        // @start region="wasmImportsAndMemory"
        final WasmModuleBuilder module = WasmModuleBuilder.create();
        final FuncHandle print = module.importFunction(
                "env", "print", FuncType.of(List.of(NumType.I64), List.of()));
        final MemoryHandle memory = module.memory("memory", new MemoryType(Limits.of(1)));
        module.activeData(memory, offset -> offset.i32Const(0), new byte[]{65});
        final FuncHandle run = module.function("run", FuncType.empty(), code -> code
                .i32Const(0).memory(MemoryOp.I64_LOAD8_U, memory, new MemArg(0, 0)).call(print));
        module.exportFunction("run", run);
        return HexFormat.ofDelimiter(" ").formatHex(module.build().bytes());
        // @end
        // @formatter:on
    }

    /**
     * Builds an iterative summation function with callback-form blocks and symbolic labels.
     *
     * @return the module's space-delimited bytes
     */
    @NotNull
    public static String wasmCodeBuilder() {
        // @formatter:off
        // @start region="wasmCodeBuilder"
        final WasmModuleBuilder module = WasmModuleBuilder.create();
        final FuncHandle sum = module.function("sum",
                FuncType.of(List.of(NumType.I32), List.of(NumType.I32)), code -> {
                    final Local n = code.param(0);
                    final Local total = code.newLocal(NumType.I32, "total");
                    code.block(BlockType.empty(), exit -> exit.loop(BlockType.empty(), again -> again
                            .localGet(n).i32Eqz().brIf(exit.breakLabel())
                            .localGet(total).localGet(n).i32Add().localSet(total)
                            .localGet(n).i32Const(1).i32Sub().localSet(n)
                            .br(again.breakLabel())));
                    code.localGet(total);
                });
        module.exportFunction("sum", sum);
        return HexFormat.ofDelimiter(" ").formatHex(module.build().bytes());
        // @end
        // @formatter:on
    }

    /**
     * Reports the checked builder's stack mismatch for an addition with one operand.
     *
     * @return the build exception message
     * @throws IllegalStateException if the invalid function body is unexpectedly accepted
     */
    @NotNull
    public static String wasmStackMismatch() {
        // @formatter:off
        // @start region="wasmStackMismatch"
        final WasmModuleBuilder module = WasmModuleBuilder.create();
        try {
            module.function("broken", FuncType.empty(), code -> code.i32Const(1).i32Add());
            throw new IllegalStateException("the invalid body was accepted");
        } catch (final WasmBuildException failure) {
            return failure.getMessage();
        }
        // @end
        // @formatter:on
    }

    /**
     * Builds a maximum function with explicit begin, else and end operations.
     *
     * @return the module's space-delimited bytes
     */
    @NotNull
    public static String wasmBeginIf() {
        // @formatter:off
        // @start region="wasmBeginIf"
        final WasmModuleBuilder module = WasmModuleBuilder.create();
        final FuncType binary = FuncType.of(List.of(NumType.I32, NumType.I32), List.of(NumType.I32));
        final FuncHandle max = module.function("max", binary, code -> {
            code.localGet(code.param(0)).localGet(code.param(1)).numeric(NumericOp.I32_GT_S);
            code.beginIf(BlockType.of(NumType.I32));
            code.localGet(code.param(0));
            code.elseBranch();
            code.localGet(code.param(1));
            code.end();
        });
        module.exportFunction("max", max);
        return HexFormat.ofDelimiter(" ").formatHex(module.build().bytes());
        // @end
        // @formatter:on
    }

    /**
     * Builds an exception region whose tagged handler returns the thrown payload.
     *
     * @return the module's space-delimited bytes
     */
    @NotNull
    public static String wasmTryTable() {
        // @formatter:off
        // @start region="wasmTryTable"
        final WasmModuleBuilder module = WasmModuleBuilder.create();
        final TagHandle failure = module.tag("failure", FuncType.of(List.of(NumType.I32), List.of()));
        final FuncHandle check = module.function("check",
                FuncType.of(List.of(NumType.I32), List.of(NumType.I32)), code -> code
                        .block(BlockType.of(NumType.I32), caught -> caught
                                .tryTable(BlockType.empty(), List.of(new Catch.Tag(failure, caught.breakLabel())),
                                        body -> body.localGet(body.param(0)).throwTag(failure))
                                .i32Const(0)));
        module.exportFunction("check", check);
        return HexFormat.ofDelimiter(" ").formatHex(module.build().bytes());
        // @end
        // @formatter:on
    }

    /**
     * Builds an exception region whose tagged handler returns the thrown payload.
     *
     * <p>Shows the same exception handling as {@link #wasmTryTable()} with the catch clause on its own line.
     *
     * @return the module's space-delimited bytes
     */
    @NotNull
    public static String wasmThrowCatch() {
        // @formatter:off
        // @start region="wasmThrowCatch"
        final WasmModuleBuilder module = WasmModuleBuilder.create();
        final TagHandle failure = module.tag("failure", FuncType.of(List.of(NumType.I32), List.of()));
        final FuncHandle check = module.function("check",
                FuncType.of(List.of(NumType.I32), List.of(NumType.I32)), code -> code
                        .block(BlockType.of(NumType.I32), caught -> caught
                                .tryTable(BlockType.empty(),
                                        List.of(new Catch.Tag(failure, caught.breakLabel())),
                                        body -> body.localGet(body.param(0)).throwTag(failure))
                                .i32Const(0)));
        module.exportFunction("check", check);
        return HexFormat.ofDelimiter(" ").formatHex(module.build().bytes());
        // @end
        // @formatter:on
    }

    /**
     * Builds a tail-recursive summation function with constant JVM stack use.
     *
     * @return the module's space-delimited bytes
     */
    @NotNull
    public static String wasmTailCall() {
        // @formatter:off
        // @start region="wasmTailCall"
        final WasmModuleBuilder module = WasmModuleBuilder.create();
        final FuncType type = FuncType.of(List.of(NumType.I64, NumType.I64), List.of(NumType.I64));
        final DeferredFunction sum = module.deferredFunction("sum", type);
        module.exportFunction("sum", sum.handle());
        sum.encode(code -> code.localGet(code.param(0)).numeric(NumericOp.I64_EQZ)
                .ifThenElse(BlockType.of(NumType.I64),
                        done -> done.localGet(done.param(1)),
                        next -> next.localGet(next.param(0)).i64Const(1).i64Sub()
                                .localGet(next.param(1)).localGet(next.param(0)).i64Add()
                                .returnCall(sum.handle())));
        return HexFormat.ofDelimiter(" ").formatHex(module.build().bytes());
        // @end
        // @formatter:on
    }

    /**
     * Builds a classification branch with a not-taken likelihood hint.
     *
     * @return the module's space-delimited bytes
     */
    @NotNull
    public static String wasmBranchHint() {
        // @formatter:off
        // @start region="wasmBranchHint"
        final WasmModuleBuilder module = WasmModuleBuilder.create();
        final FuncHandle classify = module.function("classify",
                FuncType.of(List.of(NumType.I32), List.of(NumType.I32)), code -> {
                    code.block(BlockType.empty(), rare -> rare
                            .localGet(rare.param(0)).branchHint(false).brIf(rare.breakLabel())
                            .i32Const(1).returnValue());
                    code.i32Const(2);
                });
        module.exportFunction("classify", classify);
        return HexFormat.ofDelimiter(" ").formatHex(module.build().bytes());
        // @end
        // @formatter:on
    }

    /**
     * Encodes a deferred body and translates its source mark into the finished binary.
     *
     * @return the binary size, body range and source span at the mark
     */
    @NotNull
    public static String wasmDeferredFunction() {
        // @formatter:off
        // @start region="wasmDeferredFunction"
        final WasmModuleBuilder module = WasmModuleBuilder.create();
        final DeferredFunction run = module.deferredFunction("run", FuncType.empty());
        module.exportFunction("run", run.handle());
        run.encode(code -> {
            code.newLocal(NumType.I32, "counter");
            code.mark(Span.of(0, 4, 9));
        });
        final WasmBinary binary = module.build();
        final FunctionLayout layout = binary.functions().getFirst();
        return binary.size() + " " + layout.bodyStart() + ".." + layout.bodyEnd() + " " + binary.spanAt(34);
        // @end
        // @formatter:on
    }
}
